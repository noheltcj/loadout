package cli.commands.extension

import com.github.ajalt.clikt.core.CliktCommand
import domain.entity.error.LoadoutError
import domain.usecase.ConfigureGitIgnoreRulesResult
import domain.usecase.RepositoryModeSelection

private const val RECORD_LOCAL_MODE = "run 'loadout init --mode local' if this repository uses local mode"

/** Pass the [modeSelection] from the failed update. */
fun CliktCommand.echoGitIgnoreRulesWarning(
    result: ConfigureGitIgnoreRulesResult,
    retryCommand: String,
    modeSelection: RepositoryModeSelection,
) {
    when (result) {
        is ConfigureGitIgnoreRulesResult.Failed ->
            echoGitIgnoreRulesWarning(result.error, retryCommand, modeSelection)

        ConfigureGitIgnoreRulesResult.NotAGitRepository,
        is ConfigureGitIgnoreRulesResult.NestedWorkspace,
        is ConfigureGitIgnoreRulesResult.Configured,
        is ConfigureGitIgnoreRulesResult.AlreadyConfigured,
        -> Unit
    }
}

/** Pass the [modeSelection] from the failed update. */
fun CliktCommand.echoGitIgnoreRulesWarning(
    error: LoadoutError,
    retryCommand: String,
    modeSelection: RepositoryModeSelection,
) {
    echo(
        "Warning: Could not update Git ignore rules: ${error.message.removeSuffix(".")}. " +
            error.describeRepair(retryCommand, modeSelection),
        err = true,
    )
}

private fun LoadoutError.describeRepair(
    retryCommand: String,
    modeSelection: RepositoryModeSelection,
): String =
    when (this) {
        is LoadoutError.InvalidUtf8 -> describeRepair("Convert it to UTF-8", retryCommand, modeSelection)
        is LoadoutError.FileInUse -> describeRepair("Wait for it to finish", retryCommand, modeSelection)
        is LoadoutError.UnresolvableSymbolicLink ->
            describeRepair("Repair or remove the link", retryCommand, modeSelection)

        is LoadoutError.UntrustedRepositoryRoot ->
            describeRepair(UNTRUSTED_REPOSITORY_ROOT_REPAIR, retryCommand, modeSelection)

        is LoadoutError.MalformedGitExcludeSections -> {
            val restoreMode =
                when (modeSelection) {
                    is RepositoryModeSelection.Requested -> "run '$retryCommand'"
                    RepositoryModeSelection.Recorded -> RECORD_LOCAL_MODE
                }
            "Remove them, $restoreMode, and then run 'loadout sync' in each worktree."
        }

        else ->
            when (modeSelection) {
                is RepositoryModeSelection.Requested -> "Run '$retryCommand' to try again."
                RepositoryModeSelection.Recorded ->
                    "To try again, $RECORD_LOCAL_MODE, and then run '$retryCommand'."
            }
    }

private fun describeRepair(
    firstStep: String,
    retryCommand: String,
    modeSelection: RepositoryModeSelection,
): String =
    when (modeSelection) {
        is RepositoryModeSelection.Requested -> "$firstStep and run '$retryCommand'."
        RepositoryModeSelection.Recorded -> "$firstStep, $RECORD_LOCAL_MODE, and then run '$retryCommand'."
    }
