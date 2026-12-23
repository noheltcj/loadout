package data.filesystem

import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

interface FileLock {
    /** Creates the file at [path] when it is missing. Fails without running [block] when the lock stays taken. */
    fun <T> whileHolding(
        path: String,
        block: () -> Result<T, LoadoutError>,
    ): Result<T, LoadoutError>
}
