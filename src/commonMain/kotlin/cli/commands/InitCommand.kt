package cli.commands

import cli.Constants
import cli.commands.extension.SuggestedArgument
import cli.commands.extension.SuggestedCommand
import cli.commands.extension.SuggestedValue
import cli.commands.extension.adoptOption
import cli.commands.extension.adopting
import cli.commands.extension.echoBlockedActivation
import cli.commands.extension.echoCompletedActivation
import cli.commands.extension.echoGitHookSetup
import cli.commands.extension.echoGitIgnoreRulesWarning
import cli.commands.extension.echoRetryCommand
import cli.commands.extension.echoSettingsWarnings
import cli.commands.extension.echoStoppedActivation
import cli.commands.extension.echoUnreadableLocalStateWarning
import cli.commands.extension.followUpCommand
import cli.commands.extension.isComplete
import cli.commands.extension.linkFragmentCommand
import cli.echoError
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.enum
import domain.entity.RepositoryMode
import domain.entity.error.AdoptionRejection
import domain.entity.error.LoadoutError
import domain.policy.FragmentsHomeReading
import domain.usecase.ActivationContext
import domain.usecase.ConfigureGitIgnoreRulesResult
import domain.usecase.InitialSelection
import domain.usecase.InitializeLoadoutProjectInput
import domain.usecase.InitializeLoadoutProjectResult
import domain.usecase.InitializeLoadoutProjectUseCase
import domain.usecase.OutputFilesSource
import domain.usecase.RepositoryDefaultLoadoutOutcome
import domain.usecase.RepositoryModeSelection

class InitCommand(
    private val initializeLoadoutProject: InitializeLoadoutProjectUseCase,
) : CliktCommand(
    name = COMMAND_NAME,
),
    SkipsPostCommandSyncCheck {
    override fun help(context: Context): String =
        "Generate agent files and set up Git ignore rules and hooks for this workspace"

    private val mode by option(MODE_OPTION, "-m")
        .enum<InitMode>(ignoreCase = true)
        .default(InitMode.SHARED)
        .help("Mode: 'shared' (recommended) for team collaboration, 'local' for local-only configuration")

    private val adoptedPaths by adoptOption()

    override fun run() {
        val input =
            InitializeLoadoutProjectInput(
                mode = mode.repositoryMode,
                defaultLoadoutName = DEFAULT_LOADOUT_NAME,
                defaultLoadoutDescription = DEFAULT_LOADOUT_DESCRIPTION,
                adoptedPaths = adoptedPaths,
            )

        initializeLoadoutProject(input).fold(
            onSuccess = { result ->
                when (result) {
                    is InitializeLoadoutProjectResult.Blocked -> {
                        echoBlockedActivation(result.activation, retryCommand)
                        throw ProgramResult(1)
                    }

                    is InitializeLoadoutProjectResult.RepositoryDefaultNotSaved -> {
                        echoLoadoutCreated(result.createdLoadoutName)
                        echo(
                            "Could not set the repository default loadout, so no output files were generated: " +
                                result.error.message,
                            err = true,
                        )
                        echoRetryCommand(retryCommand.adopting(adoptedPaths).commandLine)
                        throw ProgramResult(1)
                    }

                    is InitializeLoadoutProjectResult.Stopped -> {
                        echoSelection(result.selection, result.activation.context)
                        echoStoppedActivation(result.activation, retryCommand, modeSelection)
                        throw ProgramResult(1)
                    }

                    is InitializeLoadoutProjectResult.Initialized -> echoInitialized(result)
                    is InitializeLoadoutProjectResult.NoSelection -> echoInitializedWithoutSelection(result)
                }
            },
            onError = { error ->
                echoError(error)
                if (error.rejectsAdoptionsWithoutLoadout) echoAdoptionAfterSelection()
                throw ProgramResult(1)
            },
        )
    }

    private val retryCommand: SuggestedCommand
        get() =
            when (mode) {
                InitMode.SHARED -> SuggestedCommand(COMMAND_NAME)
                InitMode.LOCAL -> SuggestedCommand(COMMAND_NAME, SuggestedArgument.Option(MODE_OPTION, "local"))
            }

    private val modeSelection: RepositoryModeSelection
        get() = RepositoryModeSelection.Requested(mode.repositoryMode)

    private fun echoInitialized(result: InitializeLoadoutProjectResult.Initialized) {
        val activation = result.activation

        echoSettingsWarnings(activation)
        echoSelection(result.selection, activation.context)
        echoCompletedActivation(
            activation = activation,
            followUpCommand = followUpCommand(activation.ignoreRules, retryCommand, modeSelection),
        )
        echoIgnoreRulesConfiguration(activation.ignoreRules)
        echoGitHookSetup(result.hooks)
        if (!activation.isComplete || !result.hooks.isComplete) throw ProgramResult(1)

        val mustRunAgain =
            activation.ignoreRules is ConfigureGitIgnoreRulesResult.Failed ||
                result.selection.repositoryDefault == RepositoryDefaultLoadoutOutcome.SettingsLeftUnchanged ||
                activation.context.mayLeaveFragmentsVisible
        if (mustRunAgain) return

        val gitShowsLocalFiles =
            mode == InitMode.LOCAL && activation.ignoreRules is ConfigureGitIgnoreRulesResult.NestedWorkspace

        echo("")
        echo("Loadout initialized successfully!")
        if (!gitShowsLocalFiles) echo("Note: ${mode.completionNote}")
        if (activation.context.outputFiles.source == OutputFilesSource.BuiltInDefault) {
            echo("To generate only CLAUDE.md, run loadout config --user --output-files CLAUDE.md")
        }
        if (activation.plan.rendered.fragmentCount == 0) {
            echoFirstFragmentSteps(
                loadoutName = activation.plan.rendered.loadoutName,
                fragmentsHome = activation.context.repositorySettings.fragmentsHome,
            )
        }
    }

    private fun echoFirstFragmentSteps(
        loadoutName: String,
        fragmentsHome: FragmentsHomeReading,
    ) {
        val examplePath =
            (fragmentsHome as? FragmentsHomeReading.Known)?.let { home -> "${home.path}/$EXAMPLE_FRAGMENT_NAME" }
        val example = examplePath?.let { path -> ", such as $path" }.orEmpty()
        val pathArgument =
            examplePath?.let(SuggestedValue::Literal) ?: SuggestedValue.Placeholder("path")

        echo("")
        echo("To add your first fragment, write a Markdown file$example. Then run:")
        echo("  ${linkFragmentCommand(pathArgument, loadoutName).commandLine}")
        echo("  loadout sync")
    }

    private fun echoInitializedWithoutSelection(result: InitializeLoadoutProjectResult.NoSelection) {
        echoSettingsWarnings(result.context, result.guidanceInjection)
        echoUnreadableLocalStateWarning(result.localState)
        echoRepositoryDefaultOutcome(result.repositoryDefault)
        echoVisibleFragmentsWarning(result.context)
        echoIgnoreRulesConfiguration(result.ignoreRules)
        echoGitHookSetup(result.hooks)
        if (result.ignoreRules is ConfigureGitIgnoreRulesResult.Failed) {
            echo(
                "No loadout is active, so no output files were generated. Once the Git ignore rules can be updated, run:"
            )
            echo("  ${retryCommand.commandLine}")
        } else {
            echo("No loadout is active, so no output files were generated. To choose a loadout, run:")
        }
        echo("  loadout list")
        echo("  loadout use <name>")
        if (!result.hooks.isComplete) throw ProgramResult(1)
    }

    /** `init` comes first because it records the mode and sets up the hooks. */
    private fun echoAdoptionAfterSelection() {
        val useCommand = SuggestedCommand("use", SuggestedArgument.Operand(SuggestedValue.Placeholder("name")))

        echo("To choose a loadout first, run:", err = true)
        echo("  ${retryCommand.commandLine}", err = true)
        echo("  ${useCommand.adopting(adoptedPaths).commandLine}", err = true)
    }

    private fun echoIgnoreRulesConfiguration(ignoreRules: ConfigureGitIgnoreRulesResult) {
        when (ignoreRules) {
            is ConfigureGitIgnoreRulesResult.Configured ->
                echo(
                    "  Configured Git to ignore Loadout files in ${ignoreRules.excludeFilePath} " +
                        "(${mode.displayName} mode)"
                )

            is ConfigureGitIgnoreRulesResult.AlreadyConfigured ->
                echo(
                    "  Git already ignores Loadout files in ${ignoreRules.excludeFilePath} " +
                        "(${mode.displayName} mode)"
                )

            ConfigureGitIgnoreRulesResult.NotAGitRepository -> {
                echo("  Skipped Git ignore rules: not a Git repository")
                if (mode == InitMode.LOCAL) {
                    echo(
                        "  If you run 'git init' here, run 'loadout init --mode local' again to hide the Loadout files."
                    )
                }
            }

            is ConfigureGitIgnoreRulesResult.NestedWorkspace -> {
                echo("  Skipped Git ignore rules: ${ignoreRules.prefix} is not the root of its Git repository")
                if (mode == InitMode.LOCAL) {
                    echo("  Git shows the Loadout files in this directory unless you add your own ignore rules.")
                }
            }

            is ConfigureGitIgnoreRulesResult.Failed ->
                echoGitIgnoreRulesWarning(
                    result = ignoreRules,
                    retryCommand = retryCommand.commandLine,
                    modeSelection = modeSelection,
                )
        }
    }

    private fun echoSelection(
        selection: InitialSelection,
        context: ActivationContext,
    ) {
        when (selection) {
            is InitialSelection.Created -> echoLoadoutCreated(selection.loadoutName)
            is InitialSelection.Existing -> echo("  Using loadout '${selection.loadoutName}'")
        }
        echoRepositoryDefaultOutcome(selection.repositoryDefault)
        echoVisibleFragmentsWarning(context)
    }

    /** Only local mode needs the fragments directory for Git's ignore rules. */
    private val ActivationContext.mayLeaveFragmentsVisible: Boolean
        get() = mode == InitMode.LOCAL && repositorySettings.fragmentsHome == FragmentsHomeReading.Unknown

    private fun echoVisibleFragmentsWarning(context: ActivationContext) {
        if (context.mayLeaveFragmentsVisible) {
            echo(
                "Fix ${Constants.REPOSITORY_SETTINGS_FILE} and run 'loadout init --mode local' again. " +
                    "Until then, Git may list your fragments as untracked files.",
                err = true,
            )
        }
    }

    private fun echoLoadoutCreated(loadoutName: String) {
        echo("  Created empty '$loadoutName' loadout")
    }

    private fun echoRepositoryDefaultOutcome(outcome: RepositoryDefaultLoadoutOutcome) {
        if (mode != InitMode.SHARED) {
            return
        }

        when (outcome) {
            is RepositoryDefaultLoadoutOutcome.Preserved ->
                echo("  Kept the repository default loadout '${outcome.loadoutName}'")

            is RepositoryDefaultLoadoutOutcome.Selected ->
                echo("  Set the repository default loadout to '${outcome.loadoutName}'")

            RepositoryDefaultLoadoutOutcome.ClearedStaleSelection -> {
                echo("  Cleared the repository default loadout because it no longer exists")
                echoRepositoryDefaultGuidance()
            }

            RepositoryDefaultLoadoutOutcome.Unset -> echoRepositoryDefaultGuidance()

            RepositoryDefaultLoadoutOutcome.SettingsLeftUnchanged ->
                echo(
                    "Left ${Constants.REPOSITORY_SETTINGS_FILE} unchanged and set no repository default loadout. " +
                        "Fix the file and run 'loadout init' again.",
                    err = true,
                )
        }
    }

    private fun echoRepositoryDefaultGuidance() {
        echo("Set the repository default loadout with:")
        echo("  loadout config --default-loadout <name>")
    }

    companion object {
        private const val COMMAND_NAME = "init"
        private const val MODE_OPTION = "--mode"
        private const val DEFAULT_LOADOUT_NAME = "default"
        private const val EXAMPLE_FRAGMENT_NAME = "conventions.md"
        private const val DEFAULT_LOADOUT_DESCRIPTION = "Default loadout"
    }
}

private val LoadoutError.rejectsAdoptionsWithoutLoadout: Boolean
    get() =
        this is LoadoutError.AdoptionsRejected &&
            rejections.toList().any { rejection -> rejection is AdoptionRejection.NoLoadoutToActivate }

enum class InitMode(
    val repositoryMode: RepositoryMode,
    val displayName: String,
    val completionNote: String,
) {
    SHARED(
        repositoryMode = RepositoryMode.Shared,
        displayName = "Shared",
        completionNote = "In shared mode, commit your loadout definitions to share them with your team.",
    ),
    LOCAL(
        repositoryMode = RepositoryMode.Local,
        displayName = "Local",
        completionNote = "In local mode, keep your loadout definitions out of version control.",
    ),
}
