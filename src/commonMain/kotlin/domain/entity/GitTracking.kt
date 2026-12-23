package domain.entity

import domain.policy.OutputFilePath

sealed interface GitTracking {
    data object OutsideRepository : GitTracking

    /** Holds only tracked paths. The values use Git's spelling, which can differ by case. */
    data class InsideRepository(val trackedPaths: Map<OutputFilePath, String>) : GitTracking
}
