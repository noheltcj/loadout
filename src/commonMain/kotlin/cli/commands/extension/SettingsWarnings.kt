package cli.commands.extension

import cli.Constants
import com.github.ajalt.clikt.core.CliktCommand
import domain.entity.RepositorySettings
import domain.entity.UserSettingsLocation
import domain.entity.error.LoadoutError
import domain.policy.RepositorySettingsRepairWarning
import domain.policy.SettingsLayer
import domain.policy.UserSettingsRepairWarning
import domain.usecase.OutputFilesResolution
import domain.usecase.OutputFilesSource
import domain.usecase.OutputFilesSubstitute
import kotlinx.serialization.SerializationException

enum class SettingsWarningGroup { RepositorySettings, GeneralUserSettings, RepositorySpecificUserSettings }

fun CliktCommand.echoRepositorySettingsWarnings(warnings: List<RepositorySettingsRepairWarning>) {
    warnings.forEach { warning -> echo("Warning: ${warning.describe()}", err = true) }
}

private fun RepositorySettingsRepairWarning.describe(): String =
    when (this) {
        is RepositorySettingsRepairWarning.UnreadableSettingsIgnored ->
            "Could not read ${Constants.REPOSITORY_SETTINGS_FILE}, so Loadout ignored it.${error.causeDetail()}"
        is RepositorySettingsRepairWarning.UnreadableSettingsReplaced ->
            "Could not read ${Constants.REPOSITORY_SETTINGS_FILE}, so Loadout replaced it. " +
                "Its other settings are lost.${error.causeDetail()}"
        is RepositorySettingsRepairWarning.InvalidFragmentsHomeIgnored ->
            "Invalid fragments home '$invalidFragmentsHome' was ignored."
        is RepositorySettingsRepairWarning.InvalidFragmentsHomeReplaced ->
            "Invalid fragments home '$invalidFragmentsHome' was replaced with " +
                "'${RepositorySettings.DEFAULT_FRAGMENTS_HOME}'."
        is RepositorySettingsRepairWarning.InvalidTrustedHostIgnored ->
            "Invalid trusted fragment host '$invalidHost' was ignored."
        is RepositorySettingsRepairWarning.InvalidTrustedHostRemoved ->
            "Invalid trusted fragment host '$invalidHost' was removed."
        is RepositorySettingsRepairWarning.InvalidCopyLimitIgnored ->
            "Invalid fragment copy limit $invalidMaximumBytes was ignored."
        is RepositorySettingsRepairWarning.InvalidCopyLimitReplaced ->
            "Invalid fragment copy limit $invalidMaximumBytes was replaced with " +
                "${RepositorySettings.DEFAULT_MAXIMUM_FRAGMENT_COPY_BYTES} bytes."
        RepositorySettingsRepairWarning.EmptyOutputFileListIgnored ->
            "The empty output file list in ${Constants.REPOSITORY_SETTINGS_FILE} was ignored."
        RepositorySettingsRepairWarning.EmptyOutputFileListRemoved ->
            "The empty output file list in ${Constants.REPOSITORY_SETTINGS_FILE} was removed."
        is RepositorySettingsRepairWarning.InvalidOutputFileIgnored ->
            "Invalid output file '$invalidOutputFile' in ${Constants.REPOSITORY_SETTINGS_FILE} was ignored: " +
                "${error.validationMessage}."
        is RepositorySettingsRepairWarning.InvalidOutputFileRemoved ->
            "Invalid output file '$invalidOutputFile' in ${Constants.REPOSITORY_SETTINGS_FILE} was removed: " +
                "${error.validationMessage}."
    }

fun CliktCommand.echoOutputFilesWarnings(
    resolution: OutputFilesResolution,
    groups: List<SettingsWarningGroup> = SettingsWarningGroup.entries,
) {
    if (SettingsWarningGroup.GeneralUserSettings in groups) {
        echoUserSettingsWarnings(resolution.generalUserSettingsWarnings)
    }
    if (SettingsWarningGroup.RepositorySpecificUserSettings in groups) {
        echoUserSettingsWarnings(resolution.repositorySpecificUserSettingsWarnings)
    }
    val source = resolution.source

    if (source is OutputFilesSource.Fallback &&
        source.substitute == OutputFilesSubstitute.ManagedFiles &&
        source.layerToRepair.warningGroup in groups
    ) {
        echo(
            when (source.layerToRepair) {
                SettingsLayer.Repository -> "Until ${Constants.REPOSITORY_SETTINGS_FILE} is fixed, "
                SettingsLayer.User -> "Until your user settings are fixed, "
            } + "Loadout will keep managing the same output files.",
            err = true,
        )
    }
}

private val SettingsLayer.warningGroup: SettingsWarningGroup
    get() =
        when (this) {
            SettingsLayer.Repository -> SettingsWarningGroup.RepositorySettings
            SettingsLayer.User -> SettingsWarningGroup.GeneralUserSettings
        }

fun CliktCommand.echoUserSettingsWarnings(warnings: List<UserSettingsRepairWarning>) {
    warnings.forEach { warning -> echo("Warning: ${warning.describe()}", err = true) }
}

private fun UserSettingsRepairWarning.describe(): String =
    when (this) {
        is UserSettingsRepairWarning.UnreadableSettingsIgnored ->
            "Could not read the user settings in ${location.displayPath}, so Loadout ignored them.${error.causeDetail()}"
        is UserSettingsRepairWarning.UnreadableSettingsReplaced ->
            "Could not read the user settings in ${location.displayPath}, so Loadout replaced them.${error.causeDetail()}"
        UserSettingsRepairWarning.EmptyOutputFileListIgnored ->
            "The empty output file list in your user settings was ignored."
        is UserSettingsRepairWarning.InvalidOutputFileIgnored ->
            "Invalid output file '$invalidOutputFile' in your user settings was ignored: ${error.validationMessage}."
    }

private fun LoadoutError.RepairableRepositorySettingsError.causeDetail(): String =
    " ${((cause as? SerializationException)?.message ?: message).withoutJsonContent()}"

private fun LoadoutError.UnreadableUserSettings.causeDetail(): String =
    cause?.message?.let { message -> " ${message.withoutJsonContent()}" }.orEmpty()

/** Later lines of the parser error can expose the contents of the settings file. */
private fun String.withoutJsonContent(): String = lineSequence().first()

val UserSettingsLocation.displayPath: String
    get() = pathInHome?.let { relativePath -> "~/$relativePath" } ?: path
