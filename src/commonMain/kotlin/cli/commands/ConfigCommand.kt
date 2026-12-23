package cli.commands

import cli.commands.extension.SettingsWarningGroup
import cli.commands.extension.describe
import cli.commands.extension.displayPath
import cli.commands.extension.echoGitIgnoreRulesWarning
import cli.commands.extension.echoOutputFilesWarnings
import cli.commands.extension.echoRepositorySettingsWarnings
import cli.commands.extension.echoUserSettingsWarnings
import cli.commands.extension.loadoutCommandLine
import cli.echoError
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.options.convert
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.int
import domain.entity.RepositorySettings
import domain.entity.UserSettingsFile
import domain.entity.error.LoadoutError
import domain.policy.FragmentsHomeReading
import domain.policy.OutputFilesReading
import domain.policy.RepositorySettingsRepair
import domain.policy.RepositorySettingsRepairWarning
import domain.policy.SettingsLayer
import domain.policy.reportUnreadableSettings
import domain.usecase.GetRepairableRepositorySettingsUseCase
import domain.usecase.GetUserSettingsUseCase
import domain.usecase.IgnoreFragmentsHomesUseCase
import domain.usecase.LocatedUserSettings
import domain.usecase.OutputFilesResolution
import domain.usecase.OutputFilesSource
import domain.usecase.OutputFilesSubstitute
import domain.usecase.RepositoryModeSelection
import domain.usecase.RepositorySettingsUpdateInput
import domain.usecase.ResolveOutputFilesUseCase
import domain.usecase.UpdateRepositorySettingsUseCase
import domain.usecase.UpdateUserSettingsUseCase
import domain.usecase.UserSettingsUpdateInput

private const val DEFAULT_LOADOUT_OPTION = "--default-loadout"
private const val UNSET_DEFAULT_LOADOUT_OPTION = "--unset-default-loadout"
private const val FRAGMENTS_HOME_OPTION = "--fragments-home"
private const val TRUST_FRAGMENT_HOST_OPTION = "--trust-fragment-host"
private const val UNTRUST_FRAGMENT_HOST_OPTION = "--untrust-fragment-host"
private const val MAXIMUM_FRAGMENT_BYTES_OPTION = "--maximum-fragment-bytes"
private const val UNKNOWN_SETTING = "unknown"

class ConfigCommand(
    private val getRepositorySettings: GetRepairableRepositorySettingsUseCase,
    private val updateRepositorySettings: UpdateRepositorySettingsUseCase,
    private val ignoreFragmentsHomes: IgnoreFragmentsHomesUseCase,
    private val resolveOutputFiles: ResolveOutputFilesUseCase,
    private val getUserSettings: GetUserSettingsUseCase,
    private val updateUserSettings: UpdateUserSettingsUseCase,
) : CliktCommand(
    name = COMMAND_NAME,
) {
    var reportedSettingsWarnings: Set<SettingsWarningGroup> = emptySet()
        private set

    override fun help(context: Context): String = "View or change repository settings. Use --user for personal settings"

    private val user by option("--user")
        .flag(default = false)
        .help("Apply this command to your personal settings across all repositories")

    private val defaultLoadoutName by option(DEFAULT_LOADOUT_OPTION)
        .help("Set the repository default loadout used by auto-sync hooks")

    private val unsetDefaultLoadout by option(UNSET_DEFAULT_LOADOUT_OPTION)
        .flag(default = false)
        .help("Clear the repository default loadout so auto-sync follows the active loadout")

    private val fragmentsHome by option(FRAGMENTS_HOME_OPTION)
        .help("Choose where to save copied fragments, relative to the repository root")

    private val trustedFragmentSourceHost by option(TRUST_FRAGMENT_HOST_OPTION)
        .help("Allow fragment copies from this exact HTTPS hostname")

    private val untrustedFragmentSourceHost by option(UNTRUST_FRAGMENT_HOST_OPTION)
        .help("Stop trusting this host for fragment copies")

    private val maximumFragmentCopyBytes by option(MAXIMUM_FRAGMENT_BYTES_OPTION)
        .int()
        .help(
            "Set the fragment copy size limit, up to ${RepositorySettings.DEFAULT_MAXIMUM_FRAGMENT_COPY_BYTES} bytes"
        )

    private val outputFiles by option("--output-files")
        .convert { value -> value.split(',').map(String::trim).filter(String::isNotEmpty) }
        .help(
            "List the files to generate, separated by commas. For example, " +
                "CLAUDE.md,AGENTS.md,GEMINI.md,.github/copilot-instructions.md"
        )

    private val unsetOutputFiles by option("--unset-output-files")
        .flag(default = false)
        .help("Clear this list to use the repository's list or the built-in defaults")

    override fun run() {
        if (user) {
            runForUser()
        } else {
            runForRepository()
        }
    }

    private fun runForRepository() {
        if (outputFiles?.isEmpty() == true) {
            fail(
                "List at least one output file, or remove the repository setting with " +
                    "'loadout config --unset-output-files'."
            )
        }

        val requestedUpdates =
            listOfNotNull(
                defaultLoadoutName?.let(RepositorySettingsUpdateInput::DefaultLoadout),
                RepositorySettingsUpdateInput.DefaultLoadout(null).takeIf { unsetDefaultLoadout },
                fragmentsHome?.let(RepositorySettingsUpdateInput::FragmentsHome),
                trustedFragmentSourceHost?.let(RepositorySettingsUpdateInput::TrustFragmentSourceHost),
                untrustedFragmentSourceHost?.let(RepositorySettingsUpdateInput::UntrustFragmentSourceHost),
                maximumFragmentCopyBytes?.let(RepositorySettingsUpdateInput::MaximumFragmentCopyBytes),
                outputFiles?.let(RepositorySettingsUpdateInput::OutputFiles),
                RepositorySettingsUpdateInput.UnsetOutputFiles.takeIf { unsetOutputFiles },
            )

        if (requestedUpdates.size > 1) {
            fail("Change one repository setting at a time.")
        }

        val requestedUpdate = requestedUpdates.singleOrNull()
        val fragmentsHomeBeforeUpdate =
            if (requestedUpdate is RepositorySettingsUpdateInput.FragmentsHome) readKnownFragmentsHome() else null
        val result = requestedUpdate?.let(updateRepositorySettings::invoke) ?: getRepositorySettings()

        result
            .fold(
                onSuccess = { repair ->
                    echoRepositorySettings(repair)
                    echoOutputFiles(resolveOutputFiles(repair))
                    reportedSettingsWarnings = SettingsWarningGroup.entries.toSet()
                    if (requestedUpdate is RepositorySettingsUpdateInput.FragmentsHome) {
                        updateIgnoreRules(fragmentsHomeBeforeUpdate, repair.settings.fragmentsHome)
                    }
                },
                onError = ::fail,
            )
    }

    private fun readKnownFragmentsHome(): String? =
        getRepositorySettings().fold(
            onSuccess = { repair -> (repair.fragmentsHome as? FragmentsHomeReading.Known)?.path },
            onError = { null },
        )

    private fun updateIgnoreRules(
        replacedFragmentsHome: String?,
        savedFragmentsHome: String,
    ) {
        ignoreFragmentsHomes(listOfNotNull(replacedFragmentsHome, savedFragmentsHome)).fold(
            onSuccess = {},
            onError = { error ->
                echoGitIgnoreRulesWarning(
                    error = error,
                    retryCommand = loadoutCommandLine(listOf(COMMAND_NAME, FRAGMENTS_HOME_OPTION, savedFragmentsHome)),
                    modeSelection = RepositoryModeSelection.Recorded,
                )
            },
        )
    }

    private fun runForUser() {
        repositoryOnlyOptions().firstOrNull()?.let { option -> fail("$option is a repo setting. Omit --user.") }

        if (outputFiles?.isEmpty() == true) {
            fail(
                "List at least one output file, or remove your user setting with " +
                    "'loadout config --user --unset-output-files'."
            )
        }

        val requestedUpdates =
            listOfNotNull(
                outputFiles?.let(UserSettingsUpdateInput::OutputFiles),
                UserSettingsUpdateInput.UnsetOutputFiles.takeIf { unsetOutputFiles },
            )

        if (requestedUpdates.size > 1) {
            fail("Change one user setting at a time.")
        }

        val requestedUpdate = requestedUpdates.singleOrNull()
        val result = requestedUpdate?.let(updateUserSettings::invoke) ?: getUserSettings()

        result.fold(
            onSuccess = { userSettings ->
                echoUserSettings(userSettings)
                reportedSettingsWarnings = setOf(SettingsWarningGroup.GeneralUserSettings)
                if (requestedUpdate != null) {
                    echo("Sync each repository to apply this change.")
                }
            },
            onError = ::fail,
        )
    }

    private fun repositoryOnlyOptions(): List<String> =
        listOfNotNull(
            DEFAULT_LOADOUT_OPTION.takeIf { defaultLoadoutName != null },
            UNSET_DEFAULT_LOADOUT_OPTION.takeIf { unsetDefaultLoadout },
            FRAGMENTS_HOME_OPTION.takeIf { fragmentsHome != null },
            TRUST_FRAGMENT_HOST_OPTION.takeIf { trustedFragmentSourceHost != null },
            UNTRUST_FRAGMENT_HOST_OPTION.takeIf { untrustedFragmentSourceHost != null },
            MAXIMUM_FRAGMENT_BYTES_OPTION.takeIf { maximumFragmentCopyBytes != null },
        )

    private fun echoRepositorySettings(repair: RepositorySettingsRepair) {
        echoRepositorySettingsWarnings(repair.warnings)
        val settings = repair.settings
        val settingsAreUnreadable = repair.warnings.reportUnreadableSettings
        val trustedHosts = settings.trustedFragmentSourceHosts.ifEmpty { listOf("none") }.joinToString()
        val copyLimitIsUnknown =
            settingsAreUnreadable ||
                repair.warnings.any { it is RepositorySettingsRepairWarning.InvalidCopyLimitIgnored }

        echo(
            when {
                settingsAreUnreadable -> "Default loadout: $UNKNOWN_SETTING"
                settings.defaultLoadoutName == null -> "No repository default loadout set."
                else -> "Default loadout: ${settings.defaultLoadoutName}"
            }
        )
        echo("Fragments home: ${repair.fragmentsHome.describe()}")
        echo("Trusted fragment source hosts: ${if (settingsAreUnreadable) UNKNOWN_SETTING else trustedHosts}")
        echo(
            "Maximum fragment copy size: " +
                if (copyLimitIsUnknown) UNKNOWN_SETTING else "${settings.maximumFragmentCopyBytes} bytes"
        )
    }

    private fun echoOutputFiles(resolution: OutputFilesResolution) {
        echoOutputFilesWarnings(resolution)
        echo("Output files: ${resolution.outputFiles.describe()} (${resolution.source.describe()})")
    }

    private fun echoUserSettings(userSettings: LocatedUserSettings) {
        echoUserSettingsWarnings(userSettings.repair.warnings)
        val notCreated = if (userSettings.file is UserSettingsFile.Absent) " (not created)" else ""
        echo("User settings: ${userSettings.file.location.displayPath}$notCreated")
        echo("Output files: ${userSettings.repair.outputFiles.describe()}")
    }

    private fun fail(error: LoadoutError): Nothing {
        echoError(error)
        throw ProgramResult(1)
    }

    private fun fail(message: String): Nothing {
        echo(message, err = true)
        throw ProgramResult(1)
    }

    companion object {
        private const val COMMAND_NAME = "config"
    }
}

private fun OutputFilesSource.describe(): String =
    when (this) {
        OutputFilesSource.BuiltInDefault -> "built-in default"
        OutputFilesSource.RepositorySetting -> "repository setting"
        is OutputFilesSource.UserSetting ->
            overriddenRepositorySetting
                ?.let { repositoryOutputFiles ->
                    "your user setting; overrides the repository setting ${repositoryOutputFiles.describe()}"
                }
                ?: "your user setting"

        is OutputFilesSource.Fallback -> describeFallback()
    }

private fun OutputFilesSource.Fallback.describeFallback(): String =
    when (substitute) {
        OutputFilesSubstitute.ManagedFiles -> "already managed by Loadout"
        is OutputFilesSubstitute.ValidEntries ->
            when (substitute.listedIn) {
                SettingsLayer.Repository -> "valid entries in the repository settings"
                SettingsLayer.User -> "valid entries in your user settings"
            }

        OutputFilesSubstitute.RepositorySetting -> "repository setting"
        OutputFilesSubstitute.BuiltInDefault -> "built-in default"
    }

private fun OutputFilesReading.describe(): String =
    when (this) {
        OutputFilesReading.NotSet -> "not set"
        is OutputFilesReading.Listed -> outputFiles.describe()
        is OutputFilesReading.Unknown -> validEntries.takeIf { it.isNotEmpty() }?.describe() ?: UNKNOWN_SETTING
    }

private fun FragmentsHomeReading.describe(): String =
    when (this) {
        is FragmentsHomeReading.Known -> path
        FragmentsHomeReading.Unknown -> UNKNOWN_SETTING
    }
