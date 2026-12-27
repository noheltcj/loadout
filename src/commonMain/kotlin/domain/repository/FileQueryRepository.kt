package domain.repository

import domain.entity.PathEntry
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

interface FileQueryRepository {
    fun readFile(path: String): Result<String, LoadoutError>

    fun readFileBytes(path: String): Result<ByteArray, LoadoutError>

    fun readFileBytes(
        path: String,
        byteLimit: Int,
    ): Result<ByteArray, LoadoutError>

    fun fileExists(path: String): Boolean

    fun isRegularFile(path: String): Boolean

    fun entryAt(path: String): Result<PathEntry, LoadoutError>

    /** Follows symbolic links. False when either path does not exist. */
    fun isSameFile(
        firstPath: String,
        secondPath: String,
    ): Boolean

    /** Follows symbolic links. Uses `/` separators. */
    fun canonicalPath(path: String): Result<String, LoadoutError>

    /** Resolves `.` and `..` without following the symbolic links in [path]. Uses `/` separators. */
    fun absolutePath(path: String): Result<String, LoadoutError>

    /** Includes dangling symlinks so callers can distinguish missing files from unreadable ones. */
    fun listFiles(
        directory: String,
        extension: String? = null,
    ): Result<List<String>, LoadoutError>
}
