@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.cli

import cli.commands.extension.SuggestedCommand
import cli.commands.extension.echoStoppedActivation
import cli.commands.extension.operand
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.testing.test
import domain.entity.ChangeFailure
import domain.entity.CompletedBackup
import domain.entity.ConflictReason
import domain.entity.ContentDigest
import domain.entity.CreationCause
import domain.entity.DroppedOutputAction
import domain.entity.LocalLoadoutState
import domain.entity.LocalLoadoutStateReading
import domain.entity.OutputActions
import domain.entity.OutputBackupFailure
import domain.entity.OutputChanges
import domain.entity.OutputFileBackupReason
import domain.entity.OutputPlan
import domain.entity.OutputPlanApplication
import domain.entity.PendingCleanup
import domain.entity.PreparationFailure
import domain.entity.ReleaseReason
import domain.entity.RenderedOutput
import domain.entity.RepositorySettings
import domain.entity.RequestedOutputAction
import domain.entity.error.LoadoutError
import domain.guidance.GuidanceInjection
import domain.policy.OutputFilePath
import domain.policy.SettingsLayer
import domain.policy.repairRepositorySettings
import domain.settings.RepositorySettingsReading
import domain.usecase.ActivationContext
import domain.usecase.ConfigureGitIgnoreRulesResult
import domain.usecase.LoadoutActivation
import domain.usecase.OutputFilesResolution
import domain.usecase.OutputFilesSource
import domain.usecase.OutputFilesSubstitute
import domain.usecase.RepositoryModeSelection
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import unit.policy.loadoutFileLocations

private val agentsPath = OutputFilePath("AGENTS.md")
private val claudePath = OutputFilePath("CLAUDE.md")
private val generatedDigest = ContentDigest("generated")
private val editedDigest = ContentDigest("edited")
private val saveError = LoadoutError.FileSystemError("The disk is full")
private val accessError = LoadoutError.FileSystemError("The path is locked")
private val previousDigest = ContentDigest("previous")
private val previousState = LocalLoadoutState("previous", mapOf(agentsPath to previousDigest))
private val stateWithAgentsRecord = previousState.copy(managedOutputs = mapOf(agentsPath to generatedDigest))
private val stateWithBothRecords =
    LocalLoadoutState(activeLoadoutName = null, mapOf(agentsPath to generatedDigest, claudePath to generatedDigest))
private val agentsBackup =
    CompletedBackup.OutputFile(
        originalPath = agentsPath,
        backupPath = "backups/AGENTS.md.backup",
        reason = OutputFileBackupReason.HandWrittenFile("fragments/agents.md"),
    )

private val removedPath = OutputFilePath("GEMINI.md")
private val releasedPath = OutputFilePath("docs/AGENTS.md")
private val pendingPath = OutputFilePath("docs/CLAUDE.md")
private const val RETRY_HEADING = "To try again, run:\n"
private const val RETRY_AFTER_REPAIR_HEADING =
    "Fix .loadout.json first. Otherwise, the retry will only update files Loadout already manages. Then run:\n"

private data class StoppedCase(
    val description: String,
    val application: OutputPlanApplication.Incomplete,
    val expectedReport: String,
    val expectedRetryCommand: String,
    val agentsAction: RequestedOutputAction = adopt(agentsPath),
    val dropped: List<DroppedOutputAction> = emptyList(),
    val outputFilesSource: OutputFilesSource = OutputFilesSource.BuiltInDefault,
    val expectedRetryHeading: String = RETRY_HEADING,
)

private fun unknownRepositoryList(substitute: OutputFilesSubstitute) =
    OutputFilesSource.Fallback(SettingsLayer.Repository, substitute)

private val agentsNotRecorded =
    interrupted(
        savedState = previousState,
        writtenFiles = listOf(agentsPath),
        failure = ChangeFailure.RecordNotSaved(agentsPath, saveError),
    )
private val agentsNotRecordedReport =
    """
    Could not record AGENTS.md as managed: The disk is full
    Files already written: AGENTS.md
    """.trimIndent()

private val stoppedCases =
    listOf(
        StoppedCase(
            description = "whose second adopted file changed before its backup",
            application =
            OutputPlanApplication.NotStarted(
                LocalLoadoutStateReading.Readable(previousState),
                PreparationFailure.OutputNotBackedUp(
                    claudePath,
                    OutputBackupFailure.ChangedSinceInspection,
                    completedBackups = listOf(agentsBackup),
                ),
            ),
            expectedReport =
            """
            Warning: Backed up AGENTS.md to backups/AGENTS.md.backup; Loadout did not generate it.
            Could not back up CLAUDE.md, so no output files were changed: it changed after Loadout inspected it
            """.trimIndent(),
            expectedRetryCommand = "loadout use team --adopt AGENTS.md --adopt CLAUDE.md",
        ),
        StoppedCase(
            description = "whose second adopted file changed before its write",
            application =
            interrupted(
                savedState = stateWithAgentsRecord,
                writtenFiles = listOf(agentsPath),
                failure = ChangeFailure.ChangedSinceInspection(claudePath),
            ),
            expectedReport =
            """
            Did not write CLAUDE.md because it changed after Loadout inspected it
            Files already written: AGENTS.md
            """.trimIndent(),
            expectedRetryCommand = "loadout use team --adopt CLAUDE.md",
        ),
        StoppedCase(
            description = "whose first adopted file was written but not recorded",
            application = agentsNotRecorded,
            expectedReport = agentsNotRecordedReport,
            expectedRetryCommand = "loadout use team --adopt AGENTS.md --adopt CLAUDE.md",
        ),
        StoppedCase(
            description = "whose first created file was written but not recorded",
            application = agentsNotRecorded,
            agentsAction = RequestedOutputAction.Create(agentsPath, CreationCause.NewlyRequested),
            expectedReport = agentsNotRecordedReport,
            expectedRetryCommand = "loadout use team --adopt AGENTS.md --adopt CLAUDE.md",
        ),
        StoppedCase(
            description = "whose first replaced file was written but not recorded",
            application = agentsNotRecorded,
            agentsAction = RequestedOutputAction.Replace(agentsPath, previousDigest),
            expectedReport = agentsNotRecordedReport,
            expectedRetryCommand = "loadout use team --adopt AGENTS.md --adopt CLAUDE.md",
        ),
        StoppedCase(
            description = "whose first adopted file already matched and was recorded before the second write failed",
            application =
            interrupted(
                savedState = stateWithAgentsRecord,
                writtenFiles = emptyList(),
                failure = ChangeFailure.WriteFailed(claudePath, saveError),
            ),
            agentsAction = adopt(agentsPath, observedDigest = generatedDigest),
            expectedReport = "Could not write CLAUDE.md: The disk is full",
            expectedRetryCommand = "loadout use team --adopt CLAUDE.md",
        ),
        StoppedCase(
            description = "whose first adopted file differs from its record and could not be written",
            application =
            interrupted(
                savedState = stateWithAgentsRecord,
                writtenFiles = emptyList(),
                failure = ChangeFailure.WriteFailed(agentsPath, saveError),
            ),
            expectedReport = "Could not write AGENTS.md: The disk is full",
            expectedRetryCommand = "loadout use team --adopt AGENTS.md --adopt CLAUDE.md",
        ),
        StoppedCase(
            description = "whose removals could not be recorded",
            application = removalsNotRecorded(pendingCleanup = emptyList()),
            expectedReport =
            """
            The disk is full
            Files already written: AGENTS.md, CLAUDE.md
            Files already removed: GEMINI.md
            """.trimIndent(),
            expectedRetryCommand = "loadout use team",
        ),
        StoppedCase(
            description = "that released a file and failed to remove another before its last save failed",
            application = removalsNotRecorded(listOf(PendingCleanup(pendingPath, accessError))),
            dropped =
            listOf(
                DroppedOutputAction.Remove(removedPath, previousDigest),
                DroppedOutputAction.Release(releasedPath, ReleaseReason.Edited),
                DroppedOutputAction.Remove(pendingPath, previousDigest),
            ),
            expectedReport =
            """
            The disk is full
            Files already written: AGENTS.md, CLAUDE.md
            Files already removed: GEMINI.md
            Kept docs/AGENTS.md, which Loadout no longer manages: it was edited.
            Could not remove docs/CLAUDE.md: The path is locked. Run 'loadout sync' to try again.
            """.trimIndent(),
            expectedRetryCommand = "loadout use team",
        ),
        StoppedCase(
            description = "that would have released a file but failed on its second write",
            application =
            interrupted(
                savedState = stateWithAgentsRecord,
                writtenFiles = listOf(agentsPath),
                failure = ChangeFailure.WriteFailed(claudePath, saveError),
            ),
            dropped = listOf(DroppedOutputAction.Release(releasedPath, ReleaseReason.Edited)),
            expectedReport =
            """
            Could not write CLAUDE.md: The disk is full
            Files already written: AGENTS.md
            """.trimIndent(),
            expectedRetryCommand = "loadout use team --adopt CLAUDE.md",
        ),
        StoppedCase(
            description = "of the built-in files for an unknown list that recorded its first file",
            application =
            interrupted(
                savedState = stateWithAgentsRecord,
                writtenFiles = listOf(agentsPath),
                failure = ChangeFailure.WriteFailed(claudePath, saveError),
            ),
            outputFilesSource = unknownRepositoryList(OutputFilesSubstitute.BuiltInDefault),
            expectedReport =
            """
            Could not write CLAUDE.md: The disk is full
            Files already written: AGENTS.md
            """.trimIndent(),
            expectedRetryHeading = RETRY_AFTER_REPAIR_HEADING,
            expectedRetryCommand = "loadout use team --adopt CLAUDE.md",
        ),
        StoppedCase(
            description = "of the managed files for an unknown list",
            application =
            interrupted(
                savedState = stateWithAgentsRecord,
                writtenFiles = emptyList(),
                failure = ChangeFailure.WriteFailed(claudePath, saveError),
            ),
            agentsAction = RequestedOutputAction.Retain(agentsPath),
            outputFilesSource = unknownRepositoryList(OutputFilesSubstitute.ManagedFiles),
            expectedReport =
            """
            Until .loadout.json is fixed, Loadout will keep managing the same output files.
            Could not write CLAUDE.md: The disk is full
            """.trimIndent(),
            expectedRetryCommand = "loadout use team --adopt CLAUDE.md",
        ),
        StoppedCase(
            description = "of the built-in files for an unknown list that recorded no file",
            application =
            interrupted(
                savedState = LocalLoadoutState(activeLoadoutName = null, managedOutputs = emptyMap()),
                writtenFiles = emptyList(),
                failure = ChangeFailure.WriteFailed(agentsPath, saveError),
            ),
            outputFilesSource = unknownRepositoryList(OutputFilesSubstitute.BuiltInDefault),
            expectedReport = "Could not write AGENTS.md: The disk is full",
            expectedRetryCommand = "loadout use team --adopt AGENTS.md --adopt CLAUDE.md",
        ),
        StoppedCase(
            description = "of the built-in files for an unknown list that recorded every file but not its selection",
            application =
            interrupted(
                savedState = stateWithBothRecords,
                writtenFiles = listOf(agentsPath, claudePath),
                failure = ChangeFailure.LocalStateNotSaved(saveError),
            ),
            outputFilesSource = unknownRepositoryList(OutputFilesSubstitute.BuiltInDefault),
            expectedReport =
            """
            The disk is full
            Files already written: AGENTS.md, CLAUDE.md
            """.trimIndent(),
            expectedRetryCommand = "loadout use team",
        ),
    )

private fun adopt(
    path: OutputFilePath,
    observedDigest: ContentDigest = editedDigest,
) = RequestedOutputAction.Adopt(path, observedDigest, ConflictReason.HandWritten)

private fun removalsNotRecorded(pendingCleanup: List<PendingCleanup>) =
    OutputPlanApplication.RemovalsNotRecorded(
        localState =
        LocalLoadoutStateReading.Readable(
            LocalLoadoutState("team", mapOf(agentsPath to generatedDigest, claudePath to generatedDigest))
        ),
        changes =
        OutputChanges(
            backups = emptyList(),
            writtenFiles = listOf(agentsPath, claudePath),
            removedFiles = listOf(removedPath),
        ),
        pendingCleanup = pendingCleanup,
        error = saveError,
    )

private fun interrupted(
    savedState: LocalLoadoutState,
    writtenFiles: List<OutputFilePath>,
    failure: ChangeFailure,
) = OutputPlanApplication.Interrupted(
    localState = LocalLoadoutStateReading.Readable(savedState),
    backups = emptyList(),
    writtenFiles = writtenFiles,
    failure = failure,
)

private fun StoppedCase.toActivation(): LoadoutActivation.Stopped =
    LoadoutActivation.Stopped(
        context =
        ActivationContext(
            repositorySettings =
            RepositorySettingsReading.Readable(repairRepositorySettings(RepositorySettings(), loadoutFileLocations)),
            outputFiles =
            OutputFilesResolution(
                outputFiles = listOf(agentsPath, claudePath),
                source = outputFilesSource,
                generalUserSettingsWarnings = emptyList(),
                repositorySpecificUserSettingsWarnings = emptyList(),
            ),
        ),
        plan =
        OutputPlan.Ready(
            rendered = RenderedOutput(
                "team",
                fragmentCount = 1,
                content = "Generated guidance",
                digest = generatedDigest,
                guidanceInjection = GuidanceInjection.Enabled
            ),
            localState = LocalLoadoutStateReading.Readable(previousState),
            actions =
            OutputActions(
                requested = listOf(agentsAction, adopt(claudePath)),
                dropped = dropped,
            ),
        ),
        application = application,
        ignoreRules = ConfigureGitIgnoreRulesResult.NotAGitRepository,
    )

private class RenderingCommand(private val activation: LoadoutActivation.Stopped) : CliktCommand() {
    override fun run() {
        echoStoppedActivation(
            activation,
            retryCommand = SuggestedCommand("use", operand("team")),
            modeSelection = RepositoryModeSelection.Recorded,
        )
    }
}

class StoppedActivationRenderingSpec : BehaviorSpec({
    stoppedCases.forEach { case ->
        Given("an activation ${case.description}") {
            When("it is rendered") {
                val result = RenderingCommand(case.toActivation()).test("")

                Then("it reports the failure and what was completed") {
                    result.stderr.substringBefore(case.expectedRetryHeading) shouldBe "${case.expectedReport}\n"
                }

                Then("it suggests a retry that adopts only the files that still need it") {
                    result.stderr.substringAfter(case.expectedRetryHeading) shouldBe "  ${case.expectedRetryCommand}\n"
                }
            }
        }
    }
})
