package cli.commands.extension

import cli.Constants
import com.github.ajalt.clikt.core.CliktCommand
import domain.entity.ChangeFailure
import domain.entity.CompletedBackup
import domain.entity.ConflictReason
import domain.entity.LinkedFragmentSource
import domain.entity.LocalLoadoutStateReading
import domain.entity.OutputActions
import domain.entity.OutputBackupFailure
import domain.entity.OutputConflict
import domain.entity.OutputFileBackupReason
import domain.entity.OutputPlan
import domain.entity.OutputPlanApplication
import domain.entity.PendingCleanup
import domain.entity.PreparationFailure
import domain.entity.ReleaseReason
import domain.entity.ReleasingAction
import domain.entity.RequestedOutputAction
import domain.policy.FragmentsHomeReading
import domain.policy.OutputFilePath
import domain.policy.SettingsLayer
import domain.policy.reportUnreadableSettings
import domain.usecase.ActivationContext
import domain.usecase.ConfigureGitIgnoreRulesResult
import domain.usecase.GitVisibility
import domain.usecase.LoadoutActivation
import domain.usecase.OutputFilesSource
import domain.usecase.OutputFilesSubstitute
import domain.usecase.RepositoryModeSelection
import domain.usecase.layerToRepairBeforeRetry
import domain.usecase.pathsToAdoptOnRetry

private val SYNC_ARGUMENTS = listOf("sync")

private data class FragmentMove(
    val originalPath: OutputFilePath,
    val backupPath: String,
    val fragmentPath: String,
)

val LoadoutActivation.isComplete: Boolean
    get() = this is LoadoutActivation.Finished && application.pendingCleanup.isEmpty()

/** [retryArguments] are the `loadout` arguments to suggest after a conflict or a failure, without `--adopt` options. */
fun CliktCommand.echoLoadoutActivation(
    activation: LoadoutActivation,
    composedContentLength: Int,
    retryArguments: List<String>,
) {
    when (activation) {
        is LoadoutActivation.Blocked -> echoBlockedActivation(activation, retryArguments)
        is LoadoutActivation.Stopped ->
            echoStoppedActivation(activation, retryArguments, RepositoryModeSelection.Recorded)

        is LoadoutActivation.Finished -> {
            echoSettingsWarnings(activation.context)
            echoGitIgnoreRulesWarning(activation.ignoreRules, "loadout sync", RepositoryModeSelection.Recorded)
            echoCompletedActivation(activation, composedContentLength)
        }
    }
}

fun CliktCommand.echoBlockedActivation(
    activation: LoadoutActivation.Blocked,
    retryArguments: List<String>,
) {
    echoSettingsWarnings(activation.context)
    echoUnreadableLocalStateWarning(activation.plan.localState)
    val outputFilesSource = activation.context.outputFiles.source
    val settingsAreReadable = !activation.context.repositorySettings.warnings.reportUnreadableSettings

    if (!settingsAreReadable) echoRepositorySettingsRepair(outputFilesSource, retryArguments)
    echoConflicts(
        plan = activation.plan,
        retryArguments = retryArguments,
        suggestsChangingOutputFiles = settingsAreReadable && outputFilesSource !is OutputFilesSource.Fallback,
    )
}

private fun CliktCommand.echoRepositorySettingsRepair(
    outputFilesSource: OutputFilesSource,
    retryArguments: List<String>,
) {
    val retryCommand = loadoutCommandLine(retryArguments)
    val repair = "Fix ${Constants.REPOSITORY_SETTINGS_FILE} and run '$retryCommand'."

    if (
        outputFilesSource is OutputFilesSource.Fallback &&
        outputFilesSource.substitute == OutputFilesSubstitute.BuiltInDefault
    ) {
        echo("$repair Until then, Loadout uses its default output files.", err = true)
    } else {
        echo(repair, err = true)
    }
}

fun CliktCommand.echoStoppedActivation(
    activation: LoadoutActivation.Stopped,
    retryArguments: List<String>,
    modeSelection: RepositoryModeSelection,
) {
    val retryCommand = loadoutCommandLine(retryArguments, activation.pathsToAdoptOnRetry.map(OutputFilePath::value))

    echoSettingsWarnings(activation.context)
    echoUnreadableLocalStateWarning(activation.plan.localState)
    echoIncompleteApplication(
        application = activation.application,
        actions = activation.plan.actions,
        followUpArguments = followUpArguments(activation.ignoreRules, retryArguments, modeSelection),
    )
    echoGitIgnoreRulesWarning(activation.ignoreRules, retryCommand, modeSelection)
    when (activation.layerToRepairBeforeRetry) {
        SettingsLayer.Repository -> echoRetryCommandAfterRepair(Constants.REPOSITORY_SETTINGS_FILE, retryCommand)
        SettingsLayer.User -> echoRetryCommandAfterRepair("your user settings", retryCommand)
        null -> echoRetryCommand(retryCommand)
    }
}

private fun CliktCommand.echoRetryCommandAfterRepair(
    settingsToFix: String,
    retryCommand: String,
) {
    echo(
        "Fix $settingsToFix first, because until then Loadout keeps only the files that it already manages. Then run:",
        err = true,
    )
    echo("  $retryCommand", err = true)
}

/** `sync` reads the mode from the exclude file, so `init` suggests itself again while the mode is unrecorded. */
fun followUpArguments(
    ignoreRules: ConfigureGitIgnoreRulesResult,
    retryArguments: List<String>,
    modeSelection: RepositoryModeSelection,
): List<String> =
    when (modeSelection) {
        is RepositoryModeSelection.Requested ->
            if (ignoreRules is ConfigureGitIgnoreRulesResult.Failed) retryArguments else SYNC_ARGUMENTS

        RepositoryModeSelection.Recorded -> SYNC_ARGUMENTS
    }

fun CliktCommand.echoRetryCommand(command: String) {
    echo("To try again, run:", err = true)
    echo("  $command", err = true)
}

fun ActivationContext.hasSettingsWarnings(group: SettingsWarningGroup): Boolean =
    when (group) {
        SettingsWarningGroup.RepositorySettings -> repositorySettings.warnings
        SettingsWarningGroup.GeneralUserSettings -> outputFiles.generalUserSettingsWarnings
        SettingsWarningGroup.RepositorySpecificUserSettings -> outputFiles.repositorySpecificUserSettingsWarnings
    }.isNotEmpty()

fun CliktCommand.echoSettingsWarnings(
    context: ActivationContext,
    groups: List<SettingsWarningGroup> = SettingsWarningGroup.entries,
) {
    if (SettingsWarningGroup.RepositorySettings in groups) {
        echoRepositorySettingsWarnings(context.repositorySettings.warnings)
    }
    echoOutputFilesWarnings(context.outputFiles, groups)
}

// Warnings go to stderr so they survive the auto-sync hooks, which discard stdout.
fun CliktCommand.echoUnreadableLocalStateWarning(localState: LocalLoadoutStateReading) {
    when (localState) {
        is LocalLoadoutStateReading.Readable -> Unit
        is LocalLoadoutStateReading.Unreadable ->
            echo(
                "Warning: ${localState.error.message}, so Loadout has no record of the files it wrote.",
                err = true,
            )
    }
}

private fun CliktCommand.echoConflicts(
    plan: OutputPlan.Blocked,
    retryArguments: List<String>,
    suggestsChangingOutputFiles: Boolean,
) {
    val (adoptable, notAdoptable) =
        plan.conflicts.toList().partition { conflict -> conflict.reason is ConflictReason.Adoptable }
    val pathsToAdopt = (plan.withheldActions.adoptions + adoptable).map { output -> output.path.value }
    val pronoun = if (adoptable.size == 1) "it" else "them"

    echo("No output files were changed. Resolve these conflicts first:", err = true)
    echoConflictList(notAdoptable.ifEmpty { adoptable })

    if (pathsToAdopt.isNotEmpty()) {
        if (notAdoptable.isEmpty()) {
            echo("To back $pronoun up and let Loadout replace $pronoun, run:", err = true)
        } else {
            echo("Once those are resolved, run:", err = true)
        }
        echo("  ${loadoutCommandLine(retryArguments, pathsToAdopt)}", err = true)
    }
    if (adoptable.isNotEmpty()) {
        if (notAdoptable.isNotEmpty()) {
            echo("That command backs up and replaces:", err = true)
            echoConflictList(adoptable)
        }
        echo(describeAlternativesToAdopting(adoptable, suggestsChangingOutputFiles), err = true)
    }
}

/**
 * Generated text already comes from fragments, so moving the file into one would repeat them. A `loadout config` change
 * drops settings that Loadout cannot read or rejects, so the advice leaves it out while the settings are unreadable or
 * the output file list is unknown.
 */
private fun describeAlternativesToAdopting(
    conflicts: List<OutputConflict>,
    suggestsChangingOutputFiles: Boolean,
): String {
    val (handWritten, generated) = conflicts.partition { conflict -> conflict.reason == ConflictReason.HandWritten }
    val filesToMove =
        when {
            generated.isNotEmpty() -> handWritten.map(OutputConflict::path).describe()
            handWritten.size == 1 -> "it"
            else -> "them"
        }
    val destination = if (handWritten.size == 1) "a fragment" else "fragments"
    val alternatives =
        listOfNotNull(
            "move $filesToMove into $destination".takeIf { handWritten.isNotEmpty() },
            "change the output files with 'loadout config'".takeIf { suggestsChangingOutputFiles },
        )

    return listOfNotNull(
        "Put lasting guidance in a fragment.".takeIf { generated.isNotEmpty() },
        "You can also ${alternatives.joinToString(", or ")}.".takeIf { alternatives.isNotEmpty() },
    ).joinToString(" ")
}

private fun CliktCommand.echoConflictList(conflicts: List<OutputConflict>) {
    conflicts.forEach { conflict -> echo("  • ${conflict.path.value}: ${conflict.reason.describe()}", err = true) }
}

private fun CliktCommand.echoIncompleteApplication(
    application: OutputPlanApplication.Incomplete,
    actions: OutputActions,
    followUpArguments: List<String>,
) {
    when (application) {
        is OutputPlanApplication.NotStarted ->
            when (val failure = application.failure) {
                is PreparationFailure.LocalStateNotSaved -> {
                    echo(failure.error.message, err = true)
                    echo("No output files were changed.", err = true)
                }

                is PreparationFailure.LocalStateNotBackedUp ->
                    echoFailedBackup(failure.path, failure.error.message)

                is PreparationFailure.OutputNotBackedUp -> {
                    echoBackups(failure.completedBackups)
                    echoFailedBackup(failure.path.value, failure.cause.describe())
                }
            }

        is OutputPlanApplication.Interrupted -> {
            echoBackups(application.backups)
            echo(application.failure.describe(), err = true)
            echoFilesBeforeFailure("written", application.writtenFiles)
        }

        is OutputPlanApplication.RemovalsNotRecorded -> {
            echoBackups(application.changes.backups)
            echo(application.error.message, err = true)
            echoFilesBeforeFailure("written", application.changes.writtenFiles)
            echoFilesBeforeFailure("removed", application.changes.removedFiles)
            echoReleases(actions.releases, gitVisibility = emptyMap(), followUpArguments)
            application.pendingCleanup.forEach { cleanup -> echoPendingCleanup(cleanup, followUpArguments) }
        }
    }
}

private fun CliktCommand.echoFailedBackup(
    path: String,
    reason: String,
) {
    echo("Could not back up $path, so no output files were changed: $reason", err = true)
}

private fun CliktCommand.echoFilesBeforeFailure(
    change: String,
    paths: List<OutputFilePath>,
) {
    if (paths.isNotEmpty()) echo("Files already $change: ${paths.describe()}", err = true)
}

/** [followUpArguments] are the `loadout` arguments to suggest for later steps, without `--adopt` options. */
fun CliktCommand.echoCompletedActivation(
    activation: LoadoutActivation.Finished,
    composedContentLength: Int,
    followUpArguments: List<String> = SYNC_ARGUMENTS,
) {
    val changes = activation.application.changes
    val pendingCleanup = activation.application.pendingCleanup
    val actions = activation.plan.actions
    val loadoutName = activation.plan.rendered.loadoutName
    val adoptedWithoutWriting =
        actions.adoptions
            .map(RequestedOutputAction.Adopt::path)
            .minus(changes.writtenFiles.toSet())
    val nothingChanged =
        changes.writtenFiles.isEmpty() &&
            changes.removedFiles.isEmpty() &&
            adoptedWithoutWriting.isEmpty() &&
            pendingCleanup.isEmpty()

    echoUnreadableLocalStateWarning(activation.plan.localState)
    echoBackups(changes.backups)
    echoFragmentAdvice(
        backups = changes.backups,
        loadoutName = loadoutName,
        fragmentsHome = activation.context.repositorySettings.fragmentsHome,
        followUpArguments = followUpArguments,
    )
    if (changes.writtenFiles.isNotEmpty()) {
        echo("Generated files ($composedContentLength characters):")
        changes.writtenFiles.forEach { path -> echo("  • ${path.value}") }
    }
    if (changes.removedFiles.isNotEmpty()) {
        echo("Removed output files that are no longer configured:")
        changes.removedFiles.forEach { path -> echo("  • ${path.value}") }
    }
    adoptedWithoutWriting.forEach { path -> echo("Loadout now manages ${path.value}.") }
    if (nothingChanged && actions.requested.any { action -> action is RequestedOutputAction.Retain }) {
        echo("Loadout `$loadoutName` is active and up to date. Nothing to do.")
    }
    echoFilesLeftAlone(actions, followUpArguments)
    echoReleases(actions.releases, activation.gitVisibility, followUpArguments)
    pendingCleanup.forEach { cleanup -> echoPendingCleanup(cleanup, followUpArguments) }
}

private fun CliktCommand.echoFilesLeftAlone(
    actions: OutputActions,
    followUpArguments: List<String>,
) {
    val trackedFiles =
        actions.requested.mapNotNull { action ->
            when (action) {
                is RequestedOutputAction.PreserveTracked -> action.path to action.indexPath
                is RequestedOutputAction.ReleaseTracked -> action.path to action.reason.indexPath
                else -> null
            }
        }

    trackedFiles.forEach { (path, indexPath) ->
        val trackedAs = if (path.value == indexPath) "it" else "it as $indexPath"
        echo("Skipped ${path.value} because Git tracks $trackedAs.")
    }
    if (trackedFiles.size == actions.requested.size) {
        echo("No local output files were generated.")
    }
    actions.requested.filterIsInstance<RequestedOutputAction.LeaveUnmanaged>().forEach { action ->
        echo(
            "${action.path.value} already matches, but Loadout does not manage it. " +
                "To manage it, run: ${loadoutCommandLine(followUpArguments, listOf(action.path.value))}"
        )
    }
}

private fun CliktCommand.echoReleases(
    releases: List<ReleasingAction>,
    gitVisibility: Map<OutputFilePath, GitVisibility>,
    followUpArguments: List<String>,
) {
    releases.forEach { release ->
        val path = release.path.value
        val visibility =
            when (gitVisibility[release.path]) {
                GitVisibility.Visible -> " Git now shows it."
                GitVisibility.StillIgnored -> " Git still ignores it; 'git check-ignore -v $path' names the rule."
                null -> ""
            }

        echo("Kept $path, which Loadout no longer manages: ${release.reason.describe()}.$visibility", err = true)
        if (release is RequestedOutputAction.ReleaseStaleRecord) {
            echo(
                "It already matches the loadout. To manage it again, run: " +
                    loadoutCommandLine(followUpArguments, listOf(path)),
                err = true,
            )
        }
    }
}

fun CliktCommand.echoPendingCleanup(
    cleanup: PendingCleanup,
    followUpArguments: List<String> = SYNC_ARGUMENTS,
) {
    val command = loadoutCommandLine(followUpArguments)

    echo(
        "Could not remove ${cleanup.path.value}: ${cleanup.error.message}. Run '$command' to try again.",
        err = true,
    )
}

private fun CliktCommand.echoBackups(backups: List<CompletedBackup>) {
    backups.forEach { backup ->
        val line =
            when (backup) {
                is CompletedBackup.UnreadableLocalState ->
                    "Saved a copy of ${backup.originalPath} to ${backup.backupPath}. " +
                        "Files that Loadout wrote earlier may need --adopt."

                is CompletedBackup.OutputFile -> "Warning: ${backup.describe()}"
            }
        echo(line, err = true)
    }
}

/** The suggested commands reactivate the saved selection, so this activation must have saved its loadout. */
private fun CliktCommand.echoFragmentAdvice(
    backups: List<CompletedBackup>,
    loadoutName: String,
    fragmentsHome: FragmentsHomeReading,
    followUpArguments: List<String>,
) {
    val outputFileBackups = backups.filterIsInstance<CompletedBackup.OutputFile>()

    if (outputFileBackups.any { backup -> backup.reason == OutputFileBackupReason.EditedOutput }) {
        echo("Put lasting guidance in a fragment.", err = true)
    }

    val fragmentMoves =
        outputFileBackups.mapNotNull { backup ->
            (backup.reason as? OutputFileBackupReason.HandWrittenFile)?.let { reason ->
                FragmentMove(backup.originalPath, backup.backupPath, reason.suggestedFragmentPath)
            }
        }
    if (fragmentMoves.isNotEmpty()) {
        when (fragmentsHome) {
            is FragmentsHomeReading.Known ->
                echoMoveIntoFragmentsCommands(fragmentMoves, loadoutName, followUpArguments)

            FragmentsHomeReading.Unknown -> echoMoveIntoFragmentsAfterRepair(fragmentMoves)
        }
    }
}

private fun CliktCommand.echoMoveIntoFragmentsAfterRepair(fragmentMoves: List<FragmentMove>) {
    val originalPaths = fragmentMoves.map(FragmentMove::originalPath).describe()
    val (backups, pronoun) = if (fragmentMoves.size == 1) "its backup" to "it" else "their backups" to "them"

    echo(
        "To keep the guidance in $originalPaths, fix ${Constants.REPOSITORY_SETTINGS_FILE}, move $backups into your " +
            "fragments directory, and link $pronoun with 'loadout fragment link'.",
        err = true,
    )
}

private fun CompletedBackup.OutputFile.describe(): String {
    val explanation =
        when (reason) {
            is OutputFileBackupReason.HandWrittenFile -> "Loadout did not generate it"
            OutputFileBackupReason.UnrecordedOutput -> "Loadout had no record of writing it"
            OutputFileBackupReason.EditedOutput -> "it was edited after Loadout generated it"
        }

    return "Backed up ${originalPath.value} to $backupPath; $explanation."
}

private fun CliktCommand.echoMoveIntoFragmentsCommands(
    fragmentMoves: List<FragmentMove>,
    loadoutName: String,
    followUpArguments: List<String>,
) {
    val fragmentsDirectories = fragmentMoves.map { move -> move.fragmentPath.substringBeforeLast('/') }.distinct()

    if (fragmentMoves.size == 1) {
        echo("To keep its guidance, move it into a fragment and link it:", err = true)
    } else {
        echo("To keep their guidance, move them into fragments and link them:", err = true)
    }
    echo("  mkdir -p ${fragmentsDirectories.joinToString(" ")}", err = true)
    fragmentMoves.forEach { move -> echo("  mv ${move.backupPath} ${move.fragmentPath}", err = true) }
    fragmentMoves.forEach { move -> echo("  loadout fragment link ${move.fragmentPath} --to $loadoutName", err = true) }
    echo("  ${loadoutCommandLine(followUpArguments)}", err = true)
}

private fun OutputBackupFailure.describe(): String =
    when (this) {
        is OutputBackupFailure.CopyFailed -> error.message
        OutputBackupFailure.ChangedSinceInspection -> "it changed after Loadout inspected it"
    }

private fun ChangeFailure.describe(): String =
    when (this) {
        is ChangeFailure.ChangedSinceInspection ->
            "Did not write ${path.value} because it changed after Loadout inspected it"

        is ChangeFailure.WriteFailed -> "Could not write ${path.value}: ${error.message}"
        is ChangeFailure.RecordNotSaved -> "Could not record ${path.value} as managed: ${error.message}"
        is ChangeFailure.LocalStateNotSaved -> error.message
    }

fun ConflictReason.describe(): String =
    when (this) {
        ConflictReason.HandWritten -> "Loadout did not generate it"
        ConflictReason.UnrecordedOutput -> "Loadout has no record of writing it"
        ConflictReason.EditedOutput -> "it was edited after Loadout generated it"
        is ConflictReason.FragmentSource -> source.describe()
        ConflictReason.SymbolicLink -> "it is a symbolic link"
        ConflictReason.NotARegularFile -> "it is not a regular file"
        is ConflictReason.BeneathSymbolicLink -> "$linkPath is a symbolic link"
        is ConflictReason.BeneathNonDirectory -> "$parentPath is not a directory"
        is ConflictReason.BeneathNestedRepository -> "$repositoryPath is a separate Git repository"
        is ConflictReason.Uninspectable -> error.message
    }

fun ReleaseReason.describe(): String =
    when (this) {
        is ReleaseReason.TrackedByGit -> "Git tracks it"
        is ReleaseReason.FragmentSource -> source.describe()
        ReleaseReason.SymbolicLink -> "it is a symbolic link"
        is ReleaseReason.BeneathSymbolicLink -> "$linkPath is a symbolic link"
        is ReleaseReason.BeneathNestedRepository -> "$repositoryPath is a separate Git repository"
        ReleaseReason.NotARegularFile -> "it is not a regular file"
        ReleaseReason.Edited -> "it was edited"
    }

private fun LinkedFragmentSource.describe(): String = "it is a fragment of loadout '$loadoutName'"

fun List<OutputFilePath>.describe(): String = joinToString(transform = OutputFilePath::value)
