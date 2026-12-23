package domain.repository

import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

interface FileMutationRepository {
    fun writeFile(
        path: String,
        content: String,
    ): Result<Unit, LoadoutError.FileSystemError>

    /** Replaces the whole file or nothing. A symbolic link at [path] is replaced, and its target is left alone. */
    fun replaceFile(
        path: String,
        content: String,
    ): Result<Unit, LoadoutError.FileSystemError>

    /** Succeeds only once the copy is flushed to disk. A failed copy leaves no file at [destinationPath]. */
    fun copyFile(
        sourcePath: String,
        destinationPath: String,
    ): Result<Unit, LoadoutError.FileSystemError>

    fun setExecutable(path: String): Result<Unit, LoadoutError.FileSystemError>

    fun createDirectory(path: String): Result<Unit, LoadoutError>

    fun createDirectories(path: String): Result<Unit, LoadoutError>

    fun deleteFile(path: String): Result<Unit, LoadoutError>
}
