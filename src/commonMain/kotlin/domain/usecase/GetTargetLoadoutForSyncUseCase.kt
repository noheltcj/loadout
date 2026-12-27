package domain.usecase

import domain.entity.LocalLoadoutStateReading
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.LocalLoadoutStateRepository
import domain.settings.RepositorySettingsReading
import domain.settings.readableSettings

enum class SyncSelection {
    ActiveLoadout,
    RepositoryDefaultThenActive,
}

class GetTargetLoadoutForSyncUseCase(
    private val localLoadoutStateRepository: LocalLoadoutStateRepository,
    private val getLoadout: GetLoadoutUseCase,
) {
    operator fun invoke(
        selection: SyncSelection,
        repositorySettings: RepositorySettingsReading,
    ): Result<CurrentLoadoutSelection, LoadoutError> =
        when (selection) {
            SyncSelection.ActiveLoadout -> getActiveLoadout()
            SyncSelection.RepositoryDefaultThenActive ->
                repositorySettings.readableSettings?.defaultLoadoutName
                    ?.let { defaultName -> getLoadout(defaultName).map(CurrentLoadoutSelection::Selected) }
                    ?: getActiveLoadout()
        }

    private fun getActiveLoadout(): Result<CurrentLoadoutSelection, LoadoutError> =
        when (val reading = localLoadoutStateRepository.loadLocalState()) {
            is LocalLoadoutStateReading.Unreadable -> Result.Error(reading.error)
            is LocalLoadoutStateReading.Readable ->
                reading.state.activeLoadoutName
                    ?.let { name -> getLoadout(name).map(CurrentLoadoutSelection::Selected) }
                    ?: Result.Success(CurrentLoadoutSelection.None)
        }
}
