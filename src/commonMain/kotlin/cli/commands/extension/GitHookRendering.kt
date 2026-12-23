package cli.commands.extension

import com.github.ajalt.clikt.core.CliktCommand
import domain.entity.GitConfigScope
import domain.entity.GitHookEvent
import domain.usecase.GitHookRegistration
import domain.usecase.GitHookSetup

private const val INIT_COMMAND = "loadout init"

val GitHookSetup.isComplete: Boolean
    get() =
        when (this) {
            is GitHookSetup.Failed -> false
            is GitHookSetup.Evaluated ->
                postCheckout !is GitHookRegistration.Failed && postMerge !is GitHookRegistration.Failed

            GitHookSetup.NotRequested,
            GitHookSetup.NotAGitRepository,
            is GitHookSetup.NestedWorkspace,
            is GitHookSetup.ManualIntegrationRequired,
            -> true
        }

fun CliktCommand.echoGitHookSetup(setup: GitHookSetup) {
    when (setup) {
        GitHookSetup.NotRequested -> Unit
        GitHookSetup.NotAGitRepository -> echo("  Skipped Git hooks: not a Git repository")
        is GitHookSetup.NestedWorkspace ->
            echo("  Skipped Git hooks: ${setup.prefix} is not the root of its Git repository")

        is GitHookSetup.ManualIntegrationRequired -> echoManualIntegration(setup)
        is GitHookSetup.Evaluated -> echoRegistrations(setup)
        is GitHookSetup.Failed -> {
            echo("Could not set up the Git hooks: ${setup.error.message}", err = true)
        }
    }
    if (!setup.isComplete) echo("Once that is fixed, run '$INIT_COMMAND' again.", err = true)
}

private fun CliktCommand.echoManualIntegration(setup: GitHookSetup.ManualIntegrationRequired) {
    echo("Did not register the Loadout hooks, because this requires Git 2.54 or later.", err = true)
    echo("Loadout did not change any existing hook script. To sync after each checkout and merge,", err = true)
    echo("add each line to the executable shell script of that name in your hooks directory,", err = true)
    echo("which 'git rev-parse --git-path hooks' prints:", err = true)
    echo("  ${GitHookEvent.PostCheckout.eventName}:", err = true)
    echo("    ${setup.postCheckoutCall}", err = true)
    echo("  ${GitHookEvent.PostMerge.eventName}:", err = true)
    echo("    ${setup.postMergeCall}", err = true)
    echo("Git does not copy hooks to other clones, so repeat this in each of them.", err = true)
}

private fun CliktCommand.echoRegistrations(setup: GitHookSetup.Evaluated) {
    val registrations = listOf(setup.postCheckout, setup.postMerge)

    echoRegistration(GitHookEvent.PostCheckout, setup.postCheckout)
    echoRegistration(GitHookEvent.PostMerge, setup.postMerge)
    if (registrations.any { it is GitHookRegistration.Registered || it is GitHookRegistration.AlreadyRegistered }) {
        echo("  Git keeps these hooks in this clone only. Run '$INIT_COMMAND' in every other clone.")
    }
}

private fun CliktCommand.echoRegistration(
    event: GitHookEvent,
    registration: GitHookRegistration,
) {
    when (registration) {
        GitHookRegistration.Registered -> echo("  Registered the ${event.eventName} hook")
        GitHookRegistration.AlreadyRegistered -> echo("  The ${event.eventName} hook is already registered")
        is GitHookRegistration.NameTaken -> echoNameTaken(event, registration.scope)
        is GitHookRegistration.Disabled -> echoDisabled(event, registration.scope)
        is GitHookRegistration.Failed ->
            echo("Could not register the ${event.eventName} hook: ${registration.error.message}", err = true)
    }
}

private fun CliktCommand.echoNameTaken(
    event: GitHookEvent,
    scope: GitConfigScope,
) {
    val problem =
        "Did not register the ${event.eventName} hook, because ${scope.describe()} " +
            "already defines a hook named '${event.registrationName}'."

    when (scope) {
        GitConfigScope.Local,
        GitConfigScope.Worktree,
        -> {
            echo("$problem To replace it, run:", err = true)
            echo("  git config --${scope.scopeName} --remove-section hook.${event.registrationName}", err = true)
            echo("  $INIT_COMMAND", err = true)
        }

        GitConfigScope.System,
        GitConfigScope.Global,
        GitConfigScope.Command,
        -> echo("$problem Rename or remove that hook, and then run '$INIT_COMMAND'.", err = true)
    }
}

private fun CliktCommand.echoDisabled(
    event: GitHookEvent,
    scope: GitConfigScope,
) {
    val setting = "hook.${event.registrationName}.enabled"
    val problem =
        "The ${event.eventName} hook is off, because ${scope.describe()} sets $setting to false."

    val overridingScope =
        when (scope) {
            GitConfigScope.System,
            GitConfigScope.Global,
            GitConfigScope.Local,
            -> GitConfigScope.Local

            GitConfigScope.Worktree -> GitConfigScope.Worktree

            // A setting on the command line or in the environment overrides every file.
            GitConfigScope.Command -> null
        }

    if (overridingScope == null) {
        echo("$problem Remove that setting, and then run '$INIT_COMMAND'.", err = true)
    } else {
        echo("$problem To turn it on, run:", err = true)
        echo("  git config --${overridingScope.scopeName} --replace-all $setting true", err = true)
        echo("  $INIT_COMMAND", err = true)
    }
}

private fun GitConfigScope.describe(): String =
    when (this) {
        GitConfigScope.System,
        GitConfigScope.Global,
        GitConfigScope.Local,
        GitConfigScope.Worktree,
        -> "the $scopeName Git config"

        GitConfigScope.Command -> "a Git setting on the command line or in the environment"
    }
