package data.platform

/** Never waits. The operating system releases the lock when the process ends. */
internal expect fun platformTryLock(path: String): FileLockAttempt
