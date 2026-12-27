package domain.repository

import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.OutputFilePath

interface GitIgnoreRepository {
    /** One path beneath a symbolic link or a nested repository makes the whole lookup fail. */
    fun findIgnoredPaths(paths: Set<OutputFilePath>): Result<Set<OutputFilePath>, LoadoutError>
}
