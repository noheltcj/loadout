@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package data.repository

import data.platform.platformCreateFileLike
import domain.entity.PathEntry
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import e2e.platform.createTemporaryDirectory
import e2e.platform.deleteRecursively
import e2e.platform.environmentOverlay
import e2e.platform.isExecutablePath
import e2e.platform.permissionsOf
import e2e.platform.runExternalProcess
import e2e.platform.setExecutable
import e2e.platform.withWorkingDirectoryAndEnvironment
import e2e.support.action
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.fclose
import kotlin.native.concurrent.ObsoleteWorkersApi
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker

// An em dash takes three bytes, so a run of them straddles every power-of-two read boundary.
private const val THREE_BYTE_CHARACTER = "\u2014"
private const val THREE_BYTE_CHARACTER_COUNT = 4_000
private const val CONTESTED_DIRECTORY_COUNT = 500

private data class CreateDirectoriesObservation(
    val result: Result<Unit, LoadoutError>,
    val existsAtAbsolutePath: Boolean,
    val existsUnderWorkingDirectory: Boolean,
)

private fun changeMode(
    mode: String,
    path: String,
) {
    check(runExternalProcess("/", listOf("chmod", mode, path)).exitCode == 0) { "Could not change the mode of $path" }
}

@OptIn(ExperimentalForeignApi::class, ObsoleteWorkersApi::class)
class NativeFileRepositorySmokeSpec : BehaviorSpec({
    val repository = NativeFileRepository()
    val workingDirectory = createTemporaryDirectory("loadout-native-working-directory")
    val targetRoot = createTemporaryDirectory("loadout-native-target")

    afterSpec {
        deleteRecursively(workingDirectory)
        deleteRecursively(targetRoot)
    }

    context("native file repository smoke spec") {
        given("an absolute directory path whose parents do not exist yet") {
            val absoluteDirectory = "$targetRoot/nested/deeper"

            action("createDirectories is run from an unrelated working directory") {
                val result =
                    withWorkingDirectoryAndEnvironment(workingDirectory, environmentOverlay()) {
                        repository.createDirectories(absoluteDirectory)
                    }
                val observation =
                    CreateDirectoriesObservation(
                        result = result,
                        existsAtAbsolutePath = repository.fileExists(absoluteDirectory),
                        existsUnderWorkingDirectory =
                        repository.fileExists("$workingDirectory/${absoluteDirectory.removePrefix("/")}"),
                    )

                then("it succeeds") {
                    observation.result.shouldBeInstanceOf<Result.Success<Unit>>()
                }

                then("it creates the directory at the absolute path") {
                    observation.existsAtAbsolutePath shouldBe true
                }

                then("it creates nothing under the working directory") {
                    observation.existsUnderWorkingDirectory shouldBe false
                }
            }
        }

        given("a path whose bytes cannot be read because it is a directory") {
            val destinationPath = "$targetRoot/copy-of-directory.md"

            action("readFileBytes is run") {
                val readResult = repository.readFileBytes(targetRoot)

                then("it returns an error") {
                    readResult.shouldBeInstanceOf<Result.Error<LoadoutError>>()
                }
            }

            action("readFileBytes is run with a byte limit") {
                val readResult = repository.readFileBytes(targetRoot, byteLimit = 16)

                then("it returns an error") {
                    readResult.shouldBeInstanceOf<Result.Error<LoadoutError>>()
                }
            }

            action("copyFile is run") {
                val copyResult = repository.copyFile(targetRoot, destinationPath)

                then("it returns an error") {
                    copyResult.shouldBeInstanceOf<Result.Error<LoadoutError>>()
                }

                then("it leaves no file at the destination") {
                    repository.entryAt(destinationPath) shouldBe Result.Success(PathEntry.Absent)
                }
            }
        }

        given("a file that only its owner can read") {
            val privatePath = "$targetRoot/private.md"
            val copyPath = "$targetRoot/private.md.backup"
            check(repository.writeFile(privatePath, "private") is Result.Success) { "Could not seed $privatePath" }
            changeMode("600", privatePath)

            action("copyFile is run") {
                repository.copyFile(privatePath, copyPath)

                then("it copies the content") {
                    repository.readFile(copyPath) shouldBe Result.Success("private")
                }

                then("it keeps the copy private") {
                    permissionsOf(copyPath) shouldBe "-rw-------"
                }
            }

            action("a file is created with it as the model") {
                val newPath = "$targetRoot/private-new.md"
                val file = checkNotNull(platformCreateFileLike(modelPath = privatePath, path = newPath))
                val permissionsBeforeWriting = permissionsOf(newPath)
                fclose(file)

                then("it is private before anything is written") {
                    permissionsBeforeWriting shouldBe "-rw-------"
                }
            }

            action("replaceFile is run") {
                repository.replaceFile(privatePath, "replacement")

                then("it keeps the file private") {
                    permissionsOf(privatePath) shouldBe "-rw-------"
                }
            }

            given("a symbolic link to it") {
                val linkPath = "$targetRoot/private-link.md"
                val linkCopyPath = "$targetRoot/private-link.md.backup"
                check(runExternalProcess(targetRoot, listOf("ln", "-s", privatePath, linkPath)).exitCode == 0) {
                    "Could not link $linkPath"
                }

                action("copyFile is run on the link") {
                    repository.copyFile(linkPath, linkCopyPath)

                    then("it keeps the copy private") {
                        permissionsOf(linkCopyPath) shouldBe "-rw-------"
                    }
                }
            }
        }

        given("a file that every user can write") {
            val sharedPath = "$targetRoot/shared.md"
            check(repository.writeFile(sharedPath, "shared") is Result.Success) { "Could not seed $sharedPath" }
            changeMode("666", sharedPath)

            action("replaceFile is run") {
                repository.replaceFile(sharedPath, "replacement")

                then("it keeps the file writable by every user") {
                    permissionsOf(sharedPath) shouldBe "-rw-rw-rw-"
                }
            }
        }

        given("a file in a read-only directory") {
            val directory = "$targetRoot/read-only"
            val filePath = "$directory/AGENTS.md"
            check(repository.createDirectory(directory) is Result.Success) { "Could not create $directory" }
            check(repository.writeFile(filePath, "original") is Result.Success) { "Could not seed $filePath" }
            changeMode("555", directory)

            action("replaceFile is run") {
                val result = repository.replaceFile(filePath, "replacement")
                changeMode("755", directory)

                then("it names the directory it could not write to") {
                    result shouldBe
                        Result.Error(
                            LoadoutError.FileSystemError(
                                "Cannot write file: $filePath (cannot create a temporary file in $directory)"
                            )
                        )
                }

                then("it leaves the file unchanged") {
                    repository.readFile(filePath) shouldBe Result.Success("original")
                }
            }
        }

        given("a symbolic link to a file") {
            val directory = "$targetRoot/linked"
            val targetPath = "$directory/target.md"
            val linkPath = "$directory/link.md"
            check(repository.createDirectory(directory) is Result.Success) { "Could not create $directory" }
            check(repository.writeFile(targetPath, "target") is Result.Success) { "Could not seed $targetPath" }
            check(runExternalProcess(targetRoot, listOf("ln", "-s", targetPath, linkPath)).exitCode == 0) {
                "Could not link $linkPath"
            }

            action("replaceFile is run on the link") {
                repository.replaceFile(linkPath, "replacement")

                then("it leaves the target unchanged") {
                    repository.readFile(targetPath) shouldBe Result.Success("target")
                }

                then("it puts a regular file in place of the link") {
                    repository.entryAt(linkPath) shouldBe Result.Success(PathEntry.RegularFile)
                }

                then("it writes the new content") {
                    repository.readFile(linkPath) shouldBe Result.Success("replacement")
                }
            }
        }

        given("an executable file") {
            val executablePath = "$targetRoot/launcher"
            check(repository.writeFile(executablePath, "original") is Result.Success) { "Could not seed the launcher" }
            setExecutable(executablePath)

            action("replaceFile is run") {
                repository.replaceFile(executablePath, "replacement")

                then("it keeps the file executable") {
                    isExecutablePath(executablePath) shouldBe true
                }
            }

            action("replaceFile is run with empty content") {
                repository.replaceFile(executablePath, "")

                then("it empties the file") {
                    repository.readFile(executablePath) shouldBe Result.Success("")
                }
            }
        }

        given("a directory that holds only a subdirectory") {
            val directory = "$targetRoot/occupied"
            val occupiedPath = "$directory/AGENTS.md"
            check(repository.createDirectories(occupiedPath) is Result.Success) { "Could not create $occupiedPath" }

            action("replaceFile is run on the subdirectory") {
                val result = repository.replaceFile(occupiedPath, "replacement")

                then("it returns an error") {
                    result.shouldBeInstanceOf<Result.Error<LoadoutError>>()
                }

                then("it leaves no other file behind") {
                    repository.listFiles(directory) shouldBe Result.Success(emptyList())
                }
            }
        }

        given("a regular file") {
            val filePath = "$targetRoot/not-a-directory"
            check(repository.writeFile(filePath, "content") is Result.Success) { "Could not seed $filePath" }

            action("createDirectory is run on its path") {
                val result = repository.createDirectory(filePath)

                then("it returns an error") {
                    result.shouldBeInstanceOf<Result.Error<LoadoutError>>()
                }
            }
        }

        given("directories that do not exist yet") {
            val directories = List(CONTESTED_DIRECTORY_COUNT) { index -> "$targetRoot/contested-$index" }

            action("two callers create the same directories at the same time") {
                val workers = List(2) { Worker.start() }
                val failures =
                    workers
                        .map { worker ->
                            worker.execute(TransferMode.SAFE, { directories }) { paths ->
                                paths.map { path -> NativeFileRepository().createDirectory(path) }
                            }
                        }.flatMap { creation -> creation.result.filterIsInstance<Result.Error<LoadoutError>>() }
                workers.forEach { worker -> worker.requestTermination().result }

                then("it succeeds for both callers") {
                    failures.shouldBeEmpty()
                }
            }
        }

        given("a UTF-8 file of three-byte characters longer than one read") {
            val filePath = "$targetRoot/three-byte-characters.md"
            val content = THREE_BYTE_CHARACTER.repeat(THREE_BYTE_CHARACTER_COUNT)
            check(repository.writeFile(filePath, content) is Result.Success) { "Could not seed $filePath" }

            action("readFile is run") {
                val readResult = repository.readFile(filePath)

                then("it returns the content unchanged") {
                    readResult shouldBe Result.Success(content)
                }
            }
        }
    }
})
