package data.platform

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.FILE

/** Flushes buffered writes to disk. */
@OptIn(ExperimentalForeignApi::class)
internal expect fun platformFlush(file: CPointer<FILE>): Boolean

/**
 * Opens an empty file at [path] for writing. On POSIX, follow links at [modelPath] and use the regular
 * file's permissions as an upper bound. On Windows, the new file inherits permissions from its directory.
 */
@OptIn(ExperimentalForeignApi::class)
internal expect fun platformCreateFileLike(
    modelPath: String,
    path: String,
): CPointer<FILE>?

/** Moves [replacementPath] over [path] in one step. */
internal expect fun platformReplaceFile(
    replacementPath: String,
    path: String,
): Boolean
