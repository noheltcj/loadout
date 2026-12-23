package domain.usecase

import domain.entity.CompletedBackup
import domain.entity.ConflictReason
import domain.entity.LoadoutFileLocations
import domain.entity.LocalLoadoutStateReading
import domain.entity.OutputBackupFailure
import domain.entity.OutputFileBackupReason
import domain.entity.PathEntry
import domain.entity.PreparationFailure
import domain.entity.RequestedOutputAction
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.entity.packaging.mapResults
import domain.policy.MARKDOWN_EXTENSION
import domain.policy.formatBackupTimestamp
import domain.policy.parentDirectories
import domain.repository.EnvironmentRepository
import domain.repository.FileDigestRepository
import domain.repository.FileMutationRepository
import domain.repository.FileQueryRepository

private const val BACKUP_SUFFIX = ".backup"

data class BackUpOutputFilesInput(
    val localState: LocalLoadoutStateReading,
    val adoptions: List<RequestedOutputAction.Adopt>,
    val fragmentsHome: String,
)

/**
 * Also copies an unreadable local state, because the next save replaces it.
 * The `.backup` suffix keeps agents that discover instruction files in subdirectories from reading backups.
 */
class BackUpOutputFilesUseCase(
    private val fileQueryRepository: FileQueryRepository,
    private val fileMutationRepository: FileMutationRepository,
    private val fileDigestRepository: FileDigestRepository,
    private val environmentRepository: EnvironmentRepository,
    private val loadoutFileLocations: LoadoutFileLocations,
) {
    operator fun invoke(input: BackUpOutputFilesInput): Result<List<CompletedBackup>, PreparationFailure> {
        val backupDirectory = unoccupiedBackupDirectory()

        return backUpUnreadableState(input.localState, backupDirectory).flatMap { stateBackups ->
            backUpAdoptedFiles(input, backupDirectory, stateBackups)
        }
    }

    private fun backUpUnreadableState(
        localState: LocalLoadoutStateReading,
        backupDirectory: String,
    ): Result<List<CompletedBackup>, PreparationFailure> =
        when (localState) {
            is LocalLoadoutStateReading.Readable -> Result.Success(emptyList())
            is LocalLoadoutStateReading.Unreadable -> {
                val statePath = localState.error.path
                val backupPath = "$backupDirectory/$statePath$BACKUP_SUFFIX"

                copyToBackup(statePath, backupPath)
                    .map { listOf(CompletedBackup.UnreadableLocalState(statePath, backupPath)) }
                    .mapError { error -> PreparationFailure.LocalStateNotBackedUp(statePath, error) }
            }
        }

    private fun backUpAdoptedFiles(
        input: BackUpOutputFilesInput,
        backupDirectory: String,
        stateBackups: List<CompletedBackup>,
    ): Result<List<CompletedBackup>, PreparationFailure> {
        val backups = mutableListOf<CompletedBackup.OutputFile>()

        for (adoption in input.adoptions) {
            val backupPath = "$backupDirectory/${adoption.path.value}$BACKUP_SUFFIX"
            val result = backUpInspectedContent(adoption, backupPath)
            if (result is Result.Error) {
                return Result.Error(
                    PreparationFailure.OutputNotBackedUp(adoption.path, result.error, stateBackups + backups)
                )
            }
            backups +=
                CompletedBackup.OutputFile(
                    originalPath = adoption.path,
                    backupPath = backupPath,
                    reason =
                    backupReason(
                        adoption = adoption,
                        fragmentsHome = input.fragmentsHome,
                        reservedFragmentPaths =
                        backups.mapNotNull(CompletedBackup.OutputFile::suggestedFragmentPath).toSet(),
                    ),
                )
        }

        return Result.Success(stateBackups + backups)
    }

    private fun backUpInspectedContent(
        adoption: RequestedOutputAction.Adopt,
        backupPath: String,
    ): Result<Unit, OutputBackupFailure> =
        copyToBackup(adoption.path.value, backupPath)
            .flatMap { fileDigestRepository.digestFile(backupPath) }
            .fold(
                onSuccess = { backupDigest ->
                    if (backupDigest == adoption.observedDigest) {
                        Result.Success(Unit)
                    } else {
                        Result.Error(OutputBackupFailure.ChangedSinceInspection)
                    }
                },
                onError = { error -> Result.Error(OutputBackupFailure.CopyFailed(error)) },
            )

    private fun copyToBackup(
        originalPath: String,
        backupPath: String,
    ): Result<Unit, LoadoutError> =
        refuseSymbolicLinks(backupPath)
            .flatMap { fileMutationRepository.createDirectories(backupPath.substringBeforeLast('/')) }
            .flatMap { fileMutationRepository.copyFile(originalPath, backupPath) }

    // Copying through a symbolic link would write wherever it points, which may be outside the repository.
    private fun refuseSymbolicLinks(backupPath: String): Result<Unit, LoadoutError> =
        (parentDirectories(backupPath) + backupPath)
            .mapResults { path ->
                fileQueryRepository.entryAt(path).flatMap { entry ->
                    if (entry == PathEntry.SymbolicLink) {
                        Result.Error(
                            LoadoutError.FileSystemError(
                                "$path is a symbolic link, and Loadout never writes through one"
                            )
                        )
                    } else {
                        Result.Success(Unit)
                    }
                }
            }
            .map { }

    private fun backupReason(
        adoption: RequestedOutputAction.Adopt,
        fragmentsHome: String,
        reservedFragmentPaths: Set<String>,
    ): OutputFileBackupReason =
        when (adoption.reason) {
            ConflictReason.HandWritten ->
                OutputFileBackupReason.HandWrittenFile(
                    suggestedFragmentPath =
                    unoccupiedFragmentPath(fragmentsHome, adoption.path.value, reservedFragmentPaths),
                )

            ConflictReason.UnrecordedOutput -> OutputFileBackupReason.UnrecordedOutput
            ConflictReason.EditedOutput -> OutputFileBackupReason.EditedOutput
        }

    private fun unoccupiedBackupDirectory(): String {
        val timestampedDirectory =
            "${loadoutFileLocations.backupsDirectory}/${formatBackupTimestamp(
                environmentRepository.currentTimeMillis()
            )}"

        return numberedCandidates(timestampedDirectory) { number -> "$timestampedDirectory-$number" }
            .first { directory -> !fileQueryRepository.fileExists(directory) }
    }

    private fun unoccupiedFragmentPath(
        fragmentsHome: String,
        originalPath: String,
        reservedFragmentPaths: Set<String>,
    ): String {
        val stem = originalPath.substringAfterLast('/').lowercase().removeSuffix(MARKDOWN_EXTENSION)

        return numberedCandidates("$fragmentsHome/$stem$MARKDOWN_EXTENSION") { number ->
            "$fragmentsHome/$stem-$number$MARKDOWN_EXTENSION"
        }.first { fragmentPath ->
            fragmentPath !in reservedFragmentPaths && !fileQueryRepository.fileExists(fragmentPath)
        }
    }
}

private val CompletedBackup.OutputFile.suggestedFragmentPath: String?
    get() =
        when (val reason = reason) {
            is OutputFileBackupReason.HandWrittenFile -> reason.suggestedFragmentPath
            OutputFileBackupReason.UnrecordedOutput,
            OutputFileBackupReason.EditedOutput,
            -> null
        }

private fun numberedCandidates(
    first: String,
    numbered: (number: Int) -> String,
): Sequence<String> = sequenceOf(first) + generateSequence(2) { number -> number + 1 }.map(numbered)
