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

    fun canonicalPath(path: String): Result<String, LoadoutError>

    /** Includes symbolic links to missing files, so a caller can tell an unreadable file from an absent one. */
    fun listFiles(
        directory: String,
        extension: String? = null,
    ): Result<List<String>, LoadoutError>
}
