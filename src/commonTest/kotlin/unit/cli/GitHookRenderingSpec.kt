@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.cli

import cli.commands.extension.echoGitHookSetup
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.testing.test
import domain.entity.GitConfigScope
import domain.usecase.GitHookRegistration
import domain.usecase.GitHookSetup
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

private data class UnregisteredCase(
    val description: String,
    val registration: GitHookRegistration,
    val expectedAdvice: String,
)

private val unregisteredCases =
    listOf(
        UnregisteredCase(
            description = "whose name is taken in the config of one worktree",
            registration = GitHookRegistration.NameTaken(GitConfigScope.Worktree),
            expectedAdvice =
            "Did not register the post-merge hook, because the worktree Git config already defines a hook named " +
                "'loadout-post-merge'. To replace it, run:\n" +
                "  git config --worktree --remove-section hook.loadout-post-merge\n  loadout init\n",
        ),
        UnregisteredCase(
            description = "whose name is taken on the command line",
            registration = GitHookRegistration.NameTaken(GitConfigScope.Command),
            expectedAdvice =
            "Did not register the post-merge hook, because a Git setting on the command line or in the environment " +
                "already defines a hook named 'loadout-post-merge'. Rename or remove that hook, and then run 'loadout init'.\n",
        ),
        UnregisteredCase(
            description = "that the config of one worktree disables",
            registration = GitHookRegistration.Disabled(GitConfigScope.Worktree),
            expectedAdvice =
            "The post-merge hook is off, because the worktree Git config sets hook.loadout-post-merge.enabled " +
                "to false. To turn it on, run:\n" +
                "  git config --worktree --replace-all hook.loadout-post-merge.enabled true\n  loadout init\n",
        ),
        UnregisteredCase(
            description = "that the system config disables",
            registration = GitHookRegistration.Disabled(GitConfigScope.System),
            expectedAdvice =
            "The post-merge hook is off, because the system Git config sets hook.loadout-post-merge.enabled " +
                "to false. To turn it on, run:\n" +
                "  git config --local --replace-all hook.loadout-post-merge.enabled true\n  loadout init\n",
        ),
        UnregisteredCase(
            description = "that the environment disables",
            registration = GitHookRegistration.Disabled(GitConfigScope.Command),
            expectedAdvice =
            "The post-merge hook is off, because a Git setting on the command line or in the environment " +
                "sets hook.loadout-post-merge.enabled to false. Remove that setting, and then run 'loadout init'.\n",
        ),
    )

private class HookRenderingCommand(private val setup: GitHookSetup) : CliktCommand() {
    override fun run() {
        echoGitHookSetup(setup)
    }
}

class GitHookRenderingSpec : BehaviorSpec({
    unregisteredCases.forEach { case ->
        Given("a post-merge hook ${case.description}") {
            val setup =
                GitHookSetup.Evaluated(
                    postCheckout = GitHookRegistration.Registered,
                    postMerge = case.registration,
                )

            When("the hook setup is rendered") {
                val result = HookRenderingCommand(setup).test("")

                Then("it names the reason and the remedy") {
                    result.stderr shouldBe case.expectedAdvice
                }
            }
        }
    }
})
