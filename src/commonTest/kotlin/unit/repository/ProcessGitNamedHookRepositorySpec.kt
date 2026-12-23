@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.repository

import data.git.GitCommandResult
import data.git.GitCommandRunner
import data.repository.ProcessGitNamedHookRepository
import domain.entity.GitConfigScope
import domain.entity.GitHookDefinition
import domain.entity.GitHookEvent
import domain.entity.GitHookSetting
import domain.entity.NamedHookSupport
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

private class AnsweringGitCommandRunner(private val answer: GitCommandResult) : GitCommandRunner {
    override fun run(
        arguments: List<String>,
        workingDirectory: String,
    ): GitCommandResult = answer
}

private fun repositoryAnswering(
    status: Int,
    standardOutput: String = "",
    standardError: String = "",
) = ProcessGitNamedHookRepository(
    AnsweringGitCommandRunner(GitCommandResult.Exited(status, standardOutput, standardError))
)

private data class ProbeCase(
    val description: String,
    val repository: ProcessGitNamedHookRepository,
    val expectation: String,
    val expectedSupport: Result<NamedHookSupport, LoadoutError>,
)

private const val BROKEN_HOOK_MESSAGE =
    "fatal: 'hook.lint.command' must be configured or 'hook.lint.event' must be removed; aborting."

private val probeCases =
    listOf(
        ProbeCase(
            description = "Git 2.54 lists the probe after a user's hook",
            repository =
            repositoryAnswering(
                status = 0,
                standardOutput = "global\tlint\ncommand\tloadout-probe\nhook from hookdir\n",
            ),
            expectation = "it finds that named hooks are supported",
            expectedSupport = Result.Success(NamedHookSupport.Supported),
        ),
        ProbeCase(
            description = "Git 2.30 has no hook command",
            repository = repositoryAnswering(status = 1, standardError = "git: 'hook' is not a git command."),
            expectation = "it finds that named hooks are unsupported",
            expectedSupport = Result.Success(NamedHookSupport.Unsupported),
        ),
        ProbeCase(
            description = "Git 2.43 has no hook list subcommand",
            repository = repositoryAnswering(status = 129, standardError = "error: unknown subcommand: `list'"),
            expectation = "it finds that named hooks are unsupported",
            expectedSupport = Result.Success(NamedHookSupport.Unsupported),
        ),
        ProbeCase(
            description = "Git lists hooks without the probe",
            repository = repositoryAnswering(status = 0, standardOutput = "hook from hookdir\n"),
            expectation = "it finds that named hooks are unsupported",
            expectedSupport = Result.Success(NamedHookSupport.Unsupported),
        ),
        ProbeCase(
            description = "a user's configured hook has no command",
            repository = repositoryAnswering(status = 128, standardError = "$BROKEN_HOOK_MESSAGE\n"),
            expectation = "it reports the error from Git",
            expectedSupport = Result.Error(LoadoutError.GitCommandFailed("git hook list", BROKEN_HOOK_MESSAGE)),
        ),
        ProbeCase(
            description = "Git cannot start",
            repository =
            ProcessGitNamedHookRepository(AnsweringGitCommandRunner(GitCommandResult.NotStarted("git is not found"))),
            expectation = "it reports that Git did not start",
            expectedSupport = Result.Error(LoadoutError.GitNotStarted("git is not found")),
        ),
    )

class ProcessGitNamedHookRepositorySpec : BehaviorSpec({
    probeCases.forEach { case ->
        Given(case.description) {
            When("support for named hooks is detected") {
                val support = case.repository.detectSupport()

                Then(case.expectation) {
                    support shouldBe case.expectedSupport
                }
            }
        }
    }

    Given("a hook defined in two scopes, with a command of two lines and an unrelated setting") {
        val repository =
            repositoryAnswering(
                status = 0,
                standardOutput =
                "global\u0000hook.loadout-post-merge.command\nfirst line\nsecond line\u0000" +
                    "local\u0000hook.loadout-post-merge.enabled\ntrue\u0000" +
                    "local\u0000hook.loadout-post-merge.event\npost-merge\u0000",
            )

        When("its definitions are looked up") {
            val definitions = repository.findDefinitions(GitHookEvent.PostMerge)

            Then("it returns the command and the event with their scopes") {
                definitions shouldBe
                    Result.Success(
                        listOf(
                            GitHookDefinition(GitConfigScope.Global, GitHookSetting.Command, "first line\nsecond line"),
                            GitHookDefinition(GitConfigScope.Local, GitHookSetting.Event, "post-merge"),
                        )
                    )
            }
        }
    }

    Given("a hook defined in a scope that Loadout does not know") {
        val repository =
            repositoryAnswering(
                status = 0,
                standardOutput = "submodule\u0000hook.loadout-post-merge.command\necho other\u0000",
            )

        When("its definitions are looked up") {
            val definitions = repository.findDefinitions(GitHookEvent.PostMerge)

            Then("it reports the unknown scope") {
                definitions shouldBe
                    Result.Error(
                        LoadoutError.ConfigurationError("Git reported an unknown configuration scope 'submodule'")
                    )
            }
        }
    }

    Given("a hook that Git lists as disabled") {
        val repository =
            repositoryAnswering(status = 0, standardOutput = "local\tdisabled\tloadout-post-merge\n")

        When("its registration is checked") {
            val isRegistered = repository.isRegistered(GitHookEvent.PostMerge)

            Then("it is not registered") {
                isRegistered shouldBe Result.Success(false)
            }
        }
    }
})
