package domain.usecase

import domain.entity.Loadout
import domain.entity.error.LoadoutError

sealed interface CurrentLoadoutSelection {
    data object None : CurrentLoadoutSelection

    data class Selected(
        val loadout: Loadout,
    ) : CurrentLoadoutSelection
}

inline fun <T> CurrentLoadoutSelection.fold(
    onNone: () -> T,
    onSelected: (Loadout) -> T,
): T =
    when (this) {
        CurrentLoadoutSelection.None -> onNone()
        is CurrentLoadoutSelection.Selected -> onSelected(loadout)
    }

sealed interface LoadoutSyncState {
    data object NoCurrentLoadout : LoadoutSyncState

    data class UnreadableLocalState(
        val error: LoadoutError.UnreadableLocalState,
    ) : LoadoutSyncState

    data class Active(
        val nextActivation: PreparedLoadoutActivation,
    ) : LoadoutSyncState
}
