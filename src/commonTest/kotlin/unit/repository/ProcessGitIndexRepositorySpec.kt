@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.repository

import data.git.GitCommandResult
import data.git.GitCommandRunner
import data.repository.ProcessGitIndexRepository
import domain.entity.GitTracking
import domain.entity.packaging.Result
import domain.policy.OutputFilePath
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import unit.support.InMemoryFileRepository

private class ListingGitCommandRunner(private val indexEntries: List<String>) : GitCommandRunner {
    override fun run(
        arguments: List<String>,
        workingDirectory: String,
    ): GitCommandResult =
        GitCommandResult.Exited(
            status = 0,
            standardOutput = indexEntries.joinToString("") { entry -> "$entry\u0000" },
            standardError = "",
        )
}

private fun repositoryTracking(vararg indexEntries: String): ProcessGitIndexRepository =
    ProcessGitIndexRepository(
        gitCommandRunner = ListingGitCommandRunner(indexEntries.toList()),
        fileQueryRepository = InMemoryFileRepository(mapOf(".git/HEAD" to "ref: refs/heads/main")),
    )

class ProcessGitIndexRepositorySpec : BehaviorSpec({
    Given("Git tracks a file beneath notes.md") {
        val repository = repositoryTracking("notes.md/first.md")
        val path = OutputFilePath("notes.md")

        When("tracking is looked up for notes.md") {
            val tracking = repository.findTracking(setOf(path))

            Then("it reports notes.md as tracked") {
                tracking shouldBe Result.Success(GitTracking.InsideRepository(mapOf(path to "notes.md")))
            }
        }
    }

    Given("Git tracks both AGENTS.md and agents.md") {
        val repository = repositoryTracking("AGENTS.md", "agents.md")
        val path = OutputFilePath("agents.md")

        When("tracking is looked up for agents.md") {
            val tracking = repository.findTracking(setOf(path))

            Then("it reports the exact spelling") {
                tracking shouldBe Result.Success(GitTracking.InsideRepository(mapOf(path to "agents.md")))
            }
        }
    }

    Given("Git tracks a file whose name starts with another file's name") {
        val repository = repositoryTracking("docs/AGENTS.md.bak.md")
        val shorterPath = OutputFilePath("docs/AGENTS.md")
        val trackedPath = OutputFilePath("docs/AGENTS.md.bak.md")

        When("tracking is looked up for both files") {
            val tracking = repository.findTracking(setOf(shorterPath, trackedPath))

            Then("it reports only the file that Git tracks") {
                tracking shouldBe
                    Result.Success(GitTracking.InsideRepository(mapOf(trackedPath to trackedPath.value)))
            }
        }
    }
})
