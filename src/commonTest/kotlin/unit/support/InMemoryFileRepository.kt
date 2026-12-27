package unit.support

import domain.entity.PathEntry
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.FileMutationRepository
import domain.repository.FileQueryRepository

enum class FileOperation {
    Read,
    Write,
    Replace,
    Copy,
    SetExecutable,
    CreateDirectory,
    Delete,
}

/** Paths are compared as written. Like the native repository, writing a file requires its parent directory. */
class InMemoryFileRepository(files: Map<String, String> = emptyMap()) : FileQueryRepository, FileMutationRepository {
    private val contentByPath = files.mapValues { (_, content) -> content.encodeToByteArray() }.toMutableMap()
    private val directories = files.keys.flatMap(::ancestorsOf).toMutableSet()
    private val pathByAlias = mutableMapOf<String, String>()
    private val symbolicLinks = mutableSetOf<String>()
    private val remainingSuccesses = mutableMapOf<Pair<FileOperation, String>, Int>()

    /** Every attempt after the first [successfulAttempts] fails. A copy is identified by its destination path. */
    fun failOn(
        operation: FileOperation,
        path: String,
        successfulAttempts: Int = 0,
    ) {
        remainingSuccesses[operation to path] = successfulAttempts
    }

    /** Simulate a case-insensitive filesystem by treating [alias] and [path] as the same file. */
    fun addAlias(
        alias: String,
        path: String,
    ) {
        pathByAlias[alias] = path
    }

    fun writeBytes(
        path: String,
        content: ByteArray,
    ) {
        contentByPath[path] = content
        directories += ancestorsOf(path)
    }

    /** [entryAt] reports the link and [replaceFile] replaces it. Every other operation uses the content at [path]. */
    fun addSymbolicLink(path: String) {
        symbolicLinks += path
    }

    override fun readFile(path: String): Result<String, LoadoutError> =
        readFileBytes(path).map(ByteArray::decodeToString)

    override fun readFileBytes(path: String): Result<ByteArray, LoadoutError> =
        attempt(FileOperation.Read, path) { requireContent(path).map(ByteArray::copyOf) }

    override fun readFileBytes(
        path: String,
        byteLimit: Int,
    ): Result<ByteArray, LoadoutError> =
        readFileBytes(path).map { content -> content.copyOf(minOf(content.size, byteLimit)) }

    override fun fileExists(path: String): Boolean = contentKeyOf(path) in contentByPath || directoryExists(path)

    override fun isRegularFile(path: String): Boolean = contentKeyOf(path) in contentByPath

    override fun entryAt(path: String): Result<PathEntry, LoadoutError> =
        Result.Success(
            when {
                path in symbolicLinks -> PathEntry.SymbolicLink
                contentKeyOf(path) in contentByPath -> PathEntry.RegularFile
                directoryExists(path) -> PathEntry.Directory
                else -> PathEntry.Absent
            }
        )

    override fun isSameFile(
        firstPath: String,
        secondPath: String,
    ): Boolean = fileExists(firstPath) && contentKeyOf(firstPath) == contentKeyOf(secondPath)

    override fun canonicalPath(path: String): Result<String, LoadoutError> =
        if (fileExists(path)) Result.Success(path) else missing(path)

    override fun absolutePath(path: String): Result<String, LoadoutError> = Result.Success(path)

    override fun listFiles(
        directory: String,
        extension: String?,
    ): Result<List<String>, LoadoutError> =
        attempt(FileOperation.Read, directory) {
            if (directoryExists(directory)) {
                Result.Success(
                    contentByPath.keys
                        .filter { path -> parentOf(path) == directory }
                        .filter { path -> extension == null || path.endsWith(".$extension") }
                        .sorted(),
                )
            } else {
                missing(directory)
            }
        }

    override fun writeFile(
        path: String,
        content: String,
    ): Result<Unit, LoadoutError.FileSystemError> =
        attempt(FileOperation.Write, path) { store(path, content.encodeToByteArray()) }

    override fun replaceFile(
        path: String,
        content: String,
    ): Result<Unit, LoadoutError.FileSystemError> =
        attempt(FileOperation.Replace, path) {
            store(path, content.encodeToByteArray()).map { symbolicLinks -= path }
        }

    override fun copyFile(
        sourcePath: String,
        destinationPath: String,
    ): Result<Unit, LoadoutError.FileSystemError> =
        attempt(FileOperation.Copy, destinationPath) {
            requireContent(sourcePath).flatMap { content -> store(destinationPath, content) }
        }

    override fun setExecutable(path: String): Result<Unit, LoadoutError.FileSystemError> =
        attempt(FileOperation.SetExecutable, path) { requireContent(path).map { } }

    override fun createDirectory(path: String): Result<Unit, LoadoutError> =
        attempt(FileOperation.CreateDirectory, path) {
            when {
                path in contentByPath ->
                    Result.Error(LoadoutError.FileSystemError("Failed to create directory: $path"))
                !directoryExists(parentOf(path)) -> missing(parentOf(path))
                else -> {
                    directories += path
                    Result.Success(Unit)
                }
            }
        }

    override fun createDirectories(path: String): Result<Unit, LoadoutError> {
        (ancestorsOf(path) + path).forEach { directory ->
            val result = createDirectory(directory)
            if (result is Result.Error) return result
        }
        return Result.Success(Unit)
    }

    override fun deleteFile(path: String): Result<Unit, LoadoutError> =
        attempt(FileOperation.Delete, path) {
            requireContent(path).map { contentByPath -= path }
        }

    private fun contentKeyOf(path: String): String = pathByAlias[path] ?: path

    private fun <T> attempt(
        operation: FileOperation,
        path: String,
        block: () -> Result<T, LoadoutError.FileSystemError>,
    ): Result<T, LoadoutError.FileSystemError> {
        val operationOnPath = operation to path
        val successesLeft = remainingSuccesses[operationOnPath] ?: return block()
        if (successesLeft == 0) return Result.Error(LoadoutError.FileSystemError("$operation failed: $path"))

        remainingSuccesses[operationOnPath] = successesLeft - 1
        return block()
    }

    private fun store(
        path: String,
        content: ByteArray,
    ): Result<Unit, LoadoutError.FileSystemError> =
        when {
            directoryExists(path) -> Result.Error(LoadoutError.FileSystemError("Cannot create file: $path"))
            !directoryExists(parentOf(path)) -> missing(parentOf(path))
            else -> {
                contentByPath[path] = content
                Result.Success(Unit)
            }
        }

    private fun requireContent(path: String): Result<ByteArray, LoadoutError.FileSystemError> =
        contentByPath[contentKeyOf(path)]?.let { content -> Result.Success(content) } ?: missing(path)

    private fun missing(path: String): Result.Error<LoadoutError.FileSystemError> =
        Result.Error(LoadoutError.FileSystemError("No such file or directory: $path"))

    private fun directoryExists(path: String): Boolean = path in ROOT_DIRECTORIES || path in directories
}

private val ROOT_DIRECTORIES = setOf(".", "/")

private fun parentOf(path: String): String =
    when (val separatorIndex = path.lastIndexOf('/')) {
        -1 -> "."
        0 -> "/"
        else -> path.substring(0, separatorIndex)
    }

private fun ancestorsOf(path: String): List<String> =
    generateSequence(parentOf(path), ::parentOf)
        .takeWhile { directory -> directory !in ROOT_DIRECTORIES }
        .toList()
        .asReversed()
