package domain.entity

import domain.entity.error.LoadoutError
import domain.policy.OutputFilePath

sealed interface CompletedBackup {
    val backupPath: String

    data class UnreadableLocalState(
        val originalPath: String,
        override val backupPath: String,
    ) : CompletedBackup

    data class OutputFile(
        val originalPath: OutputFilePath,
        override val backupPath: String,
        val reason: OutputFileBackupReason,
    ) : CompletedBackup
}

sealed interface OutputFileBackupReason {
    data class HandWrittenFile(
        /** Never an existing file. */
        val suggestedFragmentPath: String,
    ) : OutputFileBackupReason

    data object UnrecordedOutput : OutputFileBackupReason

    data object EditedOutput : OutputFileBackupReason
}

data class OutputChanges(
    val backups: List<CompletedBackup>,
    val writtenFiles: List<OutputFilePath>,
    val removedFiles: List<OutputFilePath>,
)

/** A file that is no longer requested and could not be removed. Its record stays for the next attempt. */
data class PendingCleanup(
    val path: OutputFilePath,
    val error: LoadoutError,
)

sealed interface OutputPlanApplication {
    /** The last local state known to be on disk. */
    val localState: LocalLoadoutStateReading

    sealed interface Incomplete : OutputPlanApplication

    /** No output file changed. */
    data class NotStarted(
        override val localState: LocalLoadoutStateReading,
        val failure: PreparationFailure,
    ) : Incomplete

    /** Stopped before any removal. The retry reports releases, because their records are still saved. */
    data class Interrupted(
        override val localState: LocalLoadoutStateReading,
        val backups: List<CompletedBackup>,
        val writtenFiles: List<OutputFilePath>,
        val failure: ChangeFailure,
    ) : Incomplete

    /** The new selection and the releases are saved, and the removed files still have records. */
    data class RemovalsNotRecorded(
        override val localState: LocalLoadoutStateReading.Readable,
        val changes: OutputChanges,
        val pendingCleanup: List<PendingCleanup>,
        val error: LoadoutError,
    ) : Incomplete

    data class Completed(
        override val localState: LocalLoadoutStateReading.Readable,
        val changes: OutputChanges,
        val pendingCleanup: List<PendingCleanup>,
    ) : OutputPlanApplication
}

sealed interface PreparationFailure {
    data class LocalStateNotSaved(val error: LoadoutError) : PreparationFailure

    data class LocalStateNotBackedUp(
        val path: String,
        val error: LoadoutError,
    ) : PreparationFailure

    data class OutputNotBackedUp(
        val path: OutputFilePath,
        val cause: OutputBackupFailure,
        val completedBackups: List<CompletedBackup>,
    ) : PreparationFailure
}

sealed interface OutputBackupFailure {
    data class CopyFailed(val error: LoadoutError) : OutputBackupFailure

    data object ChangedSinceInspection : OutputBackupFailure
}

sealed interface ChangeFailure {
    data class ChangedSinceInspection(val path: OutputFilePath) : ChangeFailure

    data class WriteFailed(
        val path: OutputFilePath,
        val error: LoadoutError,
    ) : ChangeFailure

    /** The file at [path] holds the generated content, but the record of it could not be saved. */
    data class RecordNotSaved(
        val path: OutputFilePath,
        val error: LoadoutError,
    ) : ChangeFailure

    data class LocalStateNotSaved(val error: LoadoutError) : ChangeFailure
}
