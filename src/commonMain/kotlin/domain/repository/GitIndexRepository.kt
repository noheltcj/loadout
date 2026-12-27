package domain.repository

import domain.entity.GitTracking
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.OutputFilePath

interface GitIndexRepository {
    /** Match paths case-insensitively. A failed lookup must never make a tracked file look untracked. */
    fun findTracking(paths: Set<OutputFilePath>): Result<GitTracking, LoadoutError>
}
