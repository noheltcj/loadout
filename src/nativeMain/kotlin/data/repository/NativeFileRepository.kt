package data.repository

import data.platform.platformAbsolutePathOrNull
import data.platform.platformCanonicalPath
import data.platform.platformCreateFileLike
import data.platform.platformFlush
import data.platform.platformForwardSlashPath
import data.platform.platformIsSameFile
import data.platform.platformMakeExecutable
import data.platform.platformMkdir
import data.platform.platformPathEntry
import data.platform.platformReplaceFile
import domain.entity.PathEntry
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.resolveDotSegments
import domain.repository.FileMutationRepository
import domain.repository.FileQueryRepository
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.FILE
import platform.posix.F_OK
import platform.posix.S_IFDIR
import platform.posix.S_IFMT
import platform.posix.S_IFREG
import platform.posix.access
import platform.posix.closedir
import platform.posix.errno
import platform.posix.fclose
import platform.posix.ferror
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fwrite
import platform.posix.opendir
import platform.posix.readdir
import platform.posix.set_posix_errno
import platform.posix.stat
import platform.posix.unlink
import kotlin.random.Random

@OptIn(ExperimentalForeignApi::class)
class NativeFileRepository : FileQueryRepository, FileMutationRepository {
    override fun readFile(path: String): Result<String, LoadoutError> {
        return try {
            val file =
                fopen(path, "r") ?: return Result.Error(
                    LoadoutError.FileSystemError("Cannot open file: $path"),
                )

            try {
                // Decode once at the end. A multibyte character can span two reads.
                readAllBytes(file, path).map(ByteArray::decodeToString)
            } finally {
                fclose(file)
            }
        } catch (e: Exception) {
            Result.Error(LoadoutError.FileSystemError("Error reading file: $path", e))
        }
    }

    override fun readFileBytes(path: String): Result<ByteArray, LoadoutError> {
        return try {
            val file =
                fopen(path, "rb") ?: return Result.Error(
                    LoadoutError.FileSystemError("Cannot open file: $path"),
                )

            try {
                readAllBytes(file, path)
            } finally {
                fclose(file)
            }
        } catch (e: Exception) {
            Result.Error(LoadoutError.FileSystemError("Error reading file: $path", e))
        }
    }

    override fun readFileBytes(
        path: String,
        byteLimit: Int,
    ): Result<ByteArray, LoadoutError> {
        return try {
            val file =
                fopen(path, "rb") ?: return Result.Error(
                    LoadoutError.FileSystemError("Cannot open file: $path"),
                )

            try {
                val content = ByteArray(byteLimit)
                var contentSize = 0

                while (contentSize < byteLimit) {
                    when (val bytesRead = readBytes(file, path, content, contentSize)) {
                        is Result.Error -> return bytesRead
                        is Result.Success -> {
                            if (bytesRead.value == 0) break
                            contentSize += bytesRead.value
                        }
                    }
                }

                Result.Success(content.copyOf(contentSize))
            } finally {
                fclose(file)
            }
        } catch (e: Exception) {
            Result.Error(LoadoutError.FileSystemError("Error reading file: $path", e))
        }
    }

    override fun writeFile(
        path: String,
        content: String,
    ): Result<Unit, LoadoutError.FileSystemError> =
        fopen(path, "wb")
            ?.let { file -> writeContent(file, path, content) }
            ?: cannotCreate(path)

    override fun replaceFile(
        path: String,
        content: String,
    ): Result<Unit, LoadoutError.FileSystemError> {
        val replacementPath = temporarySiblingOf(path)
        val directory = path.substringBeforeLast('/', missingDelimiterValue = "the current directory")
        val replacement =
            platformCreateFileLike(modelPath = path, path = replacementPath) ?: return Result.Error(
                LoadoutError.FileSystemError("Cannot write file: $path (cannot create a temporary file in $directory)"),
            )
        val message =
            when {
                writeContent(replacement, replacementPath, content) is Result.Error ->
                    "Cannot write file: $path (could not write a complete temporary file in $directory)"

                !platformReplaceFile(replacementPath, path) -> "Cannot write file: $path"
                else -> return Result.Success(Unit)
            }

        unlink(replacementPath)
        return Result.Error(LoadoutError.FileSystemError(message))
    }

    override fun copyFile(
        sourcePath: String,
        destinationPath: String,
    ): Result<Unit, LoadoutError.FileSystemError> {
        val source =
            fopen(sourcePath, "rb") ?: return Result.Error(
                LoadoutError.FileSystemError("Cannot open file: $sourcePath"),
            )

        return try {
            val destination =
                platformCreateFileLike(modelPath = sourcePath, path = destinationPath)
                    ?: return cannotCreate(destinationPath)

            writeAndClose(destination, destinationPath) {
                copyBytes(source, sourcePath, destination, destinationPath)
            }.mapError { error ->
                unlink(destinationPath)
                error
            }
        } finally {
            fclose(source)
        }
    }

    override fun setExecutable(path: String): Result<Unit, LoadoutError.FileSystemError> =
        try {
            if (platformMakeExecutable(path) == 0) {
                Result.Success(Unit)
            } else {
                Result.Error(LoadoutError.FileSystemError("Failed to set executable bit on: $path"))
            }
        } catch (e: Exception) {
            Result.Error(LoadoutError.FileSystemError("Error setting executable bit on: $path", e))
        }

    override fun fileExists(path: String): Boolean = access(path, F_OK) == 0

    override fun isRegularFile(path: String): Boolean = fileType(path) == S_IFREG.toUInt()

    override fun entryAt(path: String): Result<PathEntry, LoadoutError> =
        platformPathEntry(path)
            ?.let { entry -> Result.Success(entry) }
            ?: Result.Error(LoadoutError.FileSystemError("Cannot access path: $path"))

    override fun isSameFile(
        firstPath: String,
        secondPath: String,
    ): Boolean = platformIsSameFile(firstPath, secondPath)

    override fun canonicalPath(path: String): Result<String, LoadoutError> =
        try {
            val resolved = platformCanonicalPath(path)
                ?: return Result.Error(LoadoutError.FileSystemError("Cannot resolve path: $path"))
            Result.Success(resolved)
        } catch (error: Exception) {
            Result.Error(LoadoutError.FileSystemError("Error resolving path: $path", error))
        }

    override fun absolutePath(path: String): Result<String, LoadoutError> =
        platformAbsolutePathOrNull(path)
            ?.let { absolutePath -> Result.Success(absolutePath) }
            ?: resolveFromWorkingDirectory(platformForwardSlashPath(path))

    private fun resolveFromWorkingDirectory(relativePath: String): Result<String, LoadoutError> {
        val (parentSegments, remainingSegments) =
            resolveDotSegments(relativePath, isAbsolute = false).partition { segment -> segment == ".." }

        return canonicalPath(parentSegments.joinToString("/").ifEmpty { "." }).map { startingDirectory ->
            (listOf(startingDirectory.trimEnd('/')) + remainingSegments).joinToString("/")
        }
    }

    override fun createDirectory(path: String): Result<Unit, LoadoutError> =
        if (isDirectory(path)) {
            Result.Success(Unit)
        } else {
            try {
                val result = platformMkdir(path)
                // Another process can create the directory first.
                if (result == 0 || isDirectory(path)) {
                    Result.Success(Unit)
                } else {
                    Result.Error(LoadoutError.FileSystemError("Failed to create directory: $path"))
                }
            } catch (e: Exception) {
                Result.Error(LoadoutError.FileSystemError("Error creating directory: $path", e))
            }
        }

    override fun createDirectories(path: String): Result<Unit, LoadoutError> {
        val root = if (path.startsWith('/')) "/" else ""
        var currentPath = ""
        for (segment in path.split('/').filter(String::isNotBlank)) {
            currentPath = if (currentPath.isEmpty()) "$root$segment" else "$currentPath/$segment"
            when (val result = createDirectory(currentPath)) {
                is Result.Success -> Unit
                is Result.Error -> return result
            }
        }
        return Result.Success(Unit)
    }

    override fun listFiles(
        directory: String,
        extension: String?,
    ): Result<List<String>, LoadoutError> {
        return try {
            val files = mutableListOf<String>()
            val dir =
                opendir(directory) ?: return Result.Error(
                    LoadoutError.FileSystemError("Cannot open directory: $directory"),
                )

            try {
                while (true) {
                    set_posix_errno(0)
                    val entry = readdir(dir)
                    if (entry == null) {
                        if (errno == 0) break
                        return Result.Error(LoadoutError.FileSystemError("Error reading directory: $directory"))
                    }
                    val name = entry.pointed.d_name.toKString()

                    if (name == "." || name == "..") continue

                    val fullPath = "$directory/$name"
                    val matchesExtension = extension == null || name.endsWith(".$extension")

                    if (matchesExtension) {
                        when (platformPathEntry(fullPath)) {
                            PathEntry.Absent,
                            PathEntry.Directory,
                            -> Unit

                            PathEntry.SymbolicLink -> if (!isDirectory(fullPath)) files.add(fullPath)
                            PathEntry.RegularFile,
                            PathEntry.Other,
                            -> files.add(fullPath)

                            null ->
                                return Result.Error(LoadoutError.FileSystemError("Cannot access path: $fullPath"))
                        }
                    }
                }
            } finally {
                closedir(dir)
            }

            Result.Success(files.sorted())
        } catch (e: Exception) {
            Result.Error(LoadoutError.FileSystemError("Error listing files in directory: $directory", e))
        }
    }

    override fun deleteFile(path: String): Result<Unit, LoadoutError> =
        try {
            val result = unlink(path)
            if (result == 0) {
                Result.Success(Unit)
            } else {
                Result.Error(LoadoutError.FileSystemError("Failed to delete file: $path"))
            }
        } catch (e: Exception) {
            Result.Error(LoadoutError.FileSystemError("Error deleting file: $path", e))
        }

    private fun readAllBytes(
        file: CPointer<FILE>,
        path: String,
    ): Result<ByteArray, LoadoutError.FileSystemError> {
        var content = ByteArray(READ_BUFFER_BYTES)
        var contentSize = 0

        while (true) {
            if (contentSize == content.size) content = content.copyOf(content.size * 2)

            when (val bytesRead = readBytes(file, path, content, contentSize)) {
                is Result.Error -> return bytesRead
                is Result.Success -> {
                    if (bytesRead.value == 0) return Result.Success(content.copyOf(contentSize))
                    contentSize += bytesRead.value
                }
            }
        }
    }

    private fun cannotCreate(path: String): Result.Error<LoadoutError.FileSystemError> =
        Result.Error(LoadoutError.FileSystemError("Cannot create file: $path"))

    private fun writeContent(
        file: CPointer<FILE>,
        path: String,
        content: String,
    ): Result<Unit, LoadoutError.FileSystemError> =
        writeAndClose(file, path) {
            val bytes = content.encodeToByteArray()
            writeBytes(file, path, bytes, bytes.size)
        }

    /** Check both flush and close. Either can fail after [write] reports success. */
    private fun writeAndClose(
        file: CPointer<FILE>,
        path: String,
        write: () -> Result<Unit, LoadoutError.FileSystemError>,
    ): Result<Unit, LoadoutError.FileSystemError> {
        val result = write()
        val isFlushed = platformFlush(file)
        val isClosed = fclose(file) == 0

        return if (result is Result.Success && !(isFlushed && isClosed)) incompleteWrite(path) else result
    }

    private fun writeBytes(
        file: CPointer<FILE>,
        path: String,
        bytes: ByteArray,
        byteCount: Int,
    ): Result<Unit, LoadoutError.FileSystemError> {
        if (byteCount == 0) return Result.Success(Unit)

        val bytesWritten =
            bytes.usePinned { pinned -> fwrite(pinned.addressOf(0), 1u, byteCount.toULong(), file) }

        return if (bytesWritten == byteCount.toULong()) Result.Success(Unit) else incompleteWrite(path)
    }

    private fun incompleteWrite(path: String): Result.Error<LoadoutError.FileSystemError> =
        Result.Error(LoadoutError.FileSystemError("Failed to write complete file: $path"))

    private fun copyBytes(
        source: CPointer<FILE>,
        sourcePath: String,
        destination: CPointer<FILE>,
        destinationPath: String,
    ): Result<Unit, LoadoutError.FileSystemError> {
        val buffer = ByteArray(COPY_BUFFER_BYTES)

        while (true) {
            when (val bytesRead = readBytes(source, sourcePath, buffer, offset = 0)) {
                is Result.Error -> return bytesRead
                is Result.Success -> {
                    if (bytesRead.value == 0) return Result.Success(Unit)

                    val writeResult = writeBytes(destination, destinationPath, buffer, bytesRead.value)
                    if (writeResult is Result.Error) return writeResult
                }
            }
        }
    }

    /** Reads into [buffer] starting at [offset]. Returns the byte count, or 0 at end of file. */
    private fun readBytes(
        file: CPointer<FILE>,
        path: String,
        buffer: ByteArray,
        offset: Int,
    ): Result<Int, LoadoutError.FileSystemError> {
        val bytesRead =
            buffer.usePinned { pinned ->
                fread(pinned.addressOf(offset), 1u, (buffer.size - offset).toULong(), file).toInt()
            }

        return if (bytesRead == 0 && ferror(file) != 0) {
            Result.Error(LoadoutError.FileSystemError("Error reading file: $path"))
        } else {
            Result.Success(bytesRead)
        }
    }

    private fun isDirectory(path: String): Boolean = fileType(path) == S_IFDIR.toUInt()

    private fun fileType(path: String): UInt? {
        memScoped {
            val statBuf = alloc<stat>()
            val result = stat(path, statBuf.ptr)
            if (result != 0) {
                return null
            }

            // Allowing this opt-in since this is still what we would want even across differing platform implementations.
            @OptIn(UnsafeNumber::class)
            return statBuf.st_mode.toUInt() and S_IFMT.toUInt()
        }
    }
}

/** Keep the temporary file on the same filesystem as [path] so we can rename it. */
private fun temporarySiblingOf(path: String): String {
    val fileNameStart = path.lastIndexOfAny(charArrayOf('/', '\\')) + 1
    val randomSuffix = Random.nextLong().toULong().toString(radix = 16).padStart(length = 16, padChar = '0')

    return "${path.substring(0, fileNameStart)}.${path.substring(fileNameStart)}.loadout-$randomSuffix.tmp"
}

private const val READ_BUFFER_BYTES = 8_192
private const val COPY_BUFFER_BYTES = 8_192
