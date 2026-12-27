@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package data.platform

import e2e.platform.createTemporaryDirectory
import e2e.platform.deleteRecursively
import e2e.platform.permissionsOf
import e2e.platform.runExternalProcess
import e2e.support.action
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.convert
import platform.posix.umask

private const val OWNER_ONLY_UMASK = 63u

private fun givenReadOnlyFile(path: String) {
    val result = runExternalProcess("/", listOf("sh", "-c", ": > \"$1\" && chmod 444 \"$1\"", "sh", path))
    check(result.exitCode == 0) { "Could not create the read-only file $path: $result" }
}

private fun givenLinkToPrivateFile(
    linkPath: String,
    privatePath: String,
) {
    val command = ": > \"$1\" && chmod 600 \"$1\" && ln -s \"$1\" \"$2\""
    val result = runExternalProcess("/", listOf("sh", "-c", command, "sh", privatePath, linkPath))
    check(result.exitCode == 0) { "Could not link $linkPath to the private file $privatePath: $result" }
}

@OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)
class PosixFileLockSpec : BehaviorSpec({
    val directory = createTemporaryDirectory("loadout-posix-file-lock")

    afterSpec {
        deleteRecursively(directory)
    }

    context("posix file lock spec") {
        given("a umask that hides new files from other users") {
            val lockPath = "$directory/umask.lock"
            val previousUmask = umask(OWNER_ONLY_UMASK.convert())

            action("the lock file is created") {
                platformTryLock(lockPath).shouldBeInstanceOf<FileLockAttempt.Acquired>().release()
                umask(previousUmask)

                then("it lets other users lock the file") {
                    permissionsOf(lockPath) shouldBe "-rw-rw-r--"
                }
            }
        }

        given("a symbolic link at the lock path that leads to a private file") {
            val lockPath = "$directory/linked.lock"
            val privatePath = "$directory/private"
            givenLinkToPrivateFile(lockPath, privatePath)

            action("the lock is requested") {
                val attempt = platformTryLock(lockPath)

                then("it reports that the file cannot be locked") {
                    attempt shouldBe FileLockAttempt.Failed
                }

                then("it leaves the private file unreadable to other users") {
                    permissionsOf(privatePath) shouldBe "-rw-------"
                }
            }
        }

        given("a lock file that the user can only read") {
            val lockPath = "$directory/read-only.lock"
            givenReadOnlyFile(lockPath)

            action("the lock is requested") {
                val attempt = platformTryLock(lockPath)

                then("it acquires the lock") {
                    attempt.shouldBeInstanceOf<FileLockAttempt.Acquired>().release()
                }
            }
        }
    }
})
