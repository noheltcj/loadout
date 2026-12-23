package domain.usecase

import domain.entity.ComposedOutput
import domain.entity.Loadout
import domain.entity.LocalLoadoutState
import domain.entity.LocalLoadoutStateReading
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.OutputFilePath
import domain.repository.LocalLoadoutStateRepository

sealed interface CurrentLoadoutStatus {
    /** [managedPaths] can be non-empty: removing the active loadout or interrupting a first activation leaves records. */
    data class NoCurrentLoadout(val managedPaths: Set<OutputFilePath>) : CurrentLoadoutStatus

    data class Active(
        val loadout: Loadout,
        val composedOutput: ComposedOutput,
    ) : CurrentLoadoutStatus
}

/** Unreadable state reads as no selection, because [CheckLoadoutSyncUseCase] reports it after the command. */
class ReadCurrentLoadoutStatusUseCase(
    private val localLoadoutStateRepository: LocalLoadoutStateRepository,
    private val getLoadout: GetLoadoutUseCase,
    private val composeLoadout: ComposeLoadoutUseCase,
) {
    operator fun invoke(): Result<CurrentLoadoutStatus, LoadoutError> =
        when (val reading = localLoadoutStateRepository.loadLocalState()) {
            is LocalLoadoutStateReading.Unreadable ->
                Result.Success(CurrentLoadoutStatus.NoCurrentLoadout(managedPaths = emptySet()))

            is LocalLoadoutStateReading.Readable -> readStatus(reading.state)
        }

    private fun readStatus(state: LocalLoadoutState): Result<CurrentLoadoutStatus, LoadoutError> =
        state.activeLoadoutName
            ?.let { name ->
                getLoadout(name).flatMap { loadout ->
                    composeLoadout(loadout).map { composedOutput ->
                        CurrentLoadoutStatus.Active(loadout, composedOutput)
                    }
                }
            }
            ?: Result.Success(CurrentLoadoutStatus.NoCurrentLoadout(state.managedOutputs.keys))
}
