package domain.entity

import domain.entity.error.LoadoutError
import domain.policy.OutputFilePath

data class LocalLoadoutState(
    /** Null when no loadout is active. The managed outputs outlive the selection. */
    val activeLoadoutName: String?,
    /** The digest of the content Loadout last wrote to each path. */
    val managedOutputs: Map<OutputFilePath, ContentDigest>,
)

sealed interface LocalLoadoutStateReading {
    data class Readable(val state: LocalLoadoutState) : LocalLoadoutStateReading

    data class Unreadable(val error: LoadoutError.UnreadableLocalState) : LocalLoadoutStateReading
}

/** Empty when the state is unreadable, because it is then no evidence of ownership. */
val LocalLoadoutStateReading.managedOutputs: Map<OutputFilePath, ContentDigest>
    get() =
        when (this) {
            is LocalLoadoutStateReading.Readable -> state.managedOutputs
            is LocalLoadoutStateReading.Unreadable -> emptyMap()
        }
