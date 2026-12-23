package data.platform

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.FILE
import platform.posix._commit
import platform.posix._fileno
import platform.posix.fflush
import platform.posix.fopen
import platform.windows.MOVEFILE_REPLACE_EXISTING
import platform.windows.MOVEFILE_WRITE_THROUGH
import platform.windows.MoveFileExW

@OptIn(ExperimentalForeignApi::class)
internal actual fun platformFlush(file: CPointer<FILE>): Boolean = fflush(file) == 0 && _commit(_fileno(file)) == 0

@OptIn(ExperimentalForeignApi::class)
internal actual fun platformCreateFileLike(
    modelPath: String,
    path: String,
): CPointer<FILE>? = fopen(path, "wb")

@OptIn(ExperimentalForeignApi::class)
internal actual fun platformReplaceFile(
    replacementPath: String,
    path: String,
): Boolean =
    MoveFileExW(
        lpExistingFileName = replacementPath,
        lpNewFileName = path,
        dwFlags = (MOVEFILE_REPLACE_EXISTING or MOVEFILE_WRITE_THROUGH).toUInt(),
    ) != 0
