package data.filesystem

import data.platform.FileLockAttempt
import data.platform.platformTryLock
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import platform.posix.usleep
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

private val WAIT_LIMIT = 2.seconds
private const val RETRY_INTERVAL_MICROSECONDS = 50_000u

/** Leaves the lock file in place, because deleting it would let two processes lock different files at one path. */
class NativeFileLock : FileLock {
    override fun <T> whileHolding(
        path: String,
        block: () -> Result<T, LoadoutError>,
    ): Result<T, LoadoutError> =
        when (val attempt = waitForLock(path)) {
            is FileLockAttempt.Acquired ->
                try {
                    block()
                } finally {
                    attempt.release()
                }

            FileLockAttempt.HeldElsewhere -> Result.Error(LoadoutError.FileInUse(path))
            FileLockAttempt.Failed -> Result.Error(LoadoutError.FileSystemError("Cannot lock file: $path"))
        }

    private fun waitForLock(path: String): FileLockAttempt {
        val startedAt = TimeSource.Monotonic.markNow()
        var attempt = platformTryLock(path)
        while (attempt == FileLockAttempt.HeldElsewhere && startedAt.elapsedNow() < WAIT_LIMIT) {
            usleep(RETRY_INTERVAL_MICROSECONDS)
            attempt = platformTryLock(path)
        }
        return attempt
    }
}
