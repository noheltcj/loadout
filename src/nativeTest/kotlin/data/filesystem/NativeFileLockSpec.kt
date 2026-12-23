@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package data.filesystem

import data.platform.FileLockAttempt
import data.platform.platformTryLock
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import e2e.platform.createTemporaryDirectory
import e2e.platform.deleteRecursively
import e2e.support.action
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlin.native.concurrent.ObsoleteWorkersApi
import kotlin.native.concurrent.Worker

private const val HALF_A_SECOND_IN_MICROSECONDS = 500_000L

@OptIn(ObsoleteWorkersApi::class)
class NativeFileLockSpec : BehaviorSpec({
    val directory = createTemporaryDirectory("loadout-file-lock")
    val fileLock = NativeFileLock()

    afterSpec {
        deleteRecursively(directory)
    }

    context("native file lock spec") {
        given("a lock that stays taken") {
            val lockPath = "$directory/taken.lock"
            val holder = platformTryLock(lockPath).shouldBeInstanceOf<FileLockAttempt.Acquired>()

            action("the lock is requested") {
                var blockRan = false
                val result =
                    fileLock.whileHolding(lockPath) {
                        blockRan = true
                        Result.Success(Unit)
                    }
                holder.release()

                then("it reports that another process is using the lock") {
                    result shouldBe Result.Error(LoadoutError.FileInUse(lockPath))
                }

                then("it does not run the block") {
                    blockRan shouldBe false
                }
            }
        }

        given("a lock that its holder releases after half a second") {
            val lockPath = "$directory/released.lock"
            val holder = platformTryLock(lockPath).shouldBeInstanceOf<FileLockAttempt.Acquired>()
            val worker = Worker.start()
            worker.executeAfter(HALF_A_SECOND_IN_MICROSECONDS) { holder.release() }

            action("the lock is requested") {
                val result = fileLock.whileHolding(lockPath) { Result.Success("ran") }
                worker.requestTermination().result

                then("it waits for the lock and runs the block") {
                    result shouldBe Result.Success("ran")
                }
            }
        }

        given("a block that failed while it held the lock") {
            val lockPath = "$directory/failed.lock"
            fileLock.whileHolding(lockPath) { Result.Error(LoadoutError.FileSystemError("The block failed")) }

            action("the lock is requested again") {
                val result = fileLock.whileHolding(lockPath) { Result.Success("ran") }

                then("it runs the block") {
                    result shouldBe Result.Success("ran")
                }
            }
        }

        given("a lock path in a directory that does not exist") {
            val lockPath = "$directory/missing/loadout.lock"

            action("the lock is requested") {
                val result = fileLock.whileHolding(lockPath) { Result.Success("ran") }

                then("it reports that it cannot lock the file") {
                    result shouldBe Result.Error(LoadoutError.FileSystemError("Cannot lock file: $lockPath"))
                }
            }
        }
    }
})
