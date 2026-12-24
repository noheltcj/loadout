@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import e2e.support.CHECKOUT_ARGUMENTS_PATH
import e2e.support.E2eBehaviorSuite
import e2e.support.EXISTING_CHECKOUT_HOOK_CONTENT
import e2e.support.GIT_CONFIG_FILE_PATH
import e2e.support.POST_CHECKOUT_MANUAL_CALL
import e2e.support.POST_CHECKOUT_REGISTRATION_NAME
import e2e.support.POST_MERGE_MANUAL_CALL
import e2e.support.POST_MERGE_REGISTRATION_NAME
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.claudeFilePath
import e2e.support.givenGitConfigIsLocked
import e2e.support.givenGitConfigIsUnlocked
import e2e.support.givenGitDoesNotSupportNamedHooks
import e2e.support.givenGitHookIsEnabledLocally
import e2e.support.givenGitHooksPathIs
import e2e.support.givenGlobalGitConfig
import e2e.support.givenHandWrittenAgentFileExists
import e2e.support.givenHookScriptExists
import e2e.support.givenInitCouldNotRegisterGitHooks
import e2e.support.givenLocalGitHookHasNoEvent
import e2e.support.givenLocalGitHookIsDefined
import e2e.support.givenLocalGitHookWasRemoved
import e2e.support.givenNoLoadoutCanBeSelected
import e2e.support.givenOutputFileIsMissingAfterCommit
import e2e.support.givenRepoInitializedInSharedMode
import e2e.support.givenUninitializedGitRepository
import e2e.support.hooksDirectoryPath
import e2e.support.postCheckoutHookPath
import e2e.support.postMergeHookPath
import e2e.support.requireBackupPath
import e2e.support.requireWorkspaceFile
import e2e.support.shouldContainInStderr
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveExecutableWorkspaceFile
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveGeneratedFiles
import e2e.support.shouldHaveGitLocalConfig
import e2e.support.shouldHaveNoHookLaunchers
import e2e.support.shouldHaveNoUnexpectedStderr
import e2e.support.shouldListLocalGitHook
import e2e.support.shouldListNoLoadoutGitHook
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain

private const val DEFAULT_CHECKOUT_HOOK_PATH = ".git/hooks/post-checkout"
private const val EXISTING_HOOKS_DIRECTORY = ".existing-hooks"
private const val EXISTING_CHECKOUT_HOOK_PATH = "$EXISTING_HOOKS_DIRECTORY/post-checkout"
private const val FORWARDING_HOOK_CONTENT = "#!/bin/sh\n$POST_CHECKOUT_MANUAL_CALL # Loadout hook\n"
private const val NON_SHELL_HOOK_CONTENT = "#!/usr/bin/env python3\nprint('existing hook')\n"
private const val USER_HOOK_COMMAND = "echo user hook"

class GitHookRegistrationE2eSpec : E2eBehaviorSuite({
    context("git hook registration spec") {
        given("an uninitialized git repository") {
            val uninitializedGitRepository: ScenarioSeed = {
                givenUninitializedGitRepository()
            }

            action("loadout init is run") {
                val execution by memoizedAction("init", seed = uninitializedGitRepository)

                then("git lists the post-checkout hook as registered in this clone") {
                    execution.scenario.shouldListLocalGitHook("post-checkout", POST_CHECKOUT_REGISTRATION_NAME)
                }

                then("git lists the post-merge hook as registered in this clone") {
                    execution.scenario.shouldListLocalGitHook("post-merge", POST_MERGE_REGISTRATION_NAME)
                }

                then("it installs an executable post-checkout launcher") {
                    execution.scenario.shouldHaveExecutableWorkspaceFile(postCheckoutHookPath)
                }

                then("it installs an executable post-merge launcher") {
                    execution.scenario.shouldHaveExecutableWorkspaceFile(postMergeHookPath)
                }

                then("it reports both hooks and that they belong to this clone") {
                    execution.result.shouldContainInStdout(
                        "  Registered the post-checkout hook\n" +
                            "  Registered the post-merge hook\n" +
                            "  These hooks apply only to this clone. Run 'loadout init' in every other clone.\n"
                    )
                }

                then("it prints no warnings or errors") {
                    execution.result.shouldHaveNoUnexpectedStderr()
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }
            }

            action("loadout init is run with --mode local") {
                val execution by memoizedAction("init", "--mode", "local", seed = uninitializedGitRepository)

                then("it registers no post-checkout hook") {
                    execution.scenario.shouldListNoLoadoutGitHook("post-checkout")
                }

                then("it registers no post-merge hook") {
                    execution.scenario.shouldListNoLoadoutGitHook("post-merge")
                }

                then("it installs no launchers") {
                    execution.scenario.shouldHaveNoHookLaunchers()
                }
            }

            given("git does not support named hooks") {
                val gitWithoutNamedHooks: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenGitDoesNotSupportNamedHooks()
                    }

                action("loadout init is run") {
                    val execution by memoizedCapturedExecution(
                        seed = gitWithoutNamedHooks,
                        capture = { requireWorkspaceFile(GIT_CONFIG_FILE_PATH) },
                    ) { runCommand("init") }

                    then("it gives the minimum Git version for automatic registration") {
                        execution.result.shouldContainInStderr(
                            "Loadout needs Git 2.54 or later to register hooks automatically."
                        )
                    }

                    then("it shows which line to add to each hook script") {
                        execution.result.shouldContainInStderr(
                            "  post-checkout:\n    $POST_CHECKOUT_MANUAL_CALL\n" +
                                "  post-merge:\n    $POST_MERGE_MANUAL_CALL\n"
                        )
                    }

                    then("it confirms that existing hooks are unchanged") {
                        execution.result.shouldContainInStderr("Loadout left your existing hooks alone.")
                    }

                    then("it says to repeat the setup in each clone") {
                        execution.result.shouldContainInStderr(
                            "Repeat these steps in each clone. Git does not copy local hooks."
                        )
                    }

                    then("it leaves the git config unchanged") {
                        execution.scenario.requireWorkspaceFile(GIT_CONFIG_FILE_PATH) shouldBe execution.captured
                    }

                    then("it installs an executable post-checkout launcher") {
                        execution.scenario.shouldHaveExecutableWorkspaceFile(postCheckoutHookPath)
                    }

                    then("it installs an executable post-merge launcher") {
                        execution.scenario.shouldHaveExecutableWorkspaceFile(postMergeHookPath)
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }

                given("loadout init was run and the printed call was added to a checkout hook") {
                    val callWasAddedByHand: ScenarioSeed =
                        gitWithoutNamedHooks.andThen {
                            givenRepoInitializedInSharedMode()
                            givenHookScriptExists(DEFAULT_CHECKOUT_HOOK_PATH, "#!/bin/sh\n$POST_CHECKOUT_MANUAL_CALL\n")
                            givenOutputFileIsMissingAfterCommit()
                        }

                    action("git switches to a new branch") {
                        val execution by memoizedExecution(seed = callWasAddedByHand) {
                            runGit("switch", "-c", "manual-call")
                        }

                        then("it regenerates the output files") {
                            execution.scenario.shouldHaveGeneratedFiles()
                        }
                    }
                }
            }

            given("a checkout hook that is not a shell script") {
                val nonShellHook: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenHookScriptExists(DEFAULT_CHECKOUT_HOOK_PATH, NON_SHELL_HOOK_CONTENT)
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = nonShellHook)

                    then("it leaves that hook unchanged") {
                        execution.scenario.requireWorkspaceFile(DEFAULT_CHECKOUT_HOOK_PATH) shouldBe
                            NON_SHELL_HOOK_CONTENT
                    }

                    then("git lists the post-checkout hook as registered in this clone") {
                        execution.scenario.shouldListLocalGitHook("post-checkout", POST_CHECKOUT_REGISTRATION_NAME)
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }
            }

            given("only a backup of a checkout hook contains a call to the Loadout launcher") {
                val callIsOnlyInBackup: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenHookScriptExists("$DEFAULT_CHECKOUT_HOOK_PATH.backup", FORWARDING_HOOK_CONTENT)
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = callIsOnlyInBackup)

                    then("git lists the post-checkout hook as registered in this clone") {
                        execution.scenario.shouldListLocalGitHook("post-checkout", POST_CHECKOUT_REGISTRATION_NAME)
                    }
                }
            }

            given("core.hooksPath names a directory with a checkout hook") {
                val existingHooksPath: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenGitHooksPathIs(EXISTING_HOOKS_DIRECTORY)
                        givenHookScriptExists(EXISTING_CHECKOUT_HOOK_PATH)
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = existingHooksPath)

                    then("it leaves core.hooksPath unchanged") {
                        execution.scenario.shouldHaveGitLocalConfig("core.hooksPath", EXISTING_HOOKS_DIRECTORY)
                    }

                    then("it leaves the existing hook unchanged") {
                        execution.scenario.requireWorkspaceFile(EXISTING_CHECKOUT_HOOK_PATH) shouldBe
                            EXISTING_CHECKOUT_HOOK_CONTENT
                    }
                }

                given("loadout init was run and then an output file was deleted") {
                    val outputFileIsMissing: ScenarioSeed =
                        existingHooksPath.andThen {
                            givenRepoInitializedInSharedMode()
                            givenOutputFileIsMissingAfterCommit()
                        }

                    action("git switches to a new branch") {
                        val execution by memoizedCapturedExecution(
                            seed = outputFileIsMissing,
                            capture = { runGit("rev-parse", "HEAD").stdout.trim() },
                        ) { runGit("switch", "-c", "registered-hooks") }

                        then("it regenerates the output files") {
                            execution.scenario.shouldHaveGeneratedFiles()
                        }

                        then("it still runs the existing hook with the arguments from git") {
                            execution.scenario.requireWorkspaceFile(CHECKOUT_ARGUMENTS_PATH) shouldBe
                                "${execution.captured}\n${execution.captured}\n1\n"
                        }
                    }
                }
            }

            given("the global git config sets core.hooksPath to a directory with a checkout hook") {
                val globalHooksPath: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenGlobalGitConfig("[core]\n\thooksPath = $EXISTING_HOOKS_DIRECTORY\n")
                        givenHookScriptExists(EXISTING_CHECKOUT_HOOK_PATH)
                    }

                given("loadout init was run and then an output file was deleted") {
                    val outputFileIsMissing: ScenarioSeed =
                        globalHooksPath.andThen {
                            givenRepoInitializedInSharedMode()
                            givenOutputFileIsMissingAfterCommit()
                        }

                    action("git switches to a new branch") {
                        val execution by memoizedExecution(seed = outputFileIsMissing) {
                            runGit("switch", "-c", "global-hooks")
                        }

                        then("it regenerates the output files") {
                            execution.scenario.shouldHaveGeneratedFiles()
                        }

                        then("it still runs the hook in the global directory") {
                            execution.scenario.pathExists(
                                execution.scenario.workspacePath(CHECKOUT_ARGUMENTS_PATH)
                            ) shouldBe true
                        }
                    }
                }
            }

            given("core.hooksPath names the directory of the Loadout launchers") {
                val launchersAreAlsoTheHooksDirectory: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenGitHooksPathIs(hooksDirectoryPath)
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = launchersAreAlsoTheHooksDirectory)

                    then("it leaves core.hooksPath unchanged") {
                        execution.scenario.shouldHaveGitLocalConfig("core.hooksPath", hooksDirectoryPath)
                    }
                }

                given("loadout init was run and then an output file was deleted") {
                    val outputFileIsMissing: ScenarioSeed =
                        launchersAreAlsoTheHooksDirectory.andThen {
                            givenRepoInitializedInSharedMode()
                            givenOutputFileIsMissingAfterCommit()
                        }

                    action("git switches to a new branch") {
                        val execution by memoizedExecution(seed = outputFileIsMissing) {
                            runGit("switch", "-c", "launcher-runs-twice")
                        }

                        then("it regenerates the output files") {
                            execution.scenario.shouldHaveGeneratedFiles()
                        }

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }
                    }
                }
            }

            given("the user's own hook is already named loadout-post-checkout in the local git config") {
                val nameIsTaken: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenLocalGitHookIsDefined(
                            registrationName = POST_CHECKOUT_REGISTRATION_NAME,
                            command = USER_HOOK_COMMAND,
                            event = "pre-push",
                        )
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = nameIsTaken)

                    then("it leaves the command of that hook unchanged") {
                        execution.scenario.shouldHaveGitLocalConfig(
                            "hook.$POST_CHECKOUT_REGISTRATION_NAME.command",
                            USER_HOOK_COMMAND,
                        )
                    }

                    then("it leaves the event of that hook unchanged") {
                        execution.scenario.shouldHaveGitLocalConfig(
                            "hook.$POST_CHECKOUT_REGISTRATION_NAME.event",
                            "pre-push",
                        )
                    }

                    then("it reports the conflict and how to replace that hook") {
                        execution.result.shouldContainInStderr(
                            "Did not register the post-checkout hook because the local Git config already defines " +
                                "a hook named 'loadout-post-checkout'. To replace it, run:\n" +
                                "  git config --local --remove-section hook.loadout-post-checkout\n" +
                                "  loadout init\n"
                        )
                    }

                    then("git lists the post-merge hook as registered in this clone") {
                        execution.scenario.shouldListLocalGitHook("post-merge", POST_MERGE_REGISTRATION_NAME)
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }

                given("loadout init was run and then that hook was removed as suggested") {
                    val nameIsFreeAgain: ScenarioSeed =
                        nameIsTaken.andThen {
                            givenRepoInitializedInSharedMode()
                            givenLocalGitHookWasRemoved(POST_CHECKOUT_REGISTRATION_NAME)
                        }

                    action("loadout init is run again") {
                        val execution by memoizedAction("init", seed = nameIsFreeAgain)

                        then("git lists the post-checkout hook as registered in this clone") {
                            execution.scenario.shouldListLocalGitHook("post-checkout", POST_CHECKOUT_REGISTRATION_NAME)
                        }
                    }
                }
            }

            given("the user's own hook is already named loadout-post-checkout in the global git config") {
                val nameIsTakenGlobally: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenGlobalGitConfig(
                            "[hook \"$POST_CHECKOUT_REGISTRATION_NAME\"]\n" +
                                "\tcommand = $USER_HOOK_COMMAND\n\tevent = post-checkout\n"
                        )
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = nameIsTakenGlobally)

                    then("it reports the conflict in the global git config") {
                        execution.result.shouldContainInStderr(
                            "Did not register the post-checkout hook because the global Git config already defines " +
                                "a hook named 'loadout-post-checkout'. " +
                                "Rename or remove that hook, then run 'loadout init'.\n"
                        )
                    }

                    then("it adds no local entry with that name") {
                        execution.scenario.shouldHaveGitLocalConfig(
                            "hook.$POST_CHECKOUT_REGISTRATION_NAME.command",
                            null
                        )
                    }
                }
            }

            given("the global git config disables the post-checkout hook") {
                val disabledGlobally: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenGlobalGitConfig("[hook \"$POST_CHECKOUT_REGISTRATION_NAME\"]\n\tenabled = false\n")
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = disabledGlobally)

                    then("it reports the setting and how to enable the hook in this clone") {
                        execution.result.shouldContainInStderr(
                            "The post-checkout hook is disabled because the global Git config sets " +
                                "hook.loadout-post-checkout.enabled to false. To turn it on, run:\n" +
                                "  git config --local --replace-all hook.loadout-post-checkout.enabled true\n" +
                                "  loadout init\n"
                        )
                    }

                    then("it registers no post-checkout hook") {
                        execution.scenario.shouldHaveGitLocalConfig(
                            "hook.$POST_CHECKOUT_REGISTRATION_NAME.command",
                            null
                        )
                    }

                    then("git lists the post-merge hook as registered in this clone") {
                        execution.scenario.shouldListLocalGitHook("post-merge", POST_MERGE_REGISTRATION_NAME)
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }

                given("the hook was enabled in this clone as suggested") {
                    val enabledLocally: ScenarioSeed =
                        disabledGlobally.andThen {
                            givenGitHookIsEnabledLocally(POST_CHECKOUT_REGISTRATION_NAME, enabled = true)
                        }

                    action("loadout init is run") {
                        val execution by memoizedAction("init", seed = enabledLocally)

                        then("git lists the post-checkout hook as registered in this clone") {
                            execution.scenario.shouldListLocalGitHook("post-checkout", POST_CHECKOUT_REGISTRATION_NAME)
                        }
                    }
                }
            }

            given("the local git config disables the post-checkout hook") {
                val disabledLocally: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenGitHookIsEnabledLocally(POST_CHECKOUT_REGISTRATION_NAME, enabled = false)
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = disabledLocally)

                    then("it registers no post-checkout hook") {
                        execution.scenario.shouldHaveGitLocalConfig(
                            "hook.$POST_CHECKOUT_REGISTRATION_NAME.command",
                            null,
                        )
                    }

                    then("it reports the setting") {
                        execution.result.shouldContainInStderr(
                            "The post-checkout hook is disabled because the local Git config sets " +
                                "hook.loadout-post-checkout.enabled to false."
                        )
                    }
                }
            }

            given("the setting that enables the post-checkout hook is not a boolean") {
                val malformedSetting: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenGlobalGitConfig("[hook \"$POST_CHECKOUT_REGISTRATION_NAME\"]\n\tenabled = maybe\n")
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = malformedSetting)

                    then("it reports the setting") {
                        execution.result.shouldContainInStderr("hook.loadout-post-checkout.enabled")
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("a hand-written CLAUDE.md exists and the git config is locked") {
                val registrationCannotBeSaved: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenHandWrittenAgentFileExists()
                        givenGitConfigIsLocked()
                    }

                action("loadout init is run with --adopt CLAUDE.md") {
                    val execution by memoizedAction(
                        "init",
                        "--adopt",
                        claudeFilePath,
                        seed = registrationCannotBeSaved,
                    )

                    then("it reports where it backed up CLAUDE.md") {
                        execution.result.shouldContainInStderr(
                            "Warning: Backed up CLAUDE.md to ${execution.scenario.requireBackupPath(claudeFilePath)}; "
                        )
                    }

                    then("it lists CLAUDE.md as generated") {
                        execution.result.shouldContainInStdout("  • CLAUDE.md\n")
                    }

                    listOf("post-checkout", "post-merge").forEach { event ->
                        then("it reports that it could not register the $event hook") {
                            execution.result.shouldContainInStderr("Could not register the $event hook: ")
                        }
                    }

                    then("it says how to try again") {
                        execution.result.shouldContainInStderr("Once that is fixed, run 'loadout init' again.\n")
                    }

                    then("it does not report success") {
                        execution.result.stdout shouldNotContain "Loadout initialized successfully!"
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                given("that command failed and then the git config was unlocked") {
                    val gitConfigIsUnlocked: ScenarioSeed =
                        registrationCannotBeSaved.andThen {
                            givenInitCouldNotRegisterGitHooks("init", "--adopt", claudeFilePath)
                            givenGitConfigIsUnlocked()
                        }

                    action("loadout init is run again") {
                        val execution by memoizedAction("init", seed = gitConfigIsUnlocked)

                        then("git lists the post-checkout hook as registered in this clone") {
                            execution.scenario.shouldListLocalGitHook("post-checkout", POST_CHECKOUT_REGISTRATION_NAME)
                        }

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }
                    }
                }
            }

            given("loadout init was run") {
                val initializedGitRepository: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenRepoInitializedInSharedMode()
                    }

                action("loadout init is run again") {
                    val execution by memoizedCapturedExecution(
                        seed = initializedGitRepository,
                        capture = { requireWorkspaceFile(GIT_CONFIG_FILE_PATH) },
                    ) { runCommand("init") }

                    then("it leaves the git config byte for byte unchanged") {
                        execution.scenario.requireWorkspaceFile(GIT_CONFIG_FILE_PATH) shouldBe execution.captured
                    }

                    then("it reports that both hooks are already registered") {
                        execution.result.shouldContainInStdout(
                            "  The post-checkout hook is already registered\n" +
                                "  The post-merge hook is already registered\n"
                        )
                    }
                }

                given("the registration of the post-checkout hook lost its event") {
                    val registrationIsIncomplete: ScenarioSeed =
                        initializedGitRepository.andThen {
                            givenLocalGitHookHasNoEvent(POST_CHECKOUT_REGISTRATION_NAME)
                        }

                    action("loadout init is run again") {
                        val execution by memoizedAction("init", seed = registrationIsIncomplete)

                        then("git lists the post-checkout hook as registered in this clone") {
                            execution.scenario.shouldListLocalGitHook("post-checkout", POST_CHECKOUT_REGISTRATION_NAME)
                        }

                        then("it reports that it registered the hook") {
                            execution.result.shouldContainInStdout("  Registered the post-checkout hook\n")
                        }
                    }
                }

                given("a launcher was edited and other scripts exist in .githooks") {
                    val launcherWasEdited: ScenarioSeed =
                        initializedGitRepository.andThen {
                            writeWorkspaceFile(postCheckoutHookPath, "#!/bin/sh\n# local edit\n")
                            writeWorkspaceFile(".githooks/custom/hook", "custom hook\n")
                            writeWorkspaceFile("$hooksDirectoryPath/custom-hook", "another custom hook\n")
                        }

                    action("loadout init is run again") {
                        val execution by memoizedAction("init", seed = launcherWasEdited)

                        then("it restores the launcher") {
                            execution.scenario.requireWorkspaceFile(postCheckoutHookPath) shouldNotContain "local edit"
                        }

                        then("it leaves the project's own script unchanged") {
                            execution.scenario.requireWorkspaceFile(".githooks/custom/hook") shouldBe "custom hook\n"
                        }

                        then("it leaves the script beside the launchers unchanged") {
                            execution.scenario.requireWorkspaceFile("$hooksDirectoryPath/custom-hook") shouldBe
                                "another custom hook\n"
                        }
                    }
                }

                given("the post-checkout hook was then disabled in this clone") {
                    val disabledLocally: ScenarioSeed =
                        initializedGitRepository.andThen {
                            givenGitHookIsEnabledLocally(POST_CHECKOUT_REGISTRATION_NAME, enabled = false)
                        }

                    action("loadout init is run again") {
                        val execution by memoizedCapturedExecution(
                            seed = disabledLocally,
                            capture = { requireWorkspaceFile(GIT_CONFIG_FILE_PATH) },
                        ) { runCommand("init") }

                        then("it reports the setting") {
                            execution.result.shouldContainInStderr(
                                "The post-checkout hook is disabled because the local Git config sets " +
                                    "hook.loadout-post-checkout.enabled to false."
                            )
                        }

                        then("it leaves the git config unchanged") {
                            execution.scenario.requireWorkspaceFile(GIT_CONFIG_FILE_PATH) shouldBe execution.captured
                        }

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }
                    }
                }

                given("the global git config then disabled the post-checkout hook") {
                    val disabledGlobally: ScenarioSeed =
                        initializedGitRepository.andThen {
                            givenGlobalGitConfig("[hook \"$POST_CHECKOUT_REGISTRATION_NAME\"]\n\tenabled = false\n")
                        }

                    action("loadout init is run again") {
                        val execution by memoizedAction("init", seed = disabledGlobally)

                        then("it reports the setting") {
                            execution.result.shouldContainInStderr(
                                "The post-checkout hook is disabled because the global Git config sets " +
                                    "hook.loadout-post-checkout.enabled to false."
                            )
                        }
                    }
                }

                given("a checkout hook from an earlier version of Loadout calls the launcher too") {
                    val earlierCallRemains: ScenarioSeed =
                        initializedGitRepository.andThen {
                            givenHookScriptExists(DEFAULT_CHECKOUT_HOOK_PATH, FORWARDING_HOOK_CONTENT)
                        }

                    action("loadout init is run again") {
                        val execution by memoizedAction("init", seed = earlierCallRemains)

                        then("it leaves that hook unchanged") {
                            execution.scenario.requireWorkspaceFile(DEFAULT_CHECKOUT_HOOK_PATH) shouldBe
                                FORWARDING_HOOK_CONTENT
                        }
                    }
                }

                given("nothing says which loadout to activate and the post-checkout hook was removed") {
                    val nothingToActivate: ScenarioSeed =
                        initializedGitRepository.andThen {
                            givenNoLoadoutCanBeSelected()
                            givenLocalGitHookWasRemoved(POST_CHECKOUT_REGISTRATION_NAME)
                        }

                    action("loadout init is run again") {
                        val execution by memoizedAction("init", seed = nothingToActivate)

                        then("git lists the post-checkout hook as registered in this clone") {
                            execution.scenario.shouldListLocalGitHook("post-checkout", POST_CHECKOUT_REGISTRATION_NAME)
                        }
                    }
                }
            }
        }
    }
})
