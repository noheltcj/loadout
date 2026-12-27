package domain.usecase

import domain.entity.OutputPathOccupant
import domain.entity.PathEntry
import domain.policy.GENERATED_OUTPUT_HEADER_PREFIX_BYTES
import domain.policy.GIT_ENTRY
import domain.policy.OutputFilePath
import domain.policy.hasGeneratedOutputHeader
import domain.policy.parentDirectories
import domain.repository.FileDigestRepository
import domain.repository.FileQueryRepository

class InspectOutputPathUseCase(
    private val fileQueryRepository: FileQueryRepository,
    private val fileDigestRepository: FileDigestRepository,
) {
    operator fun invoke(path: OutputFilePath): OutputPathOccupant =
        parentDirectories(path.value).firstNotNullOfOrNull(::findObstruction) ?: inspectEntry(path.value)

    private fun findObstruction(parentDirectory: String): OutputPathOccupant? =
        fileQueryRepository.entryAt(parentDirectory).fold(
            onSuccess = { entry ->
                when (entry) {
                    PathEntry.Absent -> null
                    PathEntry.Directory -> findNestedRepository(parentDirectory)
                    PathEntry.SymbolicLink -> OutputPathOccupant.BeneathSymbolicLink(parentDirectory)
                    PathEntry.RegularFile,
                    PathEntry.Other,
                    -> OutputPathOccupant.BeneathNonDirectory(parentDirectory)
                }
            },
            onError = OutputPathOccupant::Uninspectable,
        )

    private fun findNestedRepository(directory: String): OutputPathOccupant? =
        fileQueryRepository.entryAt("$directory/$GIT_ENTRY").fold(
            onSuccess = { entry ->
                if (entry == PathEntry.Absent) null else OutputPathOccupant.BeneathNestedRepository(directory)
            },
            onError = OutputPathOccupant::Uninspectable,
        )

    private fun inspectEntry(path: String): OutputPathOccupant =
        fileQueryRepository.entryAt(path).fold(
            onSuccess = { entry ->
                when (entry) {
                    PathEntry.Absent -> OutputPathOccupant.Absent
                    PathEntry.RegularFile -> inspectRegularFile(path)
                    PathEntry.SymbolicLink -> OutputPathOccupant.SymbolicLink
                    PathEntry.Directory,
                    PathEntry.Other,
                    -> OutputPathOccupant.NotARegularFile
                }
            },
            onError = OutputPathOccupant::Uninspectable,
        )

    private fun inspectRegularFile(path: String): OutputPathOccupant =
        fileQueryRepository
            .readFileBytes(path, GENERATED_OUTPUT_HEADER_PREFIX_BYTES)
            .flatMap { leadingBytes ->
                fileDigestRepository.digestFile(path).map { digest ->
                    OutputPathOccupant.RegularFile(
                        digest = digest,
                        hasGeneratedHeader = hasGeneratedOutputHeader(leadingBytes.decodeToString()),
                    )
                }
            }
            .fold(onSuccess = { file -> file }, onError = OutputPathOccupant::Uninspectable)
}
