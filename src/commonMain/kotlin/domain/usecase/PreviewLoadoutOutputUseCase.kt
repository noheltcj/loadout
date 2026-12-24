package domain.usecase

import domain.entity.ComposedOutput
import domain.entity.LoadoutFileLocations
import domain.entity.RenderedOutput
import domain.policy.RepositorySettingsRepairWarning
import domain.policy.UserSettingsRepairWarning
import domain.policy.repairUserSettings
import domain.settings.EffectiveSettings

data class LoadoutOutputPreview(
    val rendered: RenderedOutput,
    val repositorySettingsWarnings: List<RepositorySettingsRepairWarning>,
    val userSettingsWarnings: List<UserSettingsRepairWarning>,
)

class PreviewLoadoutOutputUseCase(
    private val renderLoadoutOutput: RenderLoadoutOutputUseCase,
    private val loadoutFileLocations: LoadoutFileLocations,
) {
    operator fun invoke(
        composedOutput: ComposedOutput,
        settings: EffectiveSettings,
    ): LoadoutOutputPreview =
        LoadoutOutputPreview(
            rendered = renderLoadoutOutput(RenderLoadoutOutputInput(composedOutput, settings)),
            repositorySettingsWarnings = settings.repositorySettings.warnings,
            userSettingsWarnings = repairUserSettings(settings.userSettings, loadoutFileLocations).warnings,
        )
}
