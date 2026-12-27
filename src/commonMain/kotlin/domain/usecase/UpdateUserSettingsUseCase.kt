package domain.usecase

import domain.entity.LoadoutFileLocations
import domain.entity.UserSettings
import domain.entity.UserSettingsFile
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.entity.settingsOrDefaults
import domain.policy.UserSettingsRepairWarning
import domain.policy.repairUserSettings
import domain.policy.validateUserSettings
import domain.repository.UserSettingsRepository

sealed interface UserSettingsUpdateInput {
    data class OutputFiles(val outputFiles: List<String>) : UserSettingsUpdateInput

    data object UnsetOutputFiles : UserSettingsUpdateInput

    data class InjectGuidance(val isEnabled: Boolean) : UserSettingsUpdateInput
}

class UpdateUserSettingsUseCase(
    private val userSettingsRepository: UserSettingsRepository,
    private val loadoutFileLocations: LoadoutFileLocations,
) {
    operator fun invoke(input: UserSettingsUpdateInput): Result<LocatedUserSettings, LoadoutError> =
        when (val file = userSettingsRepository.loadUserSettings()) {
            is UserSettingsFile.Unlocatable ->
                Result.Error(LoadoutError.UserConfigDirectoryNotFound(file.environmentVariables))

            is UserSettingsFile.Located ->
                updateSettings(file, input).flatMap { updatedSettings ->
                    userSettingsRepository.saveUserSettings(file, updatedSettings).map {
                        describeSavedSettings(file, updatedSettings)
                    }
                }
        }

    private fun updateSettings(
        file: UserSettingsFile.Located,
        input: UserSettingsUpdateInput,
    ): Result<UserSettings, LoadoutError> =
        when (input) {
            is UserSettingsUpdateInput.OutputFiles ->
                validateUserSettings(
                    file.settingsOrDefaults.copy(outputFiles = input.outputFiles),
                    loadoutFileLocations
                )

            UserSettingsUpdateInput.UnsetOutputFiles -> Result.Success(file.settingsOrDefaults.copy(outputFiles = null))
            is UserSettingsUpdateInput.InjectGuidance ->
                Result.Success(file.settingsOrDefaults.copy(injectGuidance = input.isEnabled))
        }

    private fun describeSavedSettings(
        replacedFile: UserSettingsFile.Located,
        savedSettings: UserSettings,
    ): LocatedUserSettings {
        val savedFile = UserSettingsFile.Present(replacedFile.location, savedSettings)
        val repair = repairUserSettings(savedFile, loadoutFileLocations)

        return LocatedUserSettings(
            file = savedFile,
            repair = repair.copy(warnings = replacedFile.replacementWarnings() + repair.warnings),
        )
    }
}

private fun UserSettingsFile.Located.replacementWarnings(): List<UserSettingsRepairWarning> =
    when (this) {
        is UserSettingsFile.Unreadable -> listOf(UserSettingsRepairWarning.UnreadableSettingsReplaced(location, error))
        is UserSettingsFile.Present,
        is UserSettingsFile.Absent,
        -> emptyList()
    }
