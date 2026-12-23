package domain.usecase

import domain.entity.DeleteLoadoutResult
import domain.entity.LocalLoadoutState
import domain.entity.LocalLoadoutStateReading
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.validateLoadoutName
import domain.repository.LoadoutRepository
import domain.repository.LocalLoadoutStateRepository

class RemoveLoadoutUseCase(
    private val loadoutRepository: LoadoutRepository,
    private val localLoadoutStateRepository: LocalLoadoutStateRepository,
) {
    operator fun invoke(name: String): Result<DeleteLoadoutResult, LoadoutError> =
        validateLoadoutName(name).flatMap { validName ->
            if (loadoutRepository.exists(validName)) {
                removeLoadout(validName)
            } else {
                Result.Error(LoadoutError.LoadoutNotFound(validName))
            }
        }

    private fun removeLoadout(name: String): Result<DeleteLoadoutResult, LoadoutError> {
        val stateSelectingLoadout = findStateSelecting(name)

        return clearSelection(stateSelectingLoadout)
            .flatMap {
                loadoutRepository.delete(name).also { result ->
                    if (result is Result.Error) stateSelectingLoadout?.let(localLoadoutStateRepository::saveLocalState)
                }
            }
            .map { DeleteLoadoutResult(name, clearedCurrentLoadout = stateSelectingLoadout != null) }
    }

    private fun findStateSelecting(loadoutName: String): LocalLoadoutState? =
        when (val reading = localLoadoutStateRepository.loadLocalState()) {
            is LocalLoadoutStateReading.Unreadable -> null
            is LocalLoadoutStateReading.Readable ->
                reading.state.takeIf { state -> state.activeLoadoutName == loadoutName }
        }

    private fun clearSelection(state: LocalLoadoutState?): Result<Unit, LoadoutError> =
        if (state == null) {
            Result.Success(Unit)
        } else {
            localLoadoutStateRepository.saveLocalState(state.copy(activeLoadoutName = null))
        }
}
