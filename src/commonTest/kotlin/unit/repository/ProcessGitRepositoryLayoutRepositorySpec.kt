@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.repository

import data.git.GitCommandResult
import data.git.GitCommandRunner
import data.repository.ProcessGitRepositoryLayoutRepository
import domain.entity.GitRepositoryLayout
import domain.entity.GitWorktree
import domain.entity.PathEntry
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.FileQueryRepository
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import unit.support.InMemoryFileRepository

private const val GITDIR_PATH = ".git/worktrees/feature/gitdir"
private const val WORKTREE_GIT_ENTRY = "/worktrees/feature/.git"

private val mainWorktree =
    GitRepositoryLayout.MainWorktree(commonDirectory = ".git", excludeFilePath = ".git/info/exclude")

private object UnusedGitCommandRunner : GitCommandRunner {
    override fun run(
        arguments: List<String>,
        workingDirectory: String,
    ): GitCommandResult = GitCommandResult.NotStarted("not needed")
}

private class RestrictedFileRepository(
    private val files: FileQueryRepository,
    private val restrictedPath: String,
) : FileQueryRepository by files {
    override fun entryAt(path: String): Result<PathEntry, LoadoutError> =
        if (path == restrictedPath) {
            Result.Error(LoadoutError.FileSystemError("Cannot access path: $path"))
        } else {
            files.entryAt(path)
        }
}

private fun FileQueryRepository.reportsFeatureWorktreeAsLive(): Boolean =
    ProcessGitRepositoryLayoutRepository(UnusedGitCommandRunner, this)
        .isWorktreeLive(mainWorktree, GitWorktree.Linked("feature"))

class ProcessGitRepositoryLayoutRepositorySpec : BehaviorSpec({
    Given("a linked worktree whose directory is missing") {
        val files = InMemoryFileRepository(mapOf(GITDIR_PATH to "$WORKTREE_GIT_ENTRY\n"))

        When("its liveness is checked") {
            val isLive = files.reportsFeatureWorktreeAsLive()

            Then("it is not live") {
                isLive shouldBe false
            }
        }
    }

    Given("a linked worktree whose directory cannot be examined") {
        val files =
            RestrictedFileRepository(
                InMemoryFileRepository(mapOf(GITDIR_PATH to "$WORKTREE_GIT_ENTRY\n")),
                restrictedPath = WORKTREE_GIT_ENTRY,
            )

        When("its liveness is checked") {
            val isLive = files.reportsFeatureWorktreeAsLive()

            Then("it is live") {
                isLive shouldBe true
            }
        }
    }

    Given("a linked worktree whose recorded path is not valid UTF-8") {
        val files =
            InMemoryFileRepository().apply {
                writeBytes(GITDIR_PATH, "/worktrees/caf".encodeToByteArray() + 0xE9.toByte())
            }

        When("its liveness is checked") {
            val isLive = files.reportsFeatureWorktreeAsLive()

            Then("it is live") {
                isLive shouldBe true
            }
        }
    }

    Given("a linked worktree without a recorded path") {
        val files = InMemoryFileRepository(mapOf(".git/worktrees/feature/HEAD" to "ref: refs/heads/feature\n"))

        When("its liveness is checked") {
            val isLive = files.reportsFeatureWorktreeAsLive()

            Then("it is not live") {
                isLive shouldBe false
            }
        }
    }
})
