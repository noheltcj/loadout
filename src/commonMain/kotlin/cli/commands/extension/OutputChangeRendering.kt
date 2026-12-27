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
import domain.entity.RenderedOutput
import domain.entity.RequestedOutputAction
import domain.guidance.GuidanceInjection
import domain.policy.FragmentsHomeReading
import domain.policy.OutputFilePath
import domain.policy.SettingsLayer
import domain.settings.RepositorySettingsReading
import domain.usecase.ActivationContext
import domain.usecase.ConfigureGitIgnoreRulesResult
import domain.usecase.GitVisibility
import domain.usecase.LoadoutActivation
import domain.usecase.OutputFilesSource
import domain.usecase.OutputFilesSubstitute
import domain.usecase.RepositoryModeSelection
import domain.usecase.layerToRepairBeforeRetry
import domain.usecase.pathsToAdoptOnRetry

private val SYNC_COMMAND = SuggestedCommand("sync")

private data class FragmentMove(
    val originalPath: OutputFilePath,
    val backupPath: String,
    val fragmentPath: String,
)

val LoadoutActivation.isComplete: Boolean
    get() = this is LoadoutActivation.Finished && application.pendingCleanup.isEmpty()

/** Omit `--adopt` from [retryCommand]. The files that still need it depend on where the command failed. */
fun CliktCommand.echoLoadoutActivation(
    activation: LoadoutActivation,
    retryCommand: SuggestedCommand,
) {
    when (activation) {
        is LoadoutActivation.Blocked -> echoBlockedActivation(activation, retryCommand)
        is LoadoutActivation.Stopped ->
            echoStoppedActivation(activation, retryCommand, RepositoryModeSelection.Recorded)

        is LoadoutActivation.Finished -> {
            echoSettingsWarnings(activation)
            echoGitIgnoreRulesWarning(activation.ignoreRules, "loadout sync", RepositoryModeSelection.Recorded)
            echoCompletedActivation(activation)
        }
    }
}

fun CliktCommand.echoBlockedActivation(
    activation: LoadoutActivation.Blocked,
    retryCommand: SuggestedCommand,
) {
    echoSettingsWarnings(activation)
    echoUnreadableLocalStateWarning(activation.plan.localState)
    val outputFilesSource = activation.context.outputFiles.source
    val settingsAreReadable = activation.context.repositorySettings is RepositorySettingsReading.Readable

    if (!settingsAreReadable) echoRepositorySettingsRepair(outputFilesSource, retryCommand)
    echoConflicts(
        plan = activation.plan,
        retryCommand = retryCommand,
        suggestsChangingOutputFiles = settingsAreReadable && outputFilesSource !is OutputFilesSource.Fallback,
    )
}

private fun CliktCommand.echoRepositorySettingsRepair(
    outputFilesSource: OutputFilesSource,
    retryCommand: SuggestedCommand,
) {
    val repair = "Fix ${Constants.REPOSITORY_SETTINGS_FILE} and run '${retryCommand.commandLine}'."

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
    retryCommand: SuggestedCommand,
    modeSelection: RepositoryModeSelection,
) {
    val adoptingCommand =
        retryCommand.adopting(activation.pathsToAdoptOnRetry.map(OutputFilePath::value)).commandLine

    echoSettingsWarnings(activation)
    echoUnreadableLocalStateWarning(activation.plan.localState)
    echoIncompleteApplication(
        application = activation.application,
        actions = activation.plan.actions,
        followUpCommand = followUpCommand(activation.ignoreRules, retryCommand, modeSelection),
    )
    echoGitIgnoreRulesWarning(activation.ignoreRules, adoptingCommand, modeSelection)
    when (activation.layerToRepairBeforeRetry) {
        SettingsLayer.Repository -> echoRetryCommandAfterRepair(Constants.REPOSITORY_SETTINGS_FILE, adoptingCommand)
        SettingsLayer.User -> echoRetryCommandAfterRepair("your user settings", adoptingCommand)
        null -> echoRetryCommand(adoptingCommand)
    }
}

private fun CliktCommand.echoRetryCommandAfterRepair(
    settingsToFix: String,
    retryCommand: String,
) {
    echo(
        "Fix $settingsToFix first. Otherwise, the retry will only update files Loadout already manages. Then run:",
        err = true,
    )
    echo("  $retryCommand", err = true)
}

/** If `init` couldn't save the mode in the exclude file, `sync` won't know which mode to use. Retry `init`. */
fun followUpCommand(
    ignoreRules: ConfigureGitIgnoreRulesResult,
    retryCommand: SuggestedCommand,
    modeSelection: RepositoryModeSelection,
): SuggestedCommand =
    when (modeSelection) {
        is RepositoryModeSelection.Requested ->
            if (ignoreRules is ConfigureGitIgnoreRulesResult.Failed) retryCommand else SYNC_COMMAND

        RepositoryModeSelection.Recorded -> SYNC_COMMAND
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

fun CliktCommand.echoSettingsWarnings(activation: LoadoutActivation) {
    echoSettingsWarnings(activation.context, activation.plan.rendered.guidanceInjection)
}

fun CliktCommand.echoSettingsWarnings(
    context: ActivationContext,
    guidanceInjection: GuidanceInjection,
    groups: List<SettingsWarningGroup> = SettingsWarningGroup.entries,
) {
    if (SettingsWarningGroup.RepositorySettings in groups) {
        echoRepositorySettingsWarnings(context.repositorySettings.warnings)
    }
    echoUserSettingsWarnings(context.outputFiles, groups)
    echoSettingsFallbacks(context.outputFiles.source, guidanceInjection, groups)
}

// Auto-sync hooks discard stdout, so warnings need to go to stderr.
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
    retryCommand: SuggestedCommand,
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
        echo("  ${retryCommand.adopting(pathsToAdopt).commandLine}", err = true)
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
 * Linking a whole generated file would duplicate the original fragments.
 * Only suggest changing the output files when the settings are clear. Saving with `loadout config`
 * can discard settings that Loadout couldn't read or validate.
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
    followUpCommand: SuggestedCommand,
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
            echoReleases(actions.releases, gitVisibility = emptyMap(), followUpCommand)
            application.pendingCleanup.forEach { cleanup -> echoPendingCleanup(cleanup, followUpCommand) }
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

/** Pass [followUpCommand] without any `--adopt` options. */
fun CliktCommand.echoCompletedActivation(
    activation: LoadoutActivation.Finished,
    followUpCommand: SuggestedCommand = SYNC_COMMAND,
) {
    val changes = activation.application.changes
    val pendingCleanup = activation.application.pendingCleanup
    val actions = activation.plan.actions
    val rendered = activation.plan.rendered
    val loadoutName = rendered.loadoutName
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
        followUpCommand = followUpCommand,
    )
    if (changes.writtenFiles.isNotEmpty()) {
        echo("Generated files (${rendered.describeSize()}):")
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
    echoFilesLeftAlone(actions, followUpCommand)
    echoReleases(actions.releases, activation.gitVisibility, followUpCommand)
    pendingCleanup.forEach { cleanup -> echoPendingCleanup(cleanup, followUpCommand) }
}

private fun RenderedOutput.describeSize(): String {
    val fragments = if (fragmentCount == 1) "1 fragment" else "$fragmentCount fragments"

    return "$fragments, ${content.length} characters per file"
}

private fun CliktCommand.echoFilesLeftAlone(
    actions: OutputActions,
    followUpCommand: SuggestedCommand,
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
        val path = action.path.value
        val command = followUpCommand.adopting(listOf(path)).commandLine

        echo("$path already matches, but Loadout does not manage it. To manage it, run: $command")
    }
}

private fun CliktCommand.echoReleases(
    releases: List<ReleasingAction>,
    gitVisibility: Map<OutputFilePath, GitVisibility>,
    followUpCommand: SuggestedCommand,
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
                    followUpCommand.adopting(listOf(path)).commandLine,
                err = true,
            )
        }
    }
}

fun CliktCommand.echoPendingCleanup(
    cleanup: PendingCleanup,
    followUpCommand: SuggestedCommand = SYNC_COMMAND,
) {
    echo(
        "Could not remove ${cleanup.path.value}: ${cleanup.error.message}. " +
            "Run '${followUpCommand.commandLine}' to try again.",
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

/** Suggest these commands only after saving the active loadout. They rely on that selection. */
private fun CliktCommand.echoFragmentAdvice(
    backups: List<CompletedBackup>,
    loadoutName: String,
    fragmentsHome: FragmentsHomeReading,
    followUpCommand: SuggestedCommand,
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
                echoMoveIntoFragmentsCommands(fragmentMoves, loadoutName, followUpCommand)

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
    followUpCommand: SuggestedCommand,
) {
    val fragmentsDirectories = fragmentMoves.map { move -> move.fragmentPath.substringBeforeLast('/') }.distinct()

    if (fragmentMoves.size == 1) {
        echo("To keep its guidance, move it into a fragment and link it:", err = true)
    } else {
        echo("To keep their guidance, move them into fragments and link them:", err = true)
    }
    echo("  mkdir -p ${fragmentsDirectories.describeOperands()}", err = true)
    fragmentMoves.forEach { move ->
        echo("  mv ${listOf(move.backupPath, move.fragmentPath).describeOperands()}", err = true)
    }
    fragmentMoves.forEach { move ->
        echo("  ${linkFragmentCommand(SuggestedValue.Literal(move.fragmentPath), loadoutName).commandLine}", err = true)
    }
    echo("  ${followUpCommand.commandLine}", err = true)
}

private fun List<String>.describeOperands(): String =
    (if (any { path -> path.startsWith('-') }) listOf("--") + this else this).joinToString(" ")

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
