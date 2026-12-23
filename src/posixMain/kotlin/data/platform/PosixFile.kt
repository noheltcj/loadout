package data.platform

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import platform.posix.FILE
import platform.posix.O_CREAT
import platform.posix.O_TRUNC
import platform.posix.O_WRONLY
import platform.posix.S_IFMT
import platform.posix.S_IFREG
import platform.posix.S_IRWXG
import platform.posix.S_IRWXO
import platform.posix.S_IRWXU
import platform.posix.close
import platform.posix.fchmod
import platform.posix.fdopen
import platform.posix.fflush
import platform.posix.fileno
import platform.posix.fopen
import platform.posix.fsync
import platform.posix.open
import platform.posix.rename
import platform.posix.stat
import platform.posix.unlink

private const val PERMISSION_BITS = S_IRWXU or S_IRWXG or S_IRWXO

@OptIn(ExperimentalForeignApi::class)
internal actual fun platformFlush(file: CPointer<FILE>): Boolean = fflush(file) == 0 && fsync(fileno(file)) == 0

@OptIn(ExperimentalForeignApi::class)
internal actual fun platformCreateFileLike(
    modelPath: String,
    path: String,
): CPointer<FILE>? {
    val permissions = regularFilePermissions(modelPath) ?: return fopen(path, "wb")
    val descriptor = open(path, O_WRONLY or O_CREAT or O_TRUNC, permissions)
    if (descriptor == -1) return null

    // The umask can withhold some of the requested permissions.
    val file = if (fchmod(descriptor, permissions.convert()) == 0) fdopen(descriptor, "wb") else null
    if (file == null) {
        close(descriptor)
        unlink(path)
    }
    return file
}

internal actual fun platformReplaceFile(
    replacementPath: String,
    path: String,
): Boolean = rename(replacementPath, path) == 0

@OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)
private fun regularFilePermissions(path: String): Int? =
    memScoped {
        val status = alloc<stat>()
        if (stat(path, status.ptr) != 0) return null

        val mode = status.st_mode.convert<Int>()
        if (mode and S_IFMT == S_IFREG) mode and PERMISSION_BITS else null
    }
