package data.platform

import kotlinx.cinterop.ExperimentalForeignApi
import platform.windows.CloseHandle
import platform.windows.CreateFileW
import platform.windows.ERROR_SHARING_VIOLATION
import platform.windows.FILE_ATTRIBUTE_NORMAL
import platform.windows.GENERIC_READ
import platform.windows.GetLastError
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.OPEN_ALWAYS

/** An open handle that shares no access keeps every other process from opening the file. */
@OptIn(ExperimentalForeignApi::class)
internal actual fun platformTryLock(path: String): FileLockAttempt {
    val handle =
        CreateFileW(
            lpFileName = path,
            dwDesiredAccess = GENERIC_READ.toUInt(),
            dwShareMode = 0u,
            lpSecurityAttributes = null,
            dwCreationDisposition = OPEN_ALWAYS.toUInt(),
            dwFlagsAndAttributes = FILE_ATTRIBUTE_NORMAL.toUInt(),
            hTemplateFile = null,
        )

    return when {
        handle != INVALID_HANDLE_VALUE -> FileLockAttempt.Acquired { CloseHandle(handle) }
        GetLastError().toInt() == ERROR_SHARING_VIOLATION -> FileLockAttempt.HeldElsewhere
        else -> FileLockAttempt.Failed
    }
}
