package domain.usecase

import domain.entity.LocalLoadoutStateReading
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.LocalLoadoutStateRepository
import domain.settings.EffectiveSettings

class CheckLoadoutSyncUseCase(
    private val localLoadoutStateRepository: LocalLoadoutStateRepository,
    private val getLoadout: GetLoadoutUseCase,
    private val composeLoadout: ComposeLoadoutUseCase,
    private val prepareLoadoutActivation: PrepareLoadoutActivationUseCase,
) {
    operator fun invoke(settings: EffectiveSettings): Result<LoadoutSyncState, LoadoutError> =
        when (val reading = localLoadoutStateRepository.loadLocalState()) {
            is LocalLoadoutStateReading.Unreadable ->
                Result.Success(LoadoutSyncState.UnreadableLocalState(reading.error))

            is LocalLoadoutStateReading.Readable ->
                reading.state.activeLoadoutName?.let { name -> planNextSync(name, settings) }
                    ?: Result.Success(LoadoutSyncState.NoCurrentLoadout)
        }

    private fun planNextSync(
        activeLoadoutName: String,
        settings: EffectiveSettings,
    ): Result<LoadoutSyncState, LoadoutError> =
        getLoadout(activeLoadoutName)
            .flatMap(composeLoadout::invoke)
            .flatMap { composedOutput ->
                prepareLoadoutActivation(
                    PrepareLoadoutActivationInput(composedOutput, settings, adoptedPaths = emptySet())
                )
            }
            .map(LoadoutSyncState::Active)
}
