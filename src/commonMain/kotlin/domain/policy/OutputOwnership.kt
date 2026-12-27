package domain.policy

import domain.entity.ConflictReason
import domain.entity.ContentDigest
import domain.entity.CreationCause
import domain.entity.DroppedOutputAction
import domain.entity.LinkedFragmentSource
import domain.entity.OutputConflict
import domain.entity.OutputPathOccupant
import domain.entity.PlannedOutput
import domain.entity.ReleaseReason
import domain.entity.RequestedOutputAction
import domain.entity.error.AdoptionRejection

data class RequestedPathEvidence(
    val path: OutputFilePath,
    /** Git's spelling of the path, or null when Git does not track it. */
    val indexPath: String?,
    val fragmentSource: LinkedFragmentSource?,
    val occupant: OutputPathOccupant,
    val recordedDigest: ContentDigest?,
    val isAdopted: Boolean,
)

data class DroppedPathEvidence(
    val path: OutputFilePath,
    /** Git's spelling of the path, or null when Git does not track it. */
    val indexPath: String?,
    val fragmentSource: LinkedFragmentSource?,
    val occupant: OutputPathOccupant,
    val recordedDigest: ContentDigest,
    val sameFileAsRequested: OutputFilePath?,
)

internal fun chooseRequestedOutput(
    evidence: RequestedPathEvidence,
    desiredDigest: ContentDigest,
): PlannedOutput {
    val path = evidence.path

    if (evidence.fragmentSource != null) {
        return OutputConflict(path, ConflictReason.FragmentSource(evidence.fragmentSource))
    }
    if (evidence.indexPath != null) {
        return if (evidence.recordedDigest == null) {
            RequestedOutputAction.PreserveTracked(path, evidence.indexPath)
        } else {
            RequestedOutputAction.ReleaseTracked(path, ReleaseReason.TrackedByGit(evidence.indexPath))
        }
    }

    return when (val occupant = evidence.occupant) {
        OutputPathOccupant.Absent ->
            RequestedOutputAction.Create(
                path = path,
                cause =
                if (evidence.recordedDigest == null) CreationCause.NewlyRequested else CreationCause.MissingFromDisk,
            )

        is OutputPathOccupant.RegularFile -> chooseForRegularFile(evidence, occupant, desiredDigest)
        OutputPathOccupant.SymbolicLink -> OutputConflict(path, ConflictReason.SymbolicLink)
        OutputPathOccupant.NotARegularFile -> OutputConflict(path, ConflictReason.NotARegularFile)
        is OutputPathOccupant.BeneathSymbolicLink ->
            OutputConflict(path, ConflictReason.BeneathSymbolicLink(occupant.linkPath))
        is OutputPathOccupant.BeneathNonDirectory ->
            OutputConflict(path, ConflictReason.BeneathNonDirectory(occupant.parentPath))
        is OutputPathOccupant.BeneathNestedRepository ->
            OutputConflict(path, ConflictReason.BeneathNestedRepository(occupant.repositoryPath))
        is OutputPathOccupant.Uninspectable -> OutputConflict(path, ConflictReason.Uninspectable(occupant.error))
    }
}

private fun chooseForRegularFile(
    evidence: RequestedPathEvidence,
    file: OutputPathOccupant.RegularFile,
    desiredDigest: ContentDigest,
): PlannedOutput {
    val path = evidence.path
    val conflictReason =
        when {
            evidence.recordedDigest != null -> ConflictReason.EditedOutput
            file.hasGeneratedHeader -> ConflictReason.UnrecordedOutput
            else -> ConflictReason.HandWritten
        }

    return when {
        file.digest == evidence.recordedDigest ->
            if (file.digest == desiredDigest) {
                RequestedOutputAction.Retain(path)
            } else {
                RequestedOutputAction.Replace(path, evidence.recordedDigest)
            }

        evidence.isAdopted -> RequestedOutputAction.Adopt(path, file.digest, conflictReason)

        file.digest == desiredDigest ->
            if (evidence.recordedDigest == null) {
                RequestedOutputAction.LeaveUnmanaged(path)
            } else {
                RequestedOutputAction.ReleaseStaleRecord(path)
            }

        else -> OutputConflict(path, conflictReason)
    }
}

internal fun chooseDroppedOutput(evidence: DroppedPathEvidence): DroppedOutputAction {
    val path = evidence.path
    val occupant = evidence.occupant

    return when {
        evidence.sameFileAsRequested != null ->
            DroppedOutputAction.Forget(path)

        evidence.indexPath != null ->
            DroppedOutputAction.Release(path, ReleaseReason.TrackedByGit(evidence.indexPath))

        evidence.fragmentSource != null ->
            DroppedOutputAction.Release(path, ReleaseReason.FragmentSource(evidence.fragmentSource))

        occupant is OutputPathOccupant.SymbolicLink ->
            DroppedOutputAction.Release(path, ReleaseReason.SymbolicLink)

        occupant is OutputPathOccupant.BeneathSymbolicLink ->
            DroppedOutputAction.Release(path, ReleaseReason.BeneathSymbolicLink(occupant.linkPath))

        occupant is OutputPathOccupant.BeneathNestedRepository ->
            DroppedOutputAction.Release(path, ReleaseReason.BeneathNestedRepository(occupant.repositoryPath))

        occupant is OutputPathOccupant.Absent || occupant is OutputPathOccupant.BeneathNonDirectory ->
            DroppedOutputAction.Forget(path)

        occupant is OutputPathOccupant.Uninspectable ->
            DroppedOutputAction.DeferRemoval(path, evidence.recordedDigest, occupant.error)

        occupant is OutputPathOccupant.RegularFile && occupant.digest == evidence.recordedDigest ->
            DroppedOutputAction.Remove(path, evidence.recordedDigest)

        occupant is OutputPathOccupant.RegularFile ->
            DroppedOutputAction.Release(path, ReleaseReason.Edited)

        else -> DroppedOutputAction.Release(path, ReleaseReason.NotARegularFile)
    }
}

/**
 * Returns null for valid adoptions. Fragment sources and unusable paths also return null here
 * because the planner reports them as conflicts.
 */
internal fun rejectAdoption(evidence: RequestedPathEvidence): AdoptionRejection? {
    val occupant = evidence.occupant

    return when {
        evidence.fragmentSource != null -> null
        evidence.indexPath != null -> AdoptionRejection.TrackedByGit(evidence.path.value)
        occupant is OutputPathOccupant.Absent -> AdoptionRejection.Absent(evidence.path.value)
        occupant is OutputPathOccupant.RegularFile && occupant.digest == evidence.recordedDigest ->
            AdoptionRejection.AlreadyManaged(evidence.path.value)
        else -> null
    }
}
