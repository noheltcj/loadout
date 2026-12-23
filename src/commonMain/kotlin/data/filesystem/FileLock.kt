package data.filesystem

import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

interface FileLock {
    /** Creates [path] if needed. If the lock is still held, fails without running [block]. */
    fun <T> whileHolding(
        path: String,
        block: () -> Result<T, LoadoutError>,
    ): Result<T, LoadoutError>
}
