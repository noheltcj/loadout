package domain.policy

import domain.entity.LoadoutFileLocations
import domain.entity.UserSettings
import domain.entity.UserSettingsFile
import domain.entity.UserSettingsLocation
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

/**
 * The fragments directory varies by repository. [repairUserSettingsForRepository] checks it later.
 */
fun validateUserSettings(
    settings: UserSettings,
    loadoutFileLocations: LoadoutFileLocations,
): Result<UserSettings, LoadoutError> =
    validateOutputFileList(settings.outputFiles, reservedOutputDirectories(loadoutFileLocations))
        .map { validOutputFiles -> settings.copy(outputFiles = validOutputFiles) }

data class UserSettingsRepair(
    val settings: UserSettings,
    val warnings: List<UserSettingsRepairWarning>,
) {
    val outputFiles: OutputFilesReading
        get() =
            if (warnings.all { warning -> warning is UserSettingsRepairWarning.UnreadableSettingsReplaced }) {
                readKnownOutputFiles(settings.outputFiles)
            } else {
                readUnknownOutputFiles(settings.outputFiles, layerToRepair = SettingsLayer.User)
            }
}

val UserSettingsRepairWarning.affectsGeneratedText: Boolean
    get() = this is UserSettingsRepairWarning.UnreadableSettingsIgnored

sealed interface UserSettingsRepairWarning {
    data class UnreadableSettingsIgnored(
        val location: UserSettingsLocation,
        val error: LoadoutError.UnreadableUserSettings,
    ) : UserSettingsRepairWarning

    data class UnreadableSettingsReplaced(
        val location: UserSettingsLocation,
        val error: LoadoutError.UnreadableUserSettings,
    ) : UserSettingsRepairWarning

    data object EmptyOutputFileListIgnored : UserSettingsRepairWarning

    data class InvalidOutputFileIgnored(
        val invalidOutputFile: String,
        val error: LoadoutError.ValidationError,
    ) : UserSettingsRepairWarning
}

fun repairUserSettings(
    file: UserSettingsFile,
    loadoutFileLocations: LoadoutFileLocations,
): UserSettingsRepair = repairUserSettingsAgainst(file, reservedOutputDirectories(loadoutFileLocations))

fun repairUserSettingsForRepository(
    file: UserSettingsFile,
    loadoutFileLocations: LoadoutFileLocations,
    fragmentsHome: String,
): UserSettingsRepair = repairUserSettingsAgainst(file, reservedOutputDirectories(loadoutFileLocations) + fragmentsHome)

private fun repairUserSettingsAgainst(
    file: UserSettingsFile,
    reservedDirectories: List<String>,
): UserSettingsRepair =
    when (file) {
        is UserSettingsFile.Unlocatable,
        is UserSettingsFile.Absent,
        -> UserSettingsRepair(UserSettings(), warnings = emptyList())

        is UserSettingsFile.Unreadable ->
            UserSettingsRepair(
                settings = UserSettings(),
                warnings = listOf(UserSettingsRepairWarning.UnreadableSettingsIgnored(file.location, file.error)),
            )

        is UserSettingsFile.Present -> repairPresentUserSettings(file.settings, reservedDirectories)
    }

private fun repairPresentUserSettings(
    settings: UserSettings,
    reservedDirectories: List<String>,
): UserSettingsRepair {
    val repair = settings.outputFiles?.let { outputFiles -> repairOutputFileList(outputFiles, reservedDirectories) }
    val emptyListWarnings =
        listOfNotNull(
            UserSettingsRepairWarning.EmptyOutputFileListIgnored.takeIf { settings.outputFiles?.isEmpty() == true }
        )

    return UserSettingsRepair(
        settings =
        settings.copy(outputFiles = repair?.outputFiles?.map(OutputFilePath::value)?.ifEmpty { null }),
        warnings =
        emptyListWarnings + repair?.rejections.orEmpty().map { rejection ->
            UserSettingsRepairWarning.InvalidOutputFileIgnored(rejection.outputFile, rejection.error)
        },
    )
}
