package domain.repository

import domain.entity.LocalLoadoutState
import domain.entity.LocalLoadoutStateReading
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

interface LocalLoadoutStateRepository {
    fun loadLocalState(): LocalLoadoutStateReading

    fun saveLocalState(localState: LocalLoadoutState): Result<Unit, LoadoutError>
}
