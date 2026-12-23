package domain.entity

import domain.policy.OutputFilePath

sealed interface GitTracking {
    data object OutsideRepository : GitTracking

    /** Maps tracked paths to their exact capitalization in Git's index. */
    data class InsideRepository(val trackedPaths: Map<OutputFilePath, String>) : GitTracking
}
