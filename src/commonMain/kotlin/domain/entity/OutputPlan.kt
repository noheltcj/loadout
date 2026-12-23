package domain.entity

import domain.entity.error.LoadoutError
import domain.entity.packaging.NonEmptyList
import domain.policy.OutputFilePath

sealed interface PlannedOutput {
    val path: OutputFilePath
}

data class OutputConflict(
    override val path: OutputFilePath,
    val reason: ConflictReason,
) : PlannedOutput

sealed interface ConflictReason {
    sealed interface Adoptable : ConflictReason

    sealed interface NotAdoptable : ConflictReason

    data object HandWritten : Adoptable

    /** The file has a generated header, but Loadout has no record of writing it. */
    data object UnrecordedOutput : Adoptable

    data object EditedOutput : Adoptable

    data class FragmentSource(val source: LinkedFragmentSource) : NotAdoptable

    data object SymbolicLink : NotAdoptable

    data object NotARegularFile : NotAdoptable

    data class BeneathSymbolicLink(val linkPath: String) : NotAdoptable

    data class BeneathNonDirectory(val parentPath: String) : NotAdoptable

    data class BeneathNestedRepository(val repositoryPath: String) : NotAdoptable

    data class Uninspectable(val error: LoadoutError) : NotAdoptable
}

sealed interface OutputAction : PlannedOutput

/** Drops Loadout's record of a file and keeps the file. */
sealed interface ReleasingAction : OutputAction {
    val reason: ReleaseReason
}

sealed interface RequestedOutputAction : OutputAction {
    /** Git tracks the path, and Loadout has no record to drop. */
    data class PreserveTracked(
        override val path: OutputFilePath,
        val indexPath: String,
    ) : RequestedOutputAction

    data class ReleaseTracked(
        override val path: OutputFilePath,
        override val reason: ReleaseReason.TrackedByGit,
    ) : RequestedOutputAction, ReleasingAction

    data class Create(
        override val path: OutputFilePath,
        val cause: CreationCause,
    ) : RequestedOutputAction

    data class Adopt(
        override val path: OutputFilePath,
        val observedDigest: ContentDigest,
        val reason: ConflictReason.Adoptable,
    ) : RequestedOutputAction

    data class Replace(
        override val path: OutputFilePath,
        val recordedDigest: ContentDigest,
    ) : RequestedOutputAction

    data class Retain(override val path: OutputFilePath) : RequestedOutputAction

    /** The content already matches, and Loadout has no record of writing it. */
    data class LeaveUnmanaged(override val path: OutputFilePath) : RequestedOutputAction

    /** The content already matches, but it differs from what Loadout last wrote. */
    data class ReleaseStaleRecord(override val path: OutputFilePath) : RequestedOutputAction, ReleasingAction {
        override val reason: ReleaseReason
            get() = ReleaseReason.Edited
    }
}

enum class CreationCause {
    NewlyRequested,
    MissingFromDisk,
}

sealed interface DroppedOutputAction : OutputAction {
    data class Remove(
        override val path: OutputFilePath,
        val recordedDigest: ContentDigest,
    ) : DroppedOutputAction

    /** The file is already gone, or a requested path names the same file, so only the record is dropped. */
    data class Forget(override val path: OutputFilePath) : DroppedOutputAction

    data class Release(
        override val path: OutputFilePath,
        override val reason: ReleaseReason,
    ) : DroppedOutputAction, ReleasingAction

    data class DeferRemoval(
        override val path: OutputFilePath,
        val recordedDigest: ContentDigest,
        val error: LoadoutError,
    ) : DroppedOutputAction
}

sealed interface ReleaseReason {
    data class TrackedByGit(val indexPath: String) : ReleaseReason

    data class FragmentSource(val source: LinkedFragmentSource) : ReleaseReason

    data object SymbolicLink : ReleaseReason

    data class BeneathSymbolicLink(val linkPath: String) : ReleaseReason

    data class BeneathNestedRepository(val repositoryPath: String) : ReleaseReason

    data object NotARegularFile : ReleaseReason

    data object Edited : ReleaseReason
}

data class OutputActions(
    val requested: List<RequestedOutputAction>,
    val dropped: List<DroppedOutputAction>,
) {
    init {
        val paths = all.map(OutputAction::path)
        require(paths.distinct().size == paths.size) { "Each output path takes exactly one action" }
    }

    val all: List<OutputAction>
        get() = requested + dropped

    val adoptions: List<RequestedOutputAction.Adopt>
        get() = requested.filterIsInstance<RequestedOutputAction.Adopt>()

    val releases: List<ReleasingAction>
        get() = all.filterIsInstance<ReleasingAction>()
}

sealed interface OutputPlan {
    val rendered: RenderedOutput
    val localState: LocalLoadoutStateReading

    data class Ready(
        override val rendered: RenderedOutput,
        override val localState: LocalLoadoutStateReading,
        val actions: OutputActions,
    ) : OutputPlan

    data class Blocked(
        override val rendered: RenderedOutput,
        override val localState: LocalLoadoutStateReading,
        val conflicts: NonEmptyList<OutputConflict>,
        val withheldActions: OutputActions,
    ) : OutputPlan
}

/** The records to keep once the requested files are written and before any dropped file is removed. */
internal fun OutputPlan.Ready.recordsBeforeRemovals(): Map<OutputFilePath, ContentDigest> =
    actions.requested
        .filter { action ->
            when (action) {
                is RequestedOutputAction.Create,
                is RequestedOutputAction.Adopt,
                is RequestedOutputAction.Replace,
                is RequestedOutputAction.Retain,
                -> true

                is RequestedOutputAction.PreserveTracked,
                is RequestedOutputAction.ReleaseTracked,
                is RequestedOutputAction.LeaveUnmanaged,
                is RequestedOutputAction.ReleaseStaleRecord,
                -> false
            }
        }
        .associate { action -> action.path to rendered.digest } +
        actions.dropped.mapNotNull { action ->
            when (action) {
                is DroppedOutputAction.Remove -> action.path to action.recordedDigest
                is DroppedOutputAction.DeferRemoval -> action.path to action.recordedDigest
                is DroppedOutputAction.Forget,
                is DroppedOutputAction.Release,
                -> null
            }
        }
