package data.platform

import data.platform.filelock.loadout_try_lock
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.EWOULDBLOCK
import platform.posix.close

@OptIn(ExperimentalForeignApi::class)
internal actual fun platformTryLock(path: String): FileLockAttempt {
    val descriptor = loadout_try_lock(path)

    return when {
        descriptor >= 0 -> FileLockAttempt.Acquired { close(descriptor) }
        descriptor == -EWOULDBLOCK -> FileLockAttempt.HeldElsewhere
        else -> FileLockAttempt.Failed
    }
}
