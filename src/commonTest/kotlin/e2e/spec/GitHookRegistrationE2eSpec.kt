@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import e2e.support.E2eBehaviorSuite
import e2e.support.EXISTING_CHECKOUT_HOOK_CONTENT
import e2e.support.LEGACY_CHECKOUT_HOOK_CONTENT
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.claudeFilePath
import e2e.support.givenCheckoutHookWithoutLoadoutCallout
import e2e.support.givenGitRepositoryExists
import e2e.support.givenLegacyLoadoutCheckoutHookIsRegistered
import e2e.support.givenLoadoutCalloutIsAbsent
import e2e.support.givenLoadoutCalloutsAreInDispatcher
import e2e.support.hooksDirectoryPath
import e2e.support.postCheckoutHookPath
import e2e.support.postMergeHookPath
import e2e.support.requireWorkspaceFile
import e2e.support.shouldContainInStderr
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveGeneratedFiles
import e2e.support.shouldHaveGitLocalConfig
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

private const val REGISTERED_CHECKOUT_HOOK_PATH = ".git/hooks/post-checkout"
private const val REGISTERED_MERGE_HOOK_PATH = ".git/hooks/post-merge"
private const val EXISTING_HOOKS_DIRECTORY = ".existing-hooks"
private const val EXISTING_CHECKOUT_HOOK_PATH = "$EXISTING_HOOKS_DIRECTORY/post-checkout"
private const val EXISTING_MERGE_HOOK_PATH = "$EXISTING_HOOKS_DIRECTORY/post-merge"

class GitHookRegistrationE2eSpec : E2eBehaviorSuite({
    context("git hook registration spec") {
        val configuredRepository: ScenarioSeed = {
            givenGitRepositoryExists()
            runGit("config", "core.hooksPath", EXISTING_HOOKS_DIRECTORY).shouldHaveExitCode(0)
        }
        val checkoutWithoutCallout: ScenarioSeed =
            configuredRepository.andThen {
                givenCheckoutHookWithoutLoadoutCallout(EXISTING_HOOKS_DIRECTORY)
            }
        val bothCalloutsPresent: ScenarioSeed =
            checkoutWithoutCallout.andThen {
                runCommand("init").shouldHaveExitCode(0)
            }

        given("the configured hooks directory has neither a checkout hook nor a merge hook") {
            action("loadout init is run") {
                val execution by memoizedAction("init", seed = configuredRepository)

                then("it creates a checkout hook with a Loadout callout") {
                    execution.scenario.requireWorkspaceFile(EXISTING_CHECKOUT_HOOK_PATH)
                        .shouldContain(postCheckoutHookPath)
                }

                then("it creates a merge hook with a Loadout callout") {
                    execution.scenario.requireWorkspaceFile(EXISTING_MERGE_HOOK_PATH)
                        .shouldContain(postMergeHookPath)
                }
            }
        }

        given("the checkout hook exists without a Loadout callout and the merge hook is absent") {
            action("loadout init is run") {
                val execution by memoizedAction("init", seed = checkoutWithoutCallout)

                then("it adds a checkout callout") {
                    execution.scenario.requireWorkspaceFile(EXISTING_CHECKOUT_HOOK_PATH)
                        .shouldContain(postCheckoutHookPath)
                }

                then("it keeps the existing checkout hook body") {
                    execution.scenario.requireWorkspaceFile(EXISTING_CHECKOUT_HOOK_PATH)
                        .shouldContain(EXISTING_CHECKOUT_HOOK_CONTENT.substringAfter('\n'))
                }

                then("it registers the missing merge hook") {
                    execution.scenario.requireWorkspaceFile(EXISTING_MERGE_HOOK_PATH)
                        .shouldContain(postMergeHookPath)
                }

                then("it leaves the configured hooks directory unchanged") {
                    execution.scenario.shouldHaveGitLocalConfig("core.hooksPath", EXISTING_HOOKS_DIRECTORY)
                }
            }
        }

        given("the checkout hook has a Loadout callout and the merge hook has no Loadout callout") {
            val onlyCheckoutCalloutPresent: ScenarioSeed =
                bothCalloutsPresent.andThen {
                    givenLoadoutCalloutIsAbsent(EXISTING_MERGE_HOOK_PATH, postMergeHookPath)
                }

            action("loadout init is run") {
                val execution by memoizedCapturedExecution(
                    seed = onlyCheckoutCalloutPresent,
                    capture = { requireWorkspaceFile(EXISTING_CHECKOUT_HOOK_PATH) },
                ) { runCommand("init") }

                then("it leaves the registered checkout hook unchanged") {
                    execution.scenario.requireWorkspaceFile(EXISTING_CHECKOUT_HOOK_PATH) shouldBe execution.captured
                }

                then("it adds the missing merge callout") {
                    execution.scenario.requireWorkspaceFile(EXISTING_MERGE_HOOK_PATH).shouldContain(postMergeHookPath)
                }
            }
        }

        given("the merge hook has a Loadout callout and the checkout hook has no Loadout callout") {
            val onlyMergeCalloutPresent: ScenarioSeed =
                bothCalloutsPresent.andThen {
                    givenLoadoutCalloutIsAbsent(EXISTING_CHECKOUT_HOOK_PATH, postCheckoutHookPath)
                }

            action("loadout init is run") {
                val execution by memoizedCapturedExecution(
                    seed = onlyMergeCalloutPresent,
                    capture = { requireWorkspaceFile(EXISTING_MERGE_HOOK_PATH) },
                ) { runCommand("init") }

                then("it adds the missing checkout callout") {
                    execution.scenario.requireWorkspaceFile(EXISTING_CHECKOUT_HOOK_PATH)
                        .shouldContain(postCheckoutHookPath)
                }

                then("it leaves the registered merge hook unchanged") {
                    execution.scenario.requireWorkspaceFile(EXISTING_MERGE_HOOK_PATH) shouldBe execution.captured
                }
            }
        }

        given("the checkout and merge hooks each have a Loadout callout") {
            action("loadout init is run again") {
                val execution by memoizedCapturedExecution(
                    seed = bothCalloutsPresent,
                    capture = {
                        listOf(EXISTING_CHECKOUT_HOOK_PATH, EXISTING_MERGE_HOOK_PATH).map { requireWorkspaceFile(it) }
                    },
                ) { runCommand("init") }

                then("it leaves both registered hooks unchanged") {
                    listOf(EXISTING_CHECKOUT_HOOK_PATH, EXISTING_MERGE_HOOK_PATH)
                        .map { execution.scenario.requireWorkspaceFile(it) } shouldBe execution.captured
                }
            }

            given("a Loadout script was edited and unrelated scripts exist in .githooks") {
                val editedAndUnrelatedScripts: ScenarioSeed =
                    bothCalloutsPresent.andThen {
                        writeWorkspaceFile(postCheckoutHookPath, "#!/bin/sh\n# local edit\nexit 0\n")
                        writeWorkspaceFile(".githooks/custom/hook", "custom hook\n")
                        writeWorkspaceFile(".githooks/loadout/custom-hook", "another custom hook\n")
                    }

                action("loadout init is run again") {
                    val execution by memoizedAction("init", seed = editedAndUnrelatedScripts)

                    then("it refreshes the Loadout script") {
                        execution.scenario.requireWorkspaceFile(postCheckoutHookPath)
                            .shouldContain("Loadout Auto-Sync Hook")
                    }

                    then("it preserves the unrelated project script") {
                        execution.scenario.requireWorkspaceFile(".githooks/custom/hook") shouldBe "custom hook\n"
                    }

                    then("it preserves additional files alongside Loadout's scripts") {
                        execution.scenario.requireWorkspaceFile(".githooks/loadout/custom-hook") shouldBe
                            "another custom hook\n"
                    }
                }
            }

            given("the guidance was committed and then a generated file was removed") {
                val missingGeneratedGuidance: ScenarioSeed =
                    bothCalloutsPresent.andThen {
                        commitAllFiles("initialize repository with checkout callout")
                        deleteWorkspaceFile(claudeFilePath)
                    }

                action("git switches to a new branch") {
                    val execution by memoizedCapturedExecution(
                        seed = missingGeneratedGuidance,
                        capture = { runGit("rev-parse", "HEAD").stdout.trim() },
                    ) { runGit("switch", "-c", "registered-hooks") }

                    then("it regenerates guidance before the original checkout hook exits") {
                        execution.scenario.shouldHaveGeneratedFiles()
                    }

                    then("it passes the original checkout arguments to the existing hook") {
                        execution.scenario.requireWorkspaceFile("checkout-arguments.txt") shouldBe
                            "${execution.captured}\n${execution.captured}\n1\n"
                    }
                }
            }
        }

        given("the named hooks have no direct Loadout callouts and both callouts exist in their dispatcher") {
            val callsInDispatcher: ScenarioSeed =
                bothCalloutsPresent.andThen {
                    givenLoadoutCalloutsAreInDispatcher(EXISTING_HOOKS_DIRECTORY)
                }

            action("loadout init is run again") {
                val execution by memoizedCapturedExecution(
                    seed = callsInDispatcher,
                    capture = {
                        listOf(EXISTING_CHECKOUT_HOOK_PATH, EXISTING_MERGE_HOOK_PATH).map { requireWorkspaceFile(it) }
                    },
                ) { runCommand("init") }

                then("it discovers the dispatcher callouts and leaves the named hooks unchanged") {
                    listOf(EXISTING_CHECKOUT_HOOK_PATH, EXISTING_MERGE_HOOK_PATH)
                        .map { execution.scenario.requireWorkspaceFile(it) } shouldBe execution.captured
                }
            }

            given("Loadout was initialized again and generated guidance was removed") {
                val initializedDispatcher: ScenarioSeed =
                    callsInDispatcher.andThen {
                        runCommand("init").shouldHaveExitCode(0)
                        commitAllFiles("initialize dispatcher callouts")
                        deleteWorkspaceFile(claudeFilePath)
                    }

                action("git switches to another branch") {
                    val execution by memoizedExecution(seed = initializedDispatcher) {
                        runGit("switch", "-c", "dispatcher-hooks")
                    }

                    then("it regenerates guidance through the dispatcher") {
                        execution.scenario.shouldHaveGeneratedFiles()
                    }
                }
            }
        }

        given("git invokes .githooks/loadout directly so its scripts need no forwarding callouts") {
            val directlyConfiguredManagedScripts: ScenarioSeed = {
                givenGitRepositoryExists()
                runGit("config", "core.hooksPath", hooksDirectoryPath).shouldHaveExitCode(0)
            }

            action("loadout init is run") {
                val execution by memoizedAction("init", seed = directlyConfiguredManagedScripts)

                then("it keeps the existing hooks path") {
                    execution.scenario.shouldHaveGitLocalConfig("core.hooksPath", hooksDirectoryPath)
                }

                then("it does not install a recursive call into the managed script") {
                    execution.scenario.requireWorkspaceFile(postCheckoutHookPath).shouldNotContain("# Loadout hook")
                }
            }
        }

        given("git invokes a project-owned .githooks/post-checkout that has no Loadout callout") {
            val projectOwnedHook: ScenarioSeed = {
                givenGitRepositoryExists()
                runGit("config", "core.hooksPath", ".githooks").shouldHaveExitCode(0)
                givenCheckoutHookWithoutLoadoutCallout(".githooks")
            }

            action("loadout init is run") {
                val execution by memoizedAction("init", seed = projectOwnedHook)

                then("it preserves the project-owned hook body") {
                    execution.scenario.requireWorkspaceFile(".githooks/post-checkout")
                        .shouldContain(EXISTING_CHECKOUT_HOOK_CONTENT.substringAfter('\n'))
                }

                then("it adds a callout to the separate Loadout script") {
                    execution.scenario.requireWorkspaceFile(
                        ".githooks/post-checkout"
                    ).shouldContain(postCheckoutHookPath)
                }
            }
        }

        given("the checkout hook has only a legacy Loadout callout and the merge hook is absent") {
            val legacyCheckoutCallout: ScenarioSeed =
                configuredRepository.andThen {
                    givenLegacyLoadoutCheckoutHookIsRegistered(EXISTING_HOOKS_DIRECTORY)
                }

            action("loadout init is run") {
                val execution by memoizedAction("init", seed = legacyCheckoutCallout)

                then("it preserves the legacy script") {
                    execution.scenario.requireWorkspaceFile(
                        ".githooks/post-checkout"
                    ) shouldBe LEGACY_CHECKOUT_HOOK_CONTENT
                }

                then("it preserves the legacy callout") {
                    execution.scenario.requireWorkspaceFile(EXISTING_CHECKOUT_HOOK_PATH)
                        .shouldContain("if [ -x '.githooks/post-checkout' ]")
                }

                then("it adds a callout to the current Loadout script") {
                    execution.scenario.requireWorkspaceFile(EXISTING_CHECKOUT_HOOK_PATH)
                        .shouldContain(postCheckoutHookPath)
                }
            }

            given("initialization added the new callout alongside the legacy callout") {
                val bothLegacyAndCurrentCallouts: ScenarioSeed =
                    legacyCheckoutCallout.andThen {
                        runCommand("init").shouldHaveExitCode(0)
                        commitAllFiles("keep legacy and current callouts")
                        deleteWorkspaceFile(claudeFilePath)
                    }

                action("git switches to a new branch") {
                    val execution by memoizedExecution(seed = bothLegacyAndCurrentCallouts) {
                        runGit("switch", "-c", "legacy-and-current-hooks")
                    }

                    then("it succeeds when both hooks run sync --auto") {
                        execution.result.shouldHaveExitCode(0)
                    }

                    then("it regenerates the guidance") {
                        execution.scenario.shouldHaveGeneratedFiles()
                    }

                    then("it still runs the legacy hook") {
                        execution.scenario.requireWorkspaceFile("legacy-hook.txt") shouldBe "legacy hook ran\n"
                    }
                }
            }
        }

        given("the non-shell checkout hook has no Loadout callout") {
            val nonShellHook: ScenarioSeed = {
                givenGitRepositoryExists()
                writeWorkspaceFile(REGISTERED_CHECKOUT_HOOK_PATH, "#!/usr/bin/env python3\nprint('existing hook')\n")
                setWorkspaceFileExecutable(REGISTERED_CHECKOUT_HOOK_PATH)
            }

            action("loadout init is run") {
                val execution by memoizedAction("init", seed = nonShellHook)

                then("it reports that the existing hook needs dispatcher integration") {
                    execution.result.shouldContainInStderr("because it is not a shell script")
                }

                then("it leaves the existing hook unchanged") {
                    execution.scenario.requireWorkspaceFile(REGISTERED_CHECKOUT_HOOK_PATH) shouldBe
                        "#!/usr/bin/env python3\nprint('existing hook')\n"
                }

                then("it leaves the merge hook absent when checkout integration fails") {
                    execution.scenario.readWorkspaceFile(REGISTERED_MERGE_HOOK_PATH) shouldBe null
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }
        }

        given("both callouts are registered in an absolute hooks directory whose path contains spaces") {
            val absoluteHooksDirectory: ScenarioSeed = {
                givenGitRepositoryExists()
                runGit("config", "core.hooksPath", workspacePath("local hooks")).shouldHaveExitCode(0)
                runCommand("init").shouldHaveExitCode(0)
                commitAllFiles("initialize shared hooks")
            }

            action("git adds a linked worktree") {
                val execution by memoizedExecution(seed = absoluteHooksDirectory) {
                    runGit("worktree", "add", "--detach", homePath("linked checkout"))
                }

                then("it generates guidance through the shared hook callouts") {
                    execution.scenario.shouldHaveGeneratedFiles(
                        directory = execution.scenario.homePath("linked checkout")
                    )
                }
            }
        }
    }
})
