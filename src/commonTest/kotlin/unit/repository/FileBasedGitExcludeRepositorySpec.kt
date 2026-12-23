@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.repository

import data.filesystem.FileLock
import data.repository.FileBasedGitExcludeRepository
import domain.entity.GitExcludeFileUpdate
import domain.entity.GitExcludeSections
import domain.entity.GitRepositoryLayout
import domain.entity.GitWorktree
import domain.entity.RepositoryExcludeSection
import domain.entity.RepositoryMode
import domain.entity.WorktreeExcludeSection
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import unit.support.FileOperation
import unit.support.InMemoryFileRepository

private const val EXCLUDE_PATH = ".git/info/exclude"
private const val MAIN_SECTION =
    "# >>> loadout (worktree: main) - managed by Loadout, do not edit\n" +
        "/CLAUDE.md\n" +
        "# <<< loadout (worktree: main)\n"
private const val UPDATED_MAIN_SECTION =
    "# >>> loadout (worktree: main) - managed by Loadout, do not edit\n" +
        "/AGENTS.md\n" +
        "# <<< loadout (worktree: main)\n"
private const val FEATURE_SECTION =
    "# >>> loadout (worktree: worktrees/feature) - managed by Loadout, do not edit\n" +
        "/GEMINI.md\n" +
        "# <<< loadout (worktree: worktrees/feature)\n"
private const val REPOSITORY_SECTION =
    "# >>> loadout (repository: shared mode) - managed by Loadout, do not edit\n" +
        "/.loadout.local.json\n" +
        "# <<< loadout (repository: shared mode)\n"

private val mainWorktree = GitRepositoryLayout.MainWorktree(commonDirectory = ".git", excludeFilePath = EXCLUDE_PATH)
private val claimedAgentsFile =
    WorktreeExcludeSection(outputFilePatterns = listOf("/AGENTS.md"), fragmentsDirectoryPatterns = emptyList())
private val noSections = GitExcludeSections(RepositoryExcludeSection.Absent, emptyMap())

private class AvailableFileLock(private val onAcquired: () -> Unit = {}) : FileLock {
    override fun <T> whileHolding(
        path: String,
        block: () -> Result<T, LoadoutError>,
    ): Result<T, LoadoutError> {
        onAcquired()
        return block()
    }
}

private object UnavailableFileLock : FileLock {
    override fun <T> whileHolding(
        path: String,
        block: () -> Result<T, LoadoutError>,
    ): Result<T, LoadoutError> = Result.Error(LoadoutError.FileSystemError("Locked: $path"))
}

private fun InMemoryFileRepository.updateSections(
    fileLock: FileLock = AvailableFileLock(),
    transform: (GitExcludeSections) -> GitExcludeSections,
): Result<GitExcludeFileUpdate, LoadoutError> =
    FileBasedGitExcludeRepository(this, this, fileLock).updateSections(mainWorktree, transform)

private fun GitExcludeSections.claimingAgentsForMain(): GitExcludeSections =
    copy(worktreeSections = worktreeSections + (GitWorktree.Main to claimedAgentsFile))

class FileBasedGitExcludeRepositorySpec : BehaviorSpec({
    Given("user lines with CRLF line endings and blank lines around every section") {
        val leadingLines = "\n\n# Personal\r\n*.local\r\n\n\n"
        val middleLines = "\r\n\n  indented/  \n"
        val trailingLines = "\n\nlast without a line ending\r\n\n"

        fun files() =
            InMemoryFileRepository(
                mapOf(EXCLUDE_PATH to leadingLines + MAIN_SECTION + middleLines + REPOSITORY_SECTION + trailingLines)
            )

        When("the main worktree's section changes") {
            val files = files()
            files.updateSections(transform = GitExcludeSections::claimingAgentsForMain)

            Then("it changes only that section") {
                files.readFile(EXCLUDE_PATH) shouldBe
                    Result.Success(
                        leadingLines + UPDATED_MAIN_SECTION + middleLines + REPOSITORY_SECTION + trailingLines
                    )
            }
        }

        When("every section is dropped") {
            val files = files()
            files.updateSections { noSections }

            Then("it leaves only the user lines") {
                files.readFile(EXCLUDE_PATH) shouldBe Result.Success(leadingLines + middleLines + trailingLines)
            }
        }
    }

    Given("a user line without a line ending") {
        val files = InMemoryFileRepository(mapOf(EXCLUDE_PATH to "*.local"))

        When("a section is added") {
            files.updateSections(transform = GitExcludeSections::claimingAgentsForMain)

            Then("it starts the section on its own line") {
                files.readFile(EXCLUDE_PATH) shouldBe Result.Success("*.local\n$UPDATED_MAIN_SECTION")
            }
        }
    }

    Given("a section whose lines end with CRLF") {
        val files = InMemoryFileRepository(mapOf(EXCLUDE_PATH to MAIN_SECTION.replace("\n", "\r\n")))

        When("the sections are read") {
            var readSections = noSections
            files.updateSections { sections -> sections.also { readSections = it } }

            Then("it reads the pattern without the line ending") {
                readSections.worktreeSections shouldBe
                    mapOf(
                        GitWorktree.Main to
                            WorktreeExcludeSection(
                                outputFilePatterns = listOf("/CLAUDE.md"),
                                fragmentsDirectoryPatterns = emptyList(),
                            )
                    )
            }
        }
    }

    Given("a worktree section that lists two fragments directories") {
        val files =
            InMemoryFileRepository(
                mapOf(EXCLUDE_PATH to MAIN_SECTION.replace("/CLAUDE.md\n", "/CLAUDE.md\n/fragments/\n/guidance/\n"))
            )

        When("the sections are read") {
            var readSections = noSections
            val result = files.updateSections { sections -> sections.also { readSections = it } }

            Then("it reads the fragments directories apart from the output files") {
                readSections.worktreeSections shouldBe
                    mapOf(
                        GitWorktree.Main to
                            WorktreeExcludeSection(
                                outputFilePatterns = listOf("/CLAUDE.md"),
                                fragmentsDirectoryPatterns = listOf("/fragments/", "/guidance/"),
                            )
                    )
            }

            Then("it reports the file as unchanged") {
                result shouldBe Result.Success(GitExcludeFileUpdate.Unchanged(EXCLUDE_PATH))
            }
        }
    }

    Given("a user line that is not valid UTF-8") {
        val content = "caf".encodeToByteArray() + 0xE9.toByte() + '\n'.code.toByte()
        val files = InMemoryFileRepository().apply { writeBytes(EXCLUDE_PATH, content) }

        When("a section is added") {
            val result = files.updateSections(transform = GitExcludeSections::claimingAgentsForMain)

            Then("it names the file") {
                result shouldBe Result.Error(LoadoutError.InvalidUtf8(EXCLUDE_PATH))
            }

            Then("it leaves every byte unchanged") {
                files.readFileBytes(EXCLUDE_PATH).map(ByteArray::toList) shouldBe Result.Success(content.toList())
            }
        }
    }

    Given("another process holds the lock") {
        val fileLock = UnavailableFileLock

        fun files() = InMemoryFileRepository(mapOf(EXCLUDE_PATH to MAIN_SECTION))

        When("the sections stay the same") {
            val result = files().updateSections(fileLock) { sections -> sections }

            Then("it reports the unchanged file without waiting for the lock") {
                result shouldBe Result.Success(GitExcludeFileUpdate.Unchanged(EXCLUDE_PATH))
            }
        }

        When("the main worktree's section changes") {
            val files = files()
            val result = files.updateSections(fileLock, GitExcludeSections::claimingAgentsForMain)

            Then("it reports the lock in .git/info") {
                result shouldBe Result.Error(LoadoutError.FileSystemError("Locked: .git/info/loadout.lock"))
            }

            Then("it leaves the file unchanged") {
                files.readFile(EXCLUDE_PATH) shouldBe Result.Success(MAIN_SECTION)
            }
        }
    }

    Given("another worktree adds its section while this one waits for the lock") {
        val files = InMemoryFileRepository(mapOf(EXCLUDE_PATH to MAIN_SECTION))
        val fileLock = AvailableFileLock { files.writeFile(EXCLUDE_PATH, MAIN_SECTION + FEATURE_SECTION) }

        When("the main worktree's section changes") {
            files.updateSections(fileLock, GitExcludeSections::claimingAgentsForMain)

            Then("it keeps the other worktree's section") {
                files.readFile(EXCLUDE_PATH) shouldBe Result.Success(UPDATED_MAIN_SECTION + FEATURE_SECTION)
            }
        }
    }

    Given("a git directory on a Windows drive whose root cannot be created as a directory") {
        val linkedWorktree =
            GitRepositoryLayout.LinkedWorktree(
                commonDirectory = "C:/repo/.git",
                excludeFilePath = "C:/repo/.git/info/exclude",
                worktree = GitWorktree.Linked("feature"),
            )
        val files =
            InMemoryFileRepository(mapOf("C:/repo/.git/HEAD" to "ref: refs/heads/main\n"))
                .apply { failOn(FileOperation.CreateDirectory, "C:") }

        When("a section is added") {
            val result =
                FileBasedGitExcludeRepository(files, files, AvailableFileLock())
                    .updateSections(linkedWorktree, GitExcludeSections::claimingAgentsForMain)

            Then("it updates the exclude file") {
                result shouldBe Result.Success(GitExcludeFileUpdate.Updated("C:/repo/.git/info/exclude"))
            }
        }
    }

    Given("a section that is not closed") {
        val content = "*.local\n" + MAIN_SECTION.substringBefore("# <<<")
        val files = InMemoryFileRepository(mapOf(EXCLUDE_PATH to content))

        When("a section is added") {
            val result = files.updateSections(transform = GitExcludeSections::claimingAgentsForMain)

            Then("it names the malformed section") {
                result shouldBe
                    Result.Error(
                        LoadoutError.MalformedGitExcludeSections(
                            path = EXCLUDE_PATH,
                            problem = "section 'worktree: main' is not closed",
                        )
                    )
            }
        }
    }

    Given("a shared repository section") {
        val files = InMemoryFileRepository(mapOf(EXCLUDE_PATH to REPOSITORY_SECTION))

        When("the repository changes to local mode") {
            files.updateSections { sections ->
                sections.copy(
                    repositorySection = RepositoryExcludeSection.Present(RepositoryMode.Local, listOf("/.loadouts/"))
                )
            }

            Then("it replaces the shared section") {
                files.readFile(EXCLUDE_PATH) shouldBe
                    Result.Success(
                        "# >>> loadout (repository: local mode) - managed by Loadout, do not edit\n" +
                            "/.loadouts/\n" +
                            "# <<< loadout (repository: local mode)\n"
                    )
            }
        }
    }
})
