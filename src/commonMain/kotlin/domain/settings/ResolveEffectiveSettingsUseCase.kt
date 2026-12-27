package domain.settings

import domain.entity.LoadoutFileLocations
import domain.policy.repairRepositorySettings
import domain.repository.RepositorySettingsRepository
import domain.repository.UserSettingsRepository

class ResolveEffectiveSettingsUseCase(
    private val repositorySettingsRepository: RepositorySettingsRepository,
    private val userSettingsRepository: UserSettingsRepository,
    private val loadoutFileLocations: LoadoutFileLocations,
) {
    operator fun invoke(): EffectiveSettings =
        EffectiveSettings(
            repositorySettings = readRepositorySettings(),
            userSettings = userSettingsRepository.loadUserSettings(),
        )

    private fun readRepositorySettings(): RepositorySettingsReading =
        repositorySettingsRepository.loadRepositorySettings().fold(
            onSuccess = { settings ->
                RepositorySettingsReading.Readable(repairRepositorySettings(settings, loadoutFileLocations))
            },
            onError = RepositorySettingsReading::Unreadable,
        )
}
