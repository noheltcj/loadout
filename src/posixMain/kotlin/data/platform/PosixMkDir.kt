package data.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.convert
import platform.posix.S_IRGRP
import platform.posix.S_IROTH
import platform.posix.S_IRWXU
import platform.posix.S_IXGRP
import platform.posix.S_IXOTH
import platform.posix.chmod
import platform.posix.mkdir

private const val EXECUTABLE_MODE = S_IRWXU or S_IRGRP or S_IXGRP or S_IROTH or S_IXOTH

@OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)
internal actual fun platformMkdir(path: String): Int = mkdir(path, EXECUTABLE_MODE.convert())

@OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)
internal actual fun platformMakeExecutable(path: String): Int = chmod(path, EXECUTABLE_MODE.convert())
