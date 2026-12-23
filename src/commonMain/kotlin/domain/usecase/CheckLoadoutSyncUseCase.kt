package domain.usecase

import domain.entity.LocalLoadoutStateReading
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.LocalLoadoutStateRepository

class CheckLoadoutSyncUseCase(
    private val localLoadoutStateRepository: LocalLoadoutStateRepository,
    private val getLoadout: GetLoadoutUseCase,
    private val composeLoadout: ComposeLoadoutUseCase,
    private val getRepositorySettings: GetRepairableRepositorySettingsUseCase,
    private val prepareLoadoutActivation: PrepareLoadoutActivationUseCase,
) {
    operator fun invoke(): Result<LoadoutSyncState, LoadoutError> =
        when (val reading = localLoadoutStateRepository.loadLocalState()) {
            is LocalLoadoutStateReading.Unreadable ->
                Result.Success(LoadoutSyncState.UnreadableLocalState(reading.error))

            is LocalLoadoutStateReading.Readable ->
                reading.state.activeLoadoutName?.let(::planNextSync)
                    ?: Result.Success(LoadoutSyncState.NoCurrentLoadout)
        }

    private fun planNextSync(activeLoadoutName: String): Result<LoadoutSyncState, LoadoutError> =
        getLoadout(activeLoadoutName)
            .flatMap(composeLoadout::invoke)
            .flatMap { composedOutput ->
                getRepositorySettings().flatMap { repair ->
                    prepareLoadoutActivation(
                        PrepareLoadoutActivationInput(composedOutput, repair, adoptedPaths = emptySet())
                    )
                }
            }
            .map(LoadoutSyncState::Active)
}
