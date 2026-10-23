@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import cli.Constants
import domain.entity.RepositorySettings
import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.givenExistingLoadoutsAlreadyExistBeforeInit
import e2e.support.givenGitRepositoryExists
import e2e.support.givenRepositoryDefaultLoadoutIsSet
import e2e.support.givenTwoValidLoadoutsExist
import e2e.support.postCheckoutHookPath
import e2e.support.postMergeHookPath
import e2e.support.requireWorkspaceFile
import e2e.support.shouldBeVisibleToGitStatus
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveActiveLoadoutName
import e2e.support.shouldHaveExecutableWorkspaceFile
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveGeneratedFiles
import e2e.support.shouldHaveGitLocalConfig
import e2e.support.shouldHaveNoUnexpectedStderr
import e2e.support.shouldHaveRepositoryDefaultLoadoutName
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

private data class HookFileContentsCapture(
    val postCheckoutHookContent: String,
    val postMergeHookContent: String,
)

class InitE2eSpec : E2eBehaviorSuite({
    context("loadout init spec") {
        given("the workspace has no loadouts and no repository settings") {
            action("loadout init is run in shared mode") {
                val execution by memoizedAction("init")

                then("it prints no warnings or errors") {
                    execution.result.shouldHaveNoUnexpectedStderr()
                }

                then("it does not generate an initial fragment") {
                    execution.scenario
                        .readWorkspaceFile("${RepositorySettings.DEFAULT_FRAGMENTS_HOME}/loadout-architect.md")
                        .shouldBeNull()
                }

                then("it creates the default loadout") {
                    execution.scenario.readLoadout("default").shouldNotBeNull()
                }

                then("the default loadout starts without fragments") {
                    execution.scenario.readLoadout("default")?.fragments shouldBe emptyList()
                }

                then("it activates the default loadout") {
                    execution.scenario.shouldHaveActiveLoadoutName("default")
                }

                then("it writes CLAUDE.md, AGENTS.md, and GEMINI.md") {
                    execution.scenario.shouldHaveGeneratedFiles()
                }

                then("it prints the shared-mode completion note") {
                    execution.result.stdout.shouldContain(
                        "Note: In shared mode, loadout configurations are committed and shared with your team."
                    )
                }
            }

            action("loadout init is run in local mode") {
                val execution by memoizedAction("init", "--mode", "local")

                then("it creates the default loadout") {
                    execution.scenario.readLoadout("default").shouldNotBeNull()
                }

                then("it activates the default loadout") {
                    execution.scenario.shouldHaveActiveLoadoutName("default")
                }

                then("it writes CLAUDE.md, AGENTS.md, and GEMINI.md") {
                    execution.scenario.shouldHaveGeneratedFiles()
                }

                then("it prints the local-mode completion note") {
                    execution.result.stdout.shouldContain(
                        "Note: In local mode, loadout configurations are not shared with your team."
                    )
                }
            }

            given("existing loadouts already exist before init") {
                val existingLoadoutsAlreadyExistBeforeInit: ScenarioSeed = {
                    givenExistingLoadoutsAlreadyExistBeforeInit()
                }

                action("loadout init is run in shared mode") {
                    val execution by memoizedAction(
                        "init",
                        seed = existingLoadoutsAlreadyExistBeforeInit
                    )

                    then("it does not create a second default loadout") {
                        execution.scenario.readLoadout("default").shouldBeNull()
                        execution.scenario.listLoadoutNames().shouldContainExactly(listOf("existing"))
                    }

                    then("it adopts the only existing loadout as the repository default") {
                        execution.scenario.shouldHaveRepositoryDefaultLoadoutName("existing")
                    }
                }
            }

            given("two loadouts exist and one is already the repository default") {
                val repositoryDefaultAlreadySelected: ScenarioSeed = {
                    givenTwoValidLoadoutsExist()
                    givenRepositoryDefaultLoadoutIsSet("beta")
                }

                action("loadout init is run in shared mode") {
                    val execution by memoizedAction("init", seed = repositoryDefaultAlreadySelected)

                    then("it preserves the configured repository default loadout") {
                        execution.scenario.shouldHaveRepositoryDefaultLoadoutName("beta")
                    }

                    then("it reports that the existing selection was kept") {
                        execution.result.shouldContainInStdout("Kept the repository default loadout 'beta'")
                    }

                    then("it does not print guidance for choosing a default loadout") {
                        execution.result.stdout.shouldNotContain("loadout config --default-loadout <name>")
                    }
                }
            }

            given("two loadouts exist and the configured default names a deleted loadout") {
                val repositoryDefaultIsStale: ScenarioSeed = {
                    givenTwoValidLoadoutsExist()
                    givenRepositoryDefaultLoadoutIsSet("beta")
                    deleteWorkspaceFile("${Constants.LOADOUTS_DIR}/beta.json")
                    seedLoadout(name = "gamma", description = "Gamma loadout")
                }

                action("loadout init is run in shared mode") {
                    val execution by memoizedAction("init", seed = repositoryDefaultIsStale)

                    then("it clears the dangling repository default loadout") {
                        execution.scenario.shouldHaveRepositoryDefaultLoadoutName(null)
                    }

                    then("it prints guidance for choosing a default loadout") {
                        execution.result.shouldContainInStdout("loadout config --default-loadout <name>")
                    }
                }
            }
        }

        given("an isolated git repository") {
            val isolatedGitRepository: ScenarioSeed = {
                givenGitRepositoryExists()
            }

            action("loadout init is run in shared mode") {
                val execution by memoizedAction("init", seed = isolatedGitRepository)

                then("it installs tracked post-checkout and post-merge hook scripts") {
                    execution.scenario.readWorkspaceFile(postCheckoutHookPath).shouldNotBeNull()
                    execution.scenario.readWorkspaceFile(postMergeHookPath).shouldNotBeNull()
                }

                then("it marks the installed hook scripts executable") {
                    execution.scenario.shouldHaveExecutableWorkspaceFile(postCheckoutHookPath)
                    execution.scenario.shouldHaveExecutableWorkspaceFile(postMergeHookPath)
                }

                then("it keeps git using its default hooks directory") {
                    execution.scenario.shouldHaveGitLocalConfig("core.hooksPath", null)
                }

                then("it seeds the repo default loadout as default") {
                    execution.scenario.shouldHaveRepositoryDefaultLoadoutName("default")
                }

                then("it leaves the tracked hooks visible to git status") {
                    execution.scenario.shouldBeVisibleToGitStatus(postCheckoutHookPath)
                }
            }

            given("shared init has already installed the tracked hooks") {
                val sharedInitHasAlreadyInstalledTrackedHooks: ScenarioSeed =
                    isolatedGitRepository.andThen {
                        runCommand("init")
                    }

                action("loadout init is run in shared mode again") {
                    val execution by memoizedCapturedExecution(
                        seed = sharedInitHasAlreadyInstalledTrackedHooks,
                        capture = {
                            HookFileContentsCapture(
                                postCheckoutHookContent = requireWorkspaceFile(postCheckoutHookPath),
                                postMergeHookContent = requireWorkspaceFile(postMergeHookPath),
                            )
                        },
                    ) { _ ->
                        runCommand("init")
                    }

                    then("it keeps the post-checkout hook content stable") {
                        execution.scenario.readWorkspaceFile(postCheckoutHookPath) shouldBe
                            execution.captured.postCheckoutHookContent
                    }

                    then("it keeps the post-merge hook content stable") {
                        execution.scenario.readWorkspaceFile(postMergeHookPath) shouldBe
                            execution.captured.postMergeHookContent
                    }

                    then("it keeps git using its default hooks directory") {
                        execution.scenario.shouldHaveGitLocalConfig("core.hooksPath", null)
                    }
                }
            }

            given("one existing loadout already exists before init") {
                val oneExistingLoadoutAlreadyExistsBeforeInit: ScenarioSeed =
                    isolatedGitRepository.andThen {
                        givenExistingLoadoutsAlreadyExistBeforeInit()
                    }

                action("loadout init is run in shared mode") {
                    val execution by memoizedAction(
                        "init",
                        seed = oneExistingLoadoutAlreadyExistsBeforeInit
                    )

                    then("it uses the existing loadout as the repo default") {
                        execution.scenario.shouldHaveRepositoryDefaultLoadoutName("existing")
                    }
                }
            }

            given("multiple existing loadouts already exist before init") {
                val multipleExistingLoadoutsAlreadyExistBeforeInit: ScenarioSeed =
                    isolatedGitRepository.andThen {
                        givenTwoValidLoadoutsExist()
                    }

                action("loadout init is run in shared mode") {
                    val execution by memoizedAction(
                        "init",
                        seed = multipleExistingLoadoutsAlreadyExistBeforeInit
                    )

                    then("it leaves the repo default unset") {
                        execution.scenario.shouldHaveRepositoryDefaultLoadoutName(null)
                    }

                    then("it prints follow-up guidance for choosing a repo default loadout") {
                        execution.result.stdout.shouldContain("loadout config --default-loadout <name>")
                    }
                }
            }

            given("a foreign hooks path is already configured") {
                val foreignHooksPathIsAlreadyConfigured: ScenarioSeed =
                    isolatedGitRepository.andThen {
                        runGit("config", "core.hooksPath", ".foreign-hooks").shouldHaveExitCode(0)
                        writeWorkspaceFile(".foreign-hooks/post-checkout", "#!/bin/sh\nexit 0\n")
                        setWorkspaceFileExecutable(".foreign-hooks/post-checkout")
                    }

                action("loadout init is run in shared mode") {
                    val execution by memoizedAction(
                        "init",
                        seed = foreignHooksPathIsAlreadyConfigured
                    )

                    then("it leaves the foreign hooks path configured") {
                        execution.scenario.shouldHaveGitLocalConfig("core.hooksPath", ".foreign-hooks")
                    }

                    then("it installs the managed hook scripts") {
                        execution.scenario.requireWorkspaceFile(postCheckoutHookPath)
                            .shouldContain("Loadout Auto-Sync Hook")
                    }

                    then("it links the existing checkout hook to the managed script") {
                        execution.scenario.requireWorkspaceFile(".foreign-hooks/post-checkout")
                            .shouldContain(".githooks/loadout/post-checkout")
                    }

                    then("it preserves the existing checkout hook body") {
                        execution.scenario.requireWorkspaceFile(".foreign-hooks/post-checkout")
                            .shouldContain("exit 0")
                    }
                }
            }
        }
    }
})
