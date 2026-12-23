package domain.repository

import domain.entity.GitTracking
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.OutputFilePath

interface GitIndexRepository {
    /** Paths are compared ignoring case. A failed lookup is an error, so it never reads as untracked paths. */
    fun findTracking(paths: Set<OutputFilePath>): Result<GitTracking, LoadoutError>
}
