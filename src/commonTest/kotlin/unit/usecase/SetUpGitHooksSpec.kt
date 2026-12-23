@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.usecase

import domain.entity.GitConfigScope
import domain.entity.GitHookDefinition
import domain.entity.GitHookEvent
import domain.entity.GitHookSetting
import domain.entity.GitRepositoryLayout
import domain.entity.GitWorktree
import domain.entity.NamedHookSupport
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.GitNamedHookRepository
import domain.repository.GitRepositoryLayoutRepository
import domain.usecase.GitHookRegistration
import domain.usecase.GitHookSetup
import domain.usecase.SetUpGitHooksUseCase
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import unit.policy.loadoutFileLocations
import unit.support.InMemoryFileRepository

private val eventNotSaved = LoadoutError.GitCommandFailed("git config", "could not lock config file")

private object MainWorktreeLayoutRepository : GitRepositoryLayoutRepository {
    override fun resolveLayout(): Result<GitRepositoryLayout, LoadoutError> =
        Result.Success(GitRepositoryLayout.MainWorktree(".git", ".git/info/exclude"))

    override fun isWorktreeLive(
        layout: GitRepositoryLayout.Worktree,
        worktree: GitWorktree,
    ): Boolean = true
}

private class InMemoryNamedHookRepository(
    private val listsSavedHooks: Boolean = true,
    private val savesEvents: Boolean = true,
) : GitNamedHookRepository {
    val savedSettings = mutableListOf<Pair<GitHookEvent, GitHookSetting>>()

    override fun detectSupport(): Result<NamedHookSupport, LoadoutError> = Result.Success(NamedHookSupport.Supported)

    override fun findDisablingScope(event: GitHookEvent): Result<GitConfigScope?, LoadoutError> = Result.Success(null)

    override fun findDefinitions(event: GitHookEvent): Result<List<GitHookDefinition>, LoadoutError> =
        Result.Success(emptyList())

    override fun saveSetting(
        event: GitHookEvent,
        setting: GitHookSetting,
        value: String,
    ): Result<Unit, LoadoutError> =
        if (setting == GitHookSetting.Event && !savesEvents) {
            Result.Error(eventNotSaved)
        } else {
            savedSettings += event to setting
            Result.Success(Unit)
        }

    override fun isRegistered(event: GitHookEvent): Result<Boolean, LoadoutError> = Result.Success(listsSavedHooks)
}

private fun setUpWith(hooks: GitNamedHookRepository): GitHookSetup =
    SetUpGitHooksUseCase(
        gitRepositoryLayoutRepository = MainWorktreeLayoutRepository,
        gitNamedHookRepository = hooks,
        fileMutationRepository = InMemoryFileRepository(),
        loadoutFileLocations = loadoutFileLocations,
    )()

class SetUpGitHooksSpec : BehaviorSpec({
    Given("no hook is registered") {
        val hooks = InMemoryNamedHookRepository()

        When("the hooks are set up") {
            setUpWith(hooks)

            Then("it saves each command before its event, so that an interruption leaves Git working") {
                hooks.savedSettings.shouldContainExactly(
                    GitHookEvent.PostCheckout to GitHookSetting.Command,
                    GitHookEvent.PostCheckout to GitHookSetting.Event,
                    GitHookEvent.PostMerge to GitHookSetting.Command,
                    GitHookEvent.PostMerge to GitHookSetting.Event,
                )
            }
        }
    }

    Given("Git saves commands but not events") {
        val hooks = InMemoryNamedHookRepository(savesEvents = false)

        When("the hooks are set up") {
            val setup = setUpWith(hooks)

            Then("it reports the failure for each hook") {
                setup shouldBe
                    GitHookSetup.Evaluated(
                        postCheckout = GitHookRegistration.Failed(eventNotSaved),
                        postMerge = GitHookRegistration.Failed(eventNotSaved),
                    )
            }
        }
    }

    Given("Git does not list a hook after its registration") {
        val hooks = InMemoryNamedHookRepository(listsSavedHooks = false)

        When("the hooks are set up") {
            val setup = setUpWith(hooks)

            Then("it reports the registration as failed") {
                setup.shouldBeInstanceOf<GitHookSetup.Evaluated>()
                    .postCheckout
                    .shouldBeInstanceOf<GitHookRegistration.Failed>()
            }
        }
    }
})
