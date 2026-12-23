package data.filesystem

import domain.entity.PathEntry
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

interface CanonicalPathResolver {
    fun fileExists(path: String): Boolean

    fun entryAt(path: String): Result<PathEntry, LoadoutError>

    fun canonicalPath(path: String): Result<String, LoadoutError>
}
