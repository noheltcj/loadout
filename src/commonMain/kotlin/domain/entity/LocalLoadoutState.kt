package domain.entity

import domain.entity.error.LoadoutError
import domain.policy.OutputFilePath

data class LocalLoadoutState(
    /** Even when this is null, we may still manage files from an earlier activation. */
    val activeLoadoutName: String?,
    /** The digest of the content Loadout last wrote to each path. */
    val managedOutputs: Map<OutputFilePath, ContentDigest>,
)

sealed interface LocalLoadoutStateReading {
    data class Readable(val state: LocalLoadoutState) : LocalLoadoutStateReading

    data class Unreadable(val error: LoadoutError.UnreadableLocalState) : LocalLoadoutStateReading
}

/** If we can't read the state, we can't safely assume we own any files. */
val LocalLoadoutStateReading.managedOutputs: Map<OutputFilePath, ContentDigest>
    get() =
        when (this) {
            is LocalLoadoutStateReading.Readable -> state.managedOutputs
            is LocalLoadoutStateReading.Unreadable -> emptyMap()
        }
