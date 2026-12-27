package data.platform

import domain.entity.PathEntry
import domain.policy.resolveDotSegments
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.posix.ENOENT
import platform.posix.ENOTDIR
import platform.posix.S_IFDIR
import platform.posix.S_IFLNK
import platform.posix.S_IFMT
import platform.posix.S_IFREG
import platform.posix.errno
import platform.posix.free
import platform.posix.lstat
import platform.posix.realpath
import platform.posix.stat

@OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)
internal actual fun platformPathEntry(path: String): PathEntry? =
    memScoped {
        val status = alloc<stat>()
        if (lstat(path, status.ptr) == 0) {
            when (status.st_mode.convert<UInt>() and S_IFMT.toUInt()) {
                S_IFREG.toUInt() -> PathEntry.RegularFile
                S_IFDIR.toUInt() -> PathEntry.Directory
                S_IFLNK.toUInt() -> PathEntry.SymbolicLink
                else -> PathEntry.Other
            }
        } else {
            PathEntry.Absent.takeIf { errno == ENOENT || errno == ENOTDIR }
        }
    }

@OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)
internal actual fun platformIsSameFile(
    firstPath: String,
    secondPath: String,
): Boolean =
    memScoped {
        val first = alloc<stat>()
        val second = alloc<stat>()
        stat(firstPath, first.ptr) == 0 &&
            stat(secondPath, second.ptr) == 0 &&
            first.st_dev == second.st_dev &&
            first.st_ino == second.st_ino
    }

@OptIn(ExperimentalForeignApi::class)
internal actual fun platformCanonicalPath(path: String): String? {
    val resolved = realpath(path, null) ?: return null
    return try {
        resolved.toKString()
    } finally {
        free(resolved)
    }
}

internal actual fun platformAbsolutePathOrNull(path: String): String? =
    if (path.startsWith('/')) "/" + resolveDotSegments(path, isAbsolute = true).joinToString("/") else null

internal actual fun platformForwardSlashPath(path: String): String = path
