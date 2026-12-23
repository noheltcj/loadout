@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.support

import domain.entity.PathEntry
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf

private const val FIRST_PATH = "docs/AGENTS.md"
private const val SECOND_PATH = "docs/CLAUDE.md"

class InMemoryFileRepositorySpec : BehaviorSpec({
    fun seededRepository() = InMemoryFileRepository(mapOf(FIRST_PATH to "first", SECOND_PATH to "second"))

    Given("an in-memory repository whose deletion of one file fails") {
        fun repository() = seededRepository().apply { failOn(FileOperation.Delete, FIRST_PATH) }

        When("that file is deleted") {
            val repository = repository()
            val result = repository.deleteFile(FIRST_PATH)

            Then("it reports the injected failure") {
                result shouldBe Result.Error(LoadoutError.FileSystemError("Delete failed: $FIRST_PATH"))
            }

            Then("it keeps the file") {
                repository.readFile(FIRST_PATH) shouldBe Result.Success("first")
            }
        }

        When("another file is deleted") {
            val repository = repository()
            repository.deleteFile(SECOND_PATH)

            Then("it lists only the remaining file") {
                repository.listFiles("docs") shouldBe Result.Success(listOf(FIRST_PATH))
            }
        }
    }

    Given("an in-memory repository whose second replacement of one file fails") {
        val repository =
            seededRepository().apply { failOn(FileOperation.Replace, FIRST_PATH, successfulAttempts = 1) }

        When("that file is replaced twice") {
            repository.replaceFile(FIRST_PATH, "replaced once")
            val result = repository.replaceFile(FIRST_PATH, "replaced twice")

            Then("it reports the injected failure") {
                result shouldBe Result.Error(LoadoutError.FileSystemError("Replace failed: $FIRST_PATH"))
            }

            Then("it keeps the content of the first replacement") {
                repository.readFile(FIRST_PATH) shouldBe Result.Success("replaced once")
            }
        }
    }

    Given("an in-memory repository whose file is a symbolic link") {
        val repository = seededRepository().apply { addSymbolicLink(FIRST_PATH) }

        When("the link is replaced") {
            repository.replaceFile(FIRST_PATH, "replaced")

            Then("a regular file takes its place") {
                repository.entryAt(FIRST_PATH) shouldBe Result.Success(PathEntry.RegularFile)
            }
        }
    }

    Given("an in-memory repository that contains a file") {
        When("a directory is created at the path of the file") {
            val result = seededRepository().createDirectory(FIRST_PATH)

            Then("it fails") {
                result.shouldBeInstanceOf<Result.Error<LoadoutError.FileSystemError>>()
            }
        }
    }

    Given("an in-memory repository without a backups directory") {
        val backupPath = "backups/today/AGENTS.md"

        When("a file is copied into the missing directory") {
            val result = seededRepository().copyFile(FIRST_PATH, backupPath)

            Then("it fails") {
                result.shouldBeInstanceOf<Result.Error<LoadoutError.FileSystemError>>()
            }
        }

        Given("the backups directory has been created") {
            fun repository() = seededRepository().apply { createDirectories("backups/today") }

            When("a file is copied into the directory") {
                val repository = repository()
                repository.copyFile(FIRST_PATH, backupPath)

                Then("the copy has the content of the source") {
                    repository.readFile(backupPath) shouldBe Result.Success("first")
                }
            }

            When("a file is written to the path of the directory") {
                val result = repository().writeFile("backups/today", "content")

                Then("it fails") {
                    result.shouldBeInstanceOf<Result.Error<LoadoutError.FileSystemError>>()
                }
            }
        }
    }
})
