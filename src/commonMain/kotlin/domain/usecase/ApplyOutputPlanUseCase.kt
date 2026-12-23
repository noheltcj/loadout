package domain.usecase

import domain.entity.ChangeFailure
import domain.entity.CompletedBackup
import domain.entity.ContentDigest
import domain.entity.DroppedOutputAction
import domain.entity.LocalLoadoutState
import domain.entity.LocalLoadoutStateReading
import domain.entity.OutputChanges
import domain.entity.OutputPathOccupant
import domain.entity.OutputPlan
import domain.entity.OutputPlanApplication
import domain.entity.PendingCleanup
import domain.entity.PreparationFailure
import domain.entity.RenderedOutput
import domain.entity.RequestedOutputAction
import domain.entity.error.LoadoutError
import domain.entity.managedOutputs
import domain.entity.packaging.Result
import domain.entity.recordsBeforeRemovals
import domain.policy.OutputFilePath
import domain.repository.FileMutationRepository
import domain.repository.LocalLoadoutStateRepository

data class ApplyOutputPlanInput(
    val plan: OutputPlan.Ready,
    val fragmentsHome: String,
)

private data class OutputToManage(
    val path: OutputFilePath,
    /** Null when nothing occupied the path. */
    val inspectedDigest: ContentDigest?,
)

/**
 * Backs up every adopted file before writing any output. Saves the local state after each write, so a crash leaves at
 * most one file without a record. Removes dropped files only after the new selection is saved, so a failed removal
 * never brings the previous loadout back.
 */
class ApplyOutputPlanUseCase(
    private val backUpOutputFiles: BackUpOutputFilesUseCase,
    private val inspectOutputPath: InspectOutputPathUseCase,
    private val fileMutationRepository: FileMutationRepository,
    private val localLoadoutStateRepository: LocalLoadoutStateRepository,
) {
    operator fun invoke(input: ApplyOutputPlanInput): OutputPlanApplication {
        val plan = input.plan

        return checkLocalStateCanBeSaved(plan)
            .flatMap {
                backUpOutputFiles(BackUpOutputFilesInput(plan.localState, plan.actions.adoptions, input.fragmentsHome))
            }
            .fold(
                onSuccess = { backups -> writeRequestedFiles(plan, backups) },
                onError = { failure -> OutputPlanApplication.NotStarted(plan.localState, failure) },
            )
    }

    /** Saves the state unchanged, because the likeliest reason a later save would fail also stops this one. */
    private fun checkLocalStateCanBeSaved(plan: OutputPlan.Ready): Result<Unit, PreparationFailure> =
        when (val localState = plan.localState) {
            is LocalLoadoutStateReading.Unreadable -> Result.Success(Unit)
            is LocalLoadoutStateReading.Readable ->
                if (plan.changesFiles) {
                    localLoadoutStateRepository
                        .saveLocalState(localState.state)
                        .mapError(PreparationFailure::LocalStateNotSaved)
                } else {
                    Result.Success(Unit)
                }
        }

    private fun writeRequestedFiles(
        plan: OutputPlan.Ready,
        backups: List<CompletedBackup>,
    ): OutputPlanApplication {
        val writtenFiles = mutableListOf<OutputFilePath>()
        var localState = plan.localState

        fun interruptedBy(failure: ChangeFailure) =
            OutputPlanApplication.Interrupted(
                localState = localState,
                backups = backups,
                writtenFiles = writtenFiles,
                failure = failure,
            )

        for (output in plan.outputsToManage()) {
            val path = output.path
            val writeResult = writeIfUnchanged(output, plan.rendered)
            if (writeResult is Result.Error) return interruptedBy(writeResult.error)
            if (output.inspectedDigest != plan.rendered.digest) writtenFiles += path

            when (val saveResult = saveIfChanged(localState, localState.withRecord(path, plan.rendered.digest))) {
                is Result.Success -> localState = saveResult.value
                is Result.Error -> return interruptedBy(ChangeFailure.RecordNotSaved(path, saveResult.error))
            }
        }

        return saveIfChanged(
            current = localState,
            next = LocalLoadoutState(plan.rendered.loadoutName, plan.recordsBeforeRemovals()),
        ).fold(
            onSuccess = { savedState ->
                removeDroppedFiles(
                    droppedActions = plan.actions.dropped,
                    localState = savedState,
                    backups = backups,
                    writtenFiles = writtenFiles,
                )
            },
            onError = { error -> interruptedBy(ChangeFailure.LocalStateNotSaved(error)) },
        )
    }

    private fun writeIfUnchanged(
        output: OutputToManage,
        rendered: RenderedOutput,
    ): Result<Unit, ChangeFailure> {
        val path = output.path
        val occupant = inspectOutputPath(path)

        return when {
            occupant is OutputPathOccupant.Uninspectable ->
                Result.Error(ChangeFailure.WriteFailed(path, occupant.error))

            !occupant.holds(output.inspectedDigest) -> Result.Error(ChangeFailure.ChangedSinceInspection(path))
            output.inspectedDigest == rendered.digest -> Result.Success(Unit)
            else -> writeFile(path, rendered.content).mapError { error -> ChangeFailure.WriteFailed(path, error) }
        }
    }

    private fun writeFile(
        path: OutputFilePath,
        content: String,
    ): Result<Unit, LoadoutError> {
        val parentDirectory = path.value.substringBeforeLast('/', missingDelimiterValue = ".")

        return fileMutationRepository
            .createDirectories(parentDirectory)
            .flatMap { fileMutationRepository.replaceFile(path.value, content) }
    }

    private fun removeDroppedFiles(
        droppedActions: List<DroppedOutputAction>,
        localState: LocalLoadoutStateReading.Readable,
        backups: List<CompletedBackup>,
        writtenFiles: List<OutputFilePath>,
    ): OutputPlanApplication {
        val removedFiles = mutableListOf<OutputFilePath>()
        val missingFiles = mutableListOf<OutputFilePath>()
        val pendingCleanup = mutableListOf<PendingCleanup>()

        droppedActions.forEach { action ->
            when (action) {
                is DroppedOutputAction.Remove -> {
                    val occupant = inspectOutputPath(action.path)
                    if (occupant == OutputPathOccupant.Absent) {
                        missingFiles += action.path
                    } else {
                        removeIfUnchanged(action, occupant).fold(
                            onSuccess = { removedFiles += action.path },
                            onError = { error -> pendingCleanup += PendingCleanup(action.path, error) },
                        )
                    }
                }

                is DroppedOutputAction.DeferRemoval -> pendingCleanup += PendingCleanup(action.path, action.error)
                is DroppedOutputAction.Forget,
                is DroppedOutputAction.Release,
                -> Unit
            }
        }

        val changes = OutputChanges(backups, writtenFiles, removedFiles)
        val remainingRecords = localState.managedOutputs - removedFiles - missingFiles

        return saveIfChanged(localState, localState.state.copy(managedOutputs = remainingRecords)).fold(
            onSuccess = { savedState -> OutputPlanApplication.Completed(savedState, changes, pendingCleanup) },
            onError = { error ->
                OutputPlanApplication.RemovalsNotRecorded(localState, changes, pendingCleanup, error)
            },
        )
    }

    private fun removeIfUnchanged(
        action: DroppedOutputAction.Remove,
        occupant: OutputPathOccupant,
    ): Result<Unit, LoadoutError> =
        when {
            occupant is OutputPathOccupant.Uninspectable -> Result.Error(occupant.error)
            !occupant.holds(action.recordedDigest) -> Result.Error(LoadoutError.OutputFileChanged(action.path.value))
            else -> fileMutationRepository.deleteFile(action.path.value)
        }

    private fun saveIfChanged(
        current: LocalLoadoutStateReading,
        next: LocalLoadoutState,
    ): Result<LocalLoadoutStateReading.Readable, LoadoutError> {
        val nextReading = LocalLoadoutStateReading.Readable(next)

        return if (current == nextReading) {
            Result.Success(nextReading)
        } else {
            localLoadoutStateRepository.saveLocalState(next).map { nextReading }
        }
    }
}

private val OutputPlan.Ready.changesFiles: Boolean
    get() = outputsToManage().isNotEmpty() || actions.dropped.any { action -> action is DroppedOutputAction.Remove }

private fun OutputPlan.Ready.outputsToManage(): List<OutputToManage> =
    actions.requested.mapNotNull { action ->
        when (action) {
            is RequestedOutputAction.Create -> OutputToManage(action.path, inspectedDigest = null)
            is RequestedOutputAction.Adopt -> OutputToManage(action.path, action.observedDigest)
            is RequestedOutputAction.Replace -> OutputToManage(action.path, action.recordedDigest)
            is RequestedOutputAction.PreserveTracked,
            is RequestedOutputAction.ReleaseTracked,
            is RequestedOutputAction.Retain,
            is RequestedOutputAction.LeaveUnmanaged,
            is RequestedOutputAction.ReleaseStaleRecord,
            -> null
        }
    }

/** A null [digest] stands for an absent file. */
private fun OutputPathOccupant.holds(digest: ContentDigest?): Boolean =
    when (this) {
        OutputPathOccupant.Absent -> digest == null
        is OutputPathOccupant.RegularFile -> this.digest == digest
        OutputPathOccupant.SymbolicLink,
        OutputPathOccupant.NotARegularFile,
        is OutputPathOccupant.BeneathSymbolicLink,
        is OutputPathOccupant.BeneathNonDirectory,
        is OutputPathOccupant.BeneathNestedRepository,
        is OutputPathOccupant.Uninspectable,
        -> false
    }

/** The new selection is saved only after every write succeeds. */
private fun LocalLoadoutStateReading.withRecord(
    path: OutputFilePath,
    digest: ContentDigest,
): LocalLoadoutState {
    val activeLoadoutName =
        when (this) {
            is LocalLoadoutStateReading.Readable -> state.activeLoadoutName
            is LocalLoadoutStateReading.Unreadable -> null
        }

    return LocalLoadoutState(activeLoadoutName, managedOutputs + (path to digest))
}
