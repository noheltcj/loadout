package domain.usecase

import domain.entity.LocalLoadoutStateReading
import domain.entity.error.AdoptionRejection
import domain.entity.error.LoadoutError
import domain.entity.packaging.NonEmptyList
import domain.policy.SettingsLayer
import domain.policy.UserSettingsRepairWarning
import domain.settings.EffectiveSettings
import domain.settings.RepositorySettingsReading

data class ActivationContext(
    val repositorySettings: RepositorySettingsReading,
    val outputFiles: OutputFilesResolution,
)

val ActivationContext.unreadableSettingsLayers: List<SettingsLayer>
    get() =
        listOfNotNull(
            SettingsLayer.Repository.takeIf { repositorySettings is RepositorySettingsReading.Unreadable },
            SettingsLayer.User.takeIf {
                outputFiles.userSettingsWarnings.any { it is UserSettingsRepairWarning.UnreadableSettingsIgnored }
            },
        )

internal fun ActivationContext.rejectAdoptions(
    rejections: NonEmptyList<AdoptionRejection>,
): LoadoutError.AdoptionsRejected =
    LoadoutError.AdoptionsRejected(
        rejections = rejections,
        repositorySettingsWarnings = repositorySettings.warnings,
        userSettingsWarnings = outputFiles.userSettingsWarnings,
        layerToRepair = (outputFiles.source as? OutputFilesSource.Fallback)?.layerToRepair,
    )

class ResolveActivationContextUseCase(
    private val resolveOutputFiles: ResolveOutputFilesUseCase,
) {
    operator fun invoke(
        settings: EffectiveSettings,
        localState: LocalLoadoutStateReading,
    ): ActivationContext =
        ActivationContext(
            repositorySettings = settings.repositorySettings,
            outputFiles = resolveOutputFiles(settings, localState),
        )
}
