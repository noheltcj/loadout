@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.policy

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
import domain.entity.error.LoadoutError
import domain.policy.DroppedPathEvidence
import domain.policy.OutputFilePath
import domain.policy.RequestedPathEvidence
import domain.policy.chooseDroppedOutput
import domain.policy.chooseRequestedOutput
import domain.policy.rejectAdoption
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

private val path = OutputFilePath("docs/AGENTS.md")
private val requestedAlias = OutputFilePath("docs/agents.md")
private val desiredDigest = ContentDigest("desired")
private val recordedDigest = ContentDigest("recorded")
private val editedDigest = ContentDigest("edited")
private val fragmentSource = LinkedFragmentSource(fragmentPath = "docs/AGENTS.md", loadoutName = "team")
private val accessError = LoadoutError.FileSystemError("Cannot access path: docs/AGENTS.md")

private val desiredFile = OutputPathOccupant.RegularFile(desiredDigest, hasGeneratedHeader = true)
private val recordedFile = OutputPathOccupant.RegularFile(recordedDigest, hasGeneratedHeader = true)
private val editedFile = OutputPathOccupant.RegularFile(editedDigest, hasGeneratedHeader = true)
private val handWrittenFile = OutputPathOccupant.RegularFile(editedDigest, hasGeneratedHeader = false)

private val requested =
    RequestedPathEvidence(
        path = path,
        indexPath = null,
        fragmentSource = null,
        occupant = OutputPathOccupant.Absent,
        recordedDigest = null,
        isAdopted = false,
    )
private val dropped =
    DroppedPathEvidence(
        path = path,
        indexPath = null,
        fragmentSource = null,
        occupant = recordedFile,
        recordedDigest = recordedDigest,
        sameFileAsRequested = null,
    )

private data class OwnershipCase<Evidence, Outcome>(
    val state: String,
    val evidence: Evidence,
    val expectation: String,
    val expected: Outcome,
)

private val requestedPathCases: List<OwnershipCase<RequestedPathEvidence, PlannedOutput>> =
    listOf(
        OwnershipCase(
            state = "a requested path that is a linked fragment, tracked by Git, recorded, and adopted",
            evidence =
            requested.copy(
                indexPath = path.value,
                fragmentSource = fragmentSource,
                occupant = recordedFile,
                recordedDigest = recordedDigest,
                isAdopted = true,
            ),
            expectation = "it is a conflict with the fragment",
            expected = OutputConflict(path, ConflictReason.FragmentSource(fragmentSource)),
        ),
        OwnershipCase(
            state = "a requested path that Git tracks and Loadout has no record of",
            evidence = requested.copy(indexPath = "docs/Agents.md", occupant = OutputPathOccupant.SymbolicLink),
            expectation = "it preserves the tracked file under Git's spelling",
            expected = RequestedOutputAction.PreserveTracked(path, "docs/Agents.md"),
        ),
        OwnershipCase(
            state = "a requested path that Git tracks and Loadout has a record of",
            evidence =
            requested.copy(indexPath = path.value, occupant = recordedFile, recordedDigest = recordedDigest),
            expectation = "it releases the tracked file",
            expected = RequestedOutputAction.ReleaseTracked(path, ReleaseReason.TrackedByGit(path.value)),
        ),
        OwnershipCase(
            state = "a requested path with no file and no record",
            evidence = requested,
            expectation = "it creates a newly requested file",
            expected = RequestedOutputAction.Create(path, CreationCause.NewlyRequested),
        ),
        OwnershipCase(
            state = "a requested path with a record and no file",
            evidence = requested.copy(recordedDigest = recordedDigest),
            expectation = "it creates the file that is missing from disk",
            expected = RequestedOutputAction.Create(path, CreationCause.MissingFromDisk),
        ),
        OwnershipCase(
            state = "a requested file that matches its record and the desired content",
            evidence = requested.copy(occupant = desiredFile, recordedDigest = desiredDigest),
            expectation = "it retains the file",
            expected = RequestedOutputAction.Retain(path),
        ),
        OwnershipCase(
            state = "a requested file that matches only its record",
            evidence = requested.copy(occupant = recordedFile, recordedDigest = recordedDigest),
            expectation = "it replaces the file",
            expected = RequestedOutputAction.Replace(path, recordedDigest),
        ),
        OwnershipCase(
            state = "a requested file that matches the desired content and has no record",
            evidence = requested.copy(occupant = desiredFile),
            expectation = "it leaves the file unmanaged",
            expected = RequestedOutputAction.LeaveUnmanaged(path),
        ),
        OwnershipCase(
            state = "a requested file that matches the desired content and differs from its record",
            evidence = requested.copy(occupant = desiredFile, recordedDigest = recordedDigest),
            expectation = "it releases the stale record",
            expected = RequestedOutputAction.ReleaseStaleRecord(path),
        ),
        OwnershipCase(
            state = "a requested file without a generated header or a record",
            evidence = requested.copy(occupant = handWrittenFile),
            expectation = "it is a conflict with a hand-written file",
            expected = OutputConflict(path, ConflictReason.HandWritten),
        ),
        OwnershipCase(
            state = "a requested file with a generated header and no record",
            evidence = requested.copy(occupant = editedFile),
            expectation = "it is a conflict with an unrecorded output",
            expected = OutputConflict(path, ConflictReason.UnrecordedOutput),
        ),
        OwnershipCase(
            state = "a requested file that differs from its record",
            evidence = requested.copy(occupant = editedFile, recordedDigest = recordedDigest),
            expectation = "it is a conflict with an edited output",
            expected = OutputConflict(path, ConflictReason.EditedOutput),
        ),
        OwnershipCase(
            state = "a requested file that differs from its record and lost its generated header",
            evidence = requested.copy(occupant = handWrittenFile, recordedDigest = recordedDigest),
            expectation = "it is a conflict with an edited output",
            expected = OutputConflict(path, ConflictReason.EditedOutput),
        ),
        OwnershipCase(
            state = "an adopted hand-written file",
            evidence = requested.copy(occupant = handWrittenFile, isAdopted = true),
            expectation = "it adopts the file as hand-written",
            expected = RequestedOutputAction.Adopt(path, editedDigest, ConflictReason.HandWritten),
        ),
        OwnershipCase(
            state = "an adopted file that matches the desired content and has no record",
            evidence = requested.copy(occupant = desiredFile, isAdopted = true),
            expectation = "it adopts the file as an unrecorded output",
            expected = RequestedOutputAction.Adopt(path, desiredDigest, ConflictReason.UnrecordedOutput),
        ),
        OwnershipCase(
            state = "an adopted file that matches the desired content and differs from its record",
            evidence = requested.copy(occupant = desiredFile, recordedDigest = recordedDigest, isAdopted = true),
            expectation = "it adopts the file as an edited output",
            expected = RequestedOutputAction.Adopt(path, desiredDigest, ConflictReason.EditedOutput),
        ),
        OwnershipCase(
            state = "an adopted path occupied by a symbolic link",
            evidence = requested.copy(occupant = OutputPathOccupant.SymbolicLink, isAdopted = true),
            expectation = "it is a conflict with the symbolic link",
            expected = OutputConflict(path, ConflictReason.SymbolicLink),
        ),
        OwnershipCase(
            state = "a requested path occupied by a directory",
            evidence = requested.copy(occupant = OutputPathOccupant.NotARegularFile),
            expectation = "it is a conflict with something other than a regular file",
            expected = OutputConflict(path, ConflictReason.NotARegularFile),
        ),
        OwnershipCase(
            state = "a requested path beneath a symbolic link",
            evidence = requested.copy(occupant = OutputPathOccupant.BeneathSymbolicLink("docs")),
            expectation = "it is a conflict that names the link",
            expected = OutputConflict(path, ConflictReason.BeneathSymbolicLink("docs")),
        ),
        OwnershipCase(
            state = "a requested path beneath a file",
            evidence = requested.copy(occupant = OutputPathOccupant.BeneathNonDirectory("docs")),
            expectation = "it is a conflict that names the file",
            expected = OutputConflict(path, ConflictReason.BeneathNonDirectory("docs")),
        ),
        OwnershipCase(
            state = "a requested path beneath a nested repository",
            evidence = requested.copy(occupant = OutputPathOccupant.BeneathNestedRepository("docs")),
            expectation = "it is a conflict that names the repository",
            expected = OutputConflict(path, ConflictReason.BeneathNestedRepository("docs")),
        ),
        OwnershipCase(
            state = "a requested path that cannot be inspected",
            evidence = requested.copy(occupant = OutputPathOccupant.Uninspectable(accessError)),
            expectation = "it is a conflict that carries the error",
            expected = OutputConflict(path, ConflictReason.Uninspectable(accessError)),
        ),
    )

private val droppedPathCases: List<OwnershipCase<DroppedPathEvidence, DroppedOutputAction>> =
    listOf(
        OwnershipCase(
            state = "a dropped path that is tracked by Git and names the same file as a requested path",
            evidence = dropped.copy(indexPath = path.value, sameFileAsRequested = requestedAlias),
            expectation = "it forgets the path",
            expected = DroppedOutputAction.Forget(path),
        ),
        OwnershipCase(
            state = "a dropped path that names the same file as a requested path and cannot be inspected",
            evidence =
            dropped.copy(
                sameFileAsRequested = requestedAlias,
                occupant = OutputPathOccupant.Uninspectable(accessError),
            ),
            expectation = "it forgets the path",
            expected = DroppedOutputAction.Forget(path),
        ),
        OwnershipCase(
            state = "a dropped path that Git tracks and has no working copy",
            evidence = dropped.copy(indexPath = path.value, occupant = OutputPathOccupant.Absent),
            expectation = "it releases the path because Git tracks it",
            expected = DroppedOutputAction.Release(path, ReleaseReason.TrackedByGit(path.value)),
        ),
        OwnershipCase(
            state = "a dropped path that is a linked fragment and a symbolic link",
            evidence = dropped.copy(fragmentSource = fragmentSource, occupant = OutputPathOccupant.SymbolicLink),
            expectation = "it releases the link because a loadout links it",
            expected = DroppedOutputAction.Release(path, ReleaseReason.FragmentSource(fragmentSource)),
        ),
        OwnershipCase(
            state = "a dropped path that is tracked by Git and a linked fragment",
            evidence = dropped.copy(indexPath = "docs/Agents.md", fragmentSource = fragmentSource),
            expectation = "it releases the file because Git tracks it",
            expected = DroppedOutputAction.Release(path, ReleaseReason.TrackedByGit("docs/Agents.md")),
        ),
        OwnershipCase(
            state = "a dropped path that is a linked fragment and unchanged",
            evidence = dropped.copy(fragmentSource = fragmentSource),
            expectation = "it releases the file because a loadout links it",
            expected = DroppedOutputAction.Release(path, ReleaseReason.FragmentSource(fragmentSource)),
        ),
        OwnershipCase(
            state = "a dropped path occupied by a symbolic link",
            evidence = dropped.copy(occupant = OutputPathOccupant.SymbolicLink),
            expectation = "it releases the link",
            expected = DroppedOutputAction.Release(path, ReleaseReason.SymbolicLink),
        ),
        OwnershipCase(
            state = "a dropped path beneath a symbolic link",
            evidence = dropped.copy(occupant = OutputPathOccupant.BeneathSymbolicLink("docs")),
            expectation = "it releases the file and names the link",
            expected = DroppedOutputAction.Release(path, ReleaseReason.BeneathSymbolicLink("docs")),
        ),
        OwnershipCase(
            state = "a dropped path beneath a nested repository",
            evidence = dropped.copy(occupant = OutputPathOccupant.BeneathNestedRepository("docs")),
            expectation = "it releases the file and names the repository",
            expected = DroppedOutputAction.Release(path, ReleaseReason.BeneathNestedRepository("docs")),
        ),
        OwnershipCase(
            state = "a dropped path with no file",
            evidence = dropped.copy(occupant = OutputPathOccupant.Absent),
            expectation = "it forgets the path",
            expected = DroppedOutputAction.Forget(path),
        ),
        OwnershipCase(
            state = "a dropped path whose parent directory became a file",
            evidence = dropped.copy(occupant = OutputPathOccupant.BeneathNonDirectory("docs")),
            expectation = "it forgets the path",
            expected = DroppedOutputAction.Forget(path),
        ),
        OwnershipCase(
            state = "a dropped path that names the same file as a requested path",
            evidence = dropped.copy(sameFileAsRequested = requestedAlias),
            expectation = "it forgets the path",
            expected = DroppedOutputAction.Forget(path),
        ),
        OwnershipCase(
            state = "a dropped path that cannot be inspected",
            evidence = dropped.copy(occupant = OutputPathOccupant.Uninspectable(accessError)),
            expectation = "it defers the removal",
            expected = DroppedOutputAction.DeferRemoval(path, recordedDigest, accessError),
        ),
        OwnershipCase(
            state = "a dropped file that matches its record",
            evidence = dropped,
            expectation = "it removes the file",
            expected = DroppedOutputAction.Remove(path, recordedDigest),
        ),
        OwnershipCase(
            state = "a dropped file that differs from its record",
            evidence = dropped.copy(occupant = editedFile),
            expectation = "it releases the edited file",
            expected = DroppedOutputAction.Release(path, ReleaseReason.Edited),
        ),
        OwnershipCase(
            state = "a dropped path occupied by a directory",
            evidence = dropped.copy(occupant = OutputPathOccupant.NotARegularFile),
            expectation = "it releases whatever occupies the path",
            expected = DroppedOutputAction.Release(path, ReleaseReason.NotARegularFile),
        ),
    )

private val adoptionCases: List<OwnershipCase<RequestedPathEvidence, AdoptionRejection?>> =
    listOf(
        OwnershipCase(
            state = "an adopted path that is a linked fragment and tracked by Git",
            evidence = requested.copy(indexPath = path.value, fragmentSource = fragmentSource, isAdopted = true),
            expectation = "it leaves the fragment to be reported as a conflict",
            expected = null,
        ),
        OwnershipCase(
            state = "an adopted path that Git tracks",
            evidence = requested.copy(indexPath = path.value, occupant = handWrittenFile, isAdopted = true),
            expectation = "it rejects the adoption because Git tracks the file",
            expected = AdoptionRejection.TrackedByGit(path.value),
        ),
        OwnershipCase(
            state = "an adopted path with no file",
            evidence = requested.copy(isAdopted = true),
            expectation = "it rejects the adoption because the file is absent",
            expected = AdoptionRejection.Absent(path.value),
        ),
        OwnershipCase(
            state = "an adopted file that matches its record",
            evidence = requested.copy(occupant = recordedFile, recordedDigest = recordedDigest, isAdopted = true),
            expectation = "it rejects the adoption because Loadout already manages the file",
            expected = AdoptionRejection.AlreadyManaged(path.value),
        ),
        OwnershipCase(
            state = "an adopted file that differs from its record",
            evidence = requested.copy(occupant = editedFile, recordedDigest = recordedDigest, isAdopted = true),
            expectation = "it accepts the adoption",
            expected = null,
        ),
        OwnershipCase(
            state = "an adopted symbolic link",
            evidence = requested.copy(occupant = OutputPathOccupant.SymbolicLink, isAdopted = true),
            expectation = "it leaves the link to be reported as a conflict",
            expected = null,
        ),
    )

class OutputOwnershipSpec : BehaviorSpec({
    requestedPathCases.forEach { case ->
        Given(case.state) {
            When("an action is chosen for the path") {
                val plannedOutput = chooseRequestedOutput(case.evidence, desiredDigest)

                Then(case.expectation) {
                    plannedOutput shouldBe case.expected
                }
            }
        }
    }

    droppedPathCases.forEach { case ->
        Given(case.state) {
            When("an action is chosen for the path") {
                val action = chooseDroppedOutput(case.evidence)

                Then(case.expectation) {
                    action shouldBe case.expected
                }
            }
        }
    }

    adoptionCases.forEach { case ->
        Given(case.state) {
            When("the adoption is checked") {
                val rejection = rejectAdoption(case.evidence)

                Then(case.expectation) {
                    rejection shouldBe case.expected
                }
            }
        }
    }
})
