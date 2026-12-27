package cli.commands

import cli.commands.extension.SettingsWarningGroup
import cli.commands.extension.SuggestedArgument
import cli.commands.extension.SuggestedCommand
import cli.commands.extension.describe
import cli.commands.extension.displayPath
import cli.commands.extension.echoGitIgnoreRulesWarning
import cli.commands.extension.echoRepositorySettingsWarnings
import cli.commands.extension.echoSettingsFallbacks
import cli.commands.extension.echoUserSettingsWarnings
import cli.echoError
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.options.convert
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.choice
import com.github.ajalt.clikt.parameters.types.int
import domain.entity.RepositorySettings
import domain.entity.UserSettingsFile
import domain.entity.error.LoadoutError
import domain.entity.packaging.NonEmptyList
import domain.guidance.GuidanceInjection
import domain.guidance.GuidanceInjectionReading
import domain.guidance.ReadingHint
import domain.guidance.guidanceInjection
import domain.guidance.readingHint
import domain.policy.FragmentsHomeReading
import domain.policy.OutputFilesReading
import domain.policy.RepositorySettingsRepairWarning
import domain.policy.SettingsLayer
import domain.policy.pathOrDefault
import domain.settings.EffectiveSettings
import domain.settings.RepositorySettingsReading
import domain.settings.ResolveEffectiveSettingsUseCase
import domain.settings.readableSettings
import domain.usecase.GetUserSettingsUseCase
import domain.usecase.IgnoreFragmentsHomesUseCase
import domain.usecase.LocatedUserSettings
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
private const val INDEXED_DOCS_OPTION = "--indexed-docs"
private const val UNKNOWN_SETTING = "unknown"
private const val ENABLED_SETTING = "on"
private const val DISABLED_SETTING = "off"

class ConfigCommand(
    private val resolveEffectiveSettings: ResolveEffectiveSettingsUseCase,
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

    private val injectGuidance by option("--inject-guidance")
        .choice(ENABLED_SETTING to true, DISABLED_SETTING to false)
        .help(
            "Turn the usage guidance in generated files on or off. " +
                "Turning it off in either the repository or your personal settings omits it"
        )

    private val indexedDocs by option(INDEXED_DOCS_OPTION)
        .choice(ENABLED_SETTING to true, DISABLED_SETTING to false)
        .help(
            "Turn the hint about reading indexed documents on or off. " +
                "It is part of the usage guidance. 'loadout read' works the same either way"
        )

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
                injectGuidance?.let(RepositorySettingsUpdateInput::InjectGuidance),
                indexedDocs?.let(RepositorySettingsUpdateInput::IndexedDocs),
            )

        if (requestedUpdates.size > 1) {
            fail("Change one repository setting at a time.")
        }

        val savedSettings = resolveEffectiveSettings()
        val requestedUpdate = requestedUpdates.singleOrNull()
        val settings = requestedUpdate?.let { update -> applyUpdate(savedSettings, update) } ?: savedSettings

        echoRepositorySettings(settings.repositorySettings)
        echoGeneratedFileSettings(settings)
        reportedSettingsWarnings = SettingsWarningGroup.entries.toSet()
        if (requestedUpdate is RepositorySettingsUpdateInput.FragmentsHome) {
            val replacedFragmentsHome = savedSettings.repositorySettings.fragmentsHome

            updateIgnoreRules(
                replacedFragmentsHome = (replacedFragmentsHome as? FragmentsHomeReading.Known)?.path,
                savedFragmentsHome = settings.repositorySettings.fragmentsHome.pathOrDefault,
            )
        }
    }

    private fun applyUpdate(
        settings: EffectiveSettings,
        update: RepositorySettingsUpdateInput,
    ): EffectiveSettings =
        updateRepositorySettings(settings.repositorySettings, update).fold(
            onSuccess = { updatedSettings -> settings.copy(repositorySettings = updatedSettings) },
            onError = ::fail,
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
                    retryCommand =
                    SuggestedCommand(
                        COMMAND_NAME,
                        SuggestedArgument.Option(FRAGMENTS_HOME_OPTION, savedFragmentsHome),
                    ).commandLine,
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
                injectGuidance?.let(UserSettingsUpdateInput::InjectGuidance),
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
            INDEXED_DOCS_OPTION.takeIf { indexedDocs != null },
        )

    private fun echoRepositorySettings(reading: RepositorySettingsReading) {
        val settings = reading.readableSettings

        echoRepositorySettingsWarnings(reading.warnings)
        echo(
            when {
                settings == null -> "Default loadout: $UNKNOWN_SETTING"
                settings.defaultLoadoutName == null -> "No repository default loadout set."
                else -> "Default loadout: ${settings.defaultLoadoutName}"
            }
        )
        echo("Fragments home: ${reading.fragmentsHome.describe()}")
        echo("Trusted fragment source hosts: ${settings?.describeTrustedHosts() ?: UNKNOWN_SETTING}")
        echo("Maximum fragment copy size: ${reading.describeCopyLimit()}")
    }

    private fun echoGeneratedFileSettings(settings: EffectiveSettings) {
        val outputFiles = resolveOutputFiles(settings)
        val guidanceInjection = settings.guidanceInjection

        echoUserSettingsWarnings(outputFiles)
        echoSettingsFallbacks(outputFiles.source, guidanceInjection)
        echo("Output files: ${outputFiles.outputFiles.describe()} (${outputFiles.source.describe()})")
        echo("Injected guidance: ${guidanceInjection.describe()}")
        echo("Reading hint: ${settings.readingHint.describe()}")
    }

    private fun echoUserSettings(userSettings: LocatedUserSettings) {
        echoUserSettingsWarnings(userSettings.repair.warnings)
        val notCreated = if (userSettings.file is UserSettingsFile.Absent) " (not created)" else ""
        echo("User settings: ${userSettings.file.location.displayPath}$notCreated")
        echo("Output files: ${userSettings.repair.outputFiles.describe()}")
        echo("Injected guidance: ${userSettings.file.guidanceInjection.describe()}")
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

private fun RepositorySettings.describeTrustedHosts(): String =
    trustedFragmentSourceHosts.ifEmpty { listOf("none") }.joinToString()

private fun RepositorySettingsReading.describeCopyLimit(): String {
    val isKnown = warnings.none { it is RepositorySettingsRepairWarning.InvalidCopyLimitIgnored }

    return readableSettings?.takeIf { isKnown }?.let { settings -> "${settings.maximumFragmentCopyBytes} bytes" }
        ?: UNKNOWN_SETTING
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

private fun GuidanceInjection.describe(): String =
    when (this) {
        GuidanceInjection.Enabled -> ENABLED_SETTING
        is GuidanceInjection.Disabled -> {
            val responsibleSettings =
                disabledBy.toList().describe(repositoryLayer = "repository setting", userLayer = "your user setting")

            "$DISABLED_SETTING ($responsibleSettings)"
        }

        is GuidanceInjection.Unknown -> describeUnreadable(unreadableLayers)
    }

private fun ReadingHint.describe(): String =
    when (this) {
        ReadingHint.Included -> ENABLED_SETTING
        ReadingHint.IndexedDocsOff -> "$DISABLED_SETTING (indexed documents are off)"
        is ReadingHint.Suppressed -> {
            val suppressingSettings = suppressedBy.toList().describe(repositoryLayer = "the repository settings")

            "$DISABLED_SETTING ($suppressingSettings turn injected guidance off)"
        }

        is ReadingHint.Unknown -> describeUnreadable(unreadableLayers)
    }

private fun describeUnreadable(layers: NonEmptyList<SettingsLayer>): String =
    "$UNKNOWN_SETTING (could not read ${layers.toList().describe()})"

private fun GuidanceInjectionReading.describe(): String =
    when (this) {
        is GuidanceInjectionReading.Known -> if (isEnabled) ENABLED_SETTING else DISABLED_SETTING
        GuidanceInjectionReading.Unknown -> UNKNOWN_SETTING
    }

private fun FragmentsHomeReading.describe(): String =
    when (this) {
        is FragmentsHomeReading.Known -> path
        FragmentsHomeReading.Unknown -> UNKNOWN_SETTING
    }
