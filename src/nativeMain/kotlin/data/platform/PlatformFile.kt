package data.platform

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.FILE

/** Moves buffered writes out of the process and onto the disk. */
@OptIn(ExperimentalForeignApi::class)
internal expect fun platformFlush(file: CPointer<FILE>): Boolean

/**
 * Opens an empty file at [path] for writing. On POSIX, it takes the permissions of a regular file at [modelPath],
 * following links, and a new file is never more accessible than that. Windows ignores [modelPath], because a new file
 * takes its access rules from its directory.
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
