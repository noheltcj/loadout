package cli

import cli.commands.ConfigCommand
import cli.commands.SkipsPostCommandSyncCheck
import cli.commands.extension.SettingsWarningGroup
import cli.commands.extension.describe
import cli.commands.extension.echoNextSyncWarnings
import cli.commands.extension.echoSettingsWarnings
import cli.commands.extension.hasSettingsWarnings
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import domain.entity.error.LoadoutError
import domain.settings.ResolveEffectiveSettingsUseCase
import domain.usecase.CheckLoadoutSyncUseCase
import domain.usecase.CurrentLoadoutStatus
import domain.usecase.LoadoutSyncState
import domain.usecase.ReadCurrentLoadoutStatusUseCase
import domain.usecase.unreadableSettingsLayers

class LoadoutCli(
    private val resolveEffectiveSettings: ResolveEffectiveSettingsUseCase,
    private val readCurrentLoadoutStatus: ReadCurrentLoadoutStatusUseCase,
    private val checkLoadoutSync: CheckLoadoutSyncUseCase,
) : CliktCommand(name = "loadout") {
    override val invokeWithoutSubcommand: Boolean = true

    override fun help(context: Context): String =
        "Composable, shareable .md system prompts for agentic AI coding systems"

    override fun helpEpilog(context: Context): String =
        """
        Common tasks:

          Add a fragment to a loadout, then update the generated files:
            loadout fragment link fragments/testing.md --to default
            loadout sync

          Remove a fragment from a loadout:
            loadout fragment unlink fragments/testing.md --from default

          Create another loadout and switch to it:
            loadout create review --desc "Code review"
            loadout use review

          Preview the generated file without writing it:
            loadout sync --std-out
        """.trimIndent()

    init {
        configureContext {
            val suggestFromAllNames = suggestTypoCorrection

            helpFormatter = ::PreformattedEpilogHelpFormatter
            // Expanding '@fragments/testing.md' would let an error print any file. Subcommands inherit this.
            readArgumentFile = null
            // Clikt also suggests hidden commands.
            suggestTypoCorrection = { typedName, commandNames ->
                suggestFromAllNames(typedName, commandNames - hiddenCommandNames)
            }
        }
    }

    private val verbose by option("--verbose", "-v")
        .flag(default = false)
        .help("Enable verbose output")

    private val hiddenCommandNames: List<String>
        get() = registeredSubcommands().filter { it.hiddenFromHelp }.map { it.commandName }

    /** A subcommand can change the settings, so its sync check must not resolve them until it finishes. */
    private val effectiveSettings by lazy { resolveEffectiveSettings() }

    override fun run() {
        val subcommand = currentContext.invokedSubcommand
        if (subcommand !is SkipsPostCommandSyncCheck) {
            currentContext.callOnClose {
                val reportedWarnings = (subcommand as? ConfigCommand)?.reportedSettingsWarnings.orEmpty()
                warnIfNotSynchronized(SettingsWarningGroup.entries - reportedWarnings)
            }
        }

        if (subcommand == null) {
            readCurrentLoadoutStatus(effectiveSettings).fold(
                onSuccess = { status ->
                    when (status) {
                        is CurrentLoadoutStatus.NoCurrentLoadout -> {
                            echo("No current loadout set. Use 'loadout list' to see available loadouts.")
                            if (status.managedPaths.isNotEmpty()) {
                                echo("Loadout still manages: ${status.managedPaths.toList().describe()}")
                            }
                            return
                        }

                        is CurrentLoadoutStatus.Active -> {
                            val currentLoadout = status.loadout
                            echo("Current loadout: ${currentLoadout.name}")
                            if (currentLoadout.description.isNotBlank()) {
                                echo("Description: ${currentLoadout.description}")
                            }
                            echo("Fragments: ${currentLoadout.fragments.size}")

                            if (verbose) {
                                currentLoadout.fragments.forEachIndexed { index, fragment ->
                                    echo("  ${index + 1}. $fragment")
                                }
                            }

                            echo("\nGenerated files: ${status.rendered.content.length} characters per file")
                        }
                    }
                },
                onError = { error ->
                    echoError(error, verbose)
                    throw ProgramResult(1)
                },
            )
        }
    }

    private fun warnIfNotSynchronized(unreportedSettingsWarnings: List<SettingsWarningGroup>) {
        checkLoadoutSync(effectiveSettings).fold(
            onSuccess = { syncState ->
                when (syncState) {
                    LoadoutSyncState.NoCurrentLoadout -> Unit
                    is LoadoutSyncState.UnreadableLocalState -> echoUnreadableLocalStateWarning(syncState)
                    is LoadoutSyncState.Active -> {
                        val (context, plan) = syncState.nextActivation
                        if (unreportedSettingsWarnings.any(context::hasSettingsWarnings)) {
                            echo("", err = true)
                            echoSettingsWarnings(context, plan.rendered.guidanceInjection, unreportedSettingsWarnings)
                        }
                        echoNextSyncWarnings(plan, context.unreadableSettingsLayers)
                    }
                }
            },
            onError = { error ->
                if (error !is LoadoutError.LoadoutNotFound) {
                    echo("", err = true)
                    echo("Warning: Could not check whether the output files are up to date.", err = true)
                    echoError(error, verbose)
                }
            },
        )
    }

    private fun echoUnreadableLocalStateWarning(syncState: LoadoutSyncState.UnreadableLocalState) {
        echo("", err = true)
        echo("Warning: ${syncState.error.message}, so this worktree has no current loadout.", err = true)
        echo("Run 'loadout use <name>' to choose one.", err = true)
        syncState.error.cause
            ?.takeIf { verbose }
            ?.let { cause -> echo("Cause: ${cause.message}", err = true) }
    }
}
