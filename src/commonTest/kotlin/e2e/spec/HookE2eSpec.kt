@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import domain.entity.RepositorySettings
import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.architectFragmentPath
import e2e.support.claudeFilePath
import e2e.support.givenGitRepositoryExists
import e2e.support.givenHookScriptExists
import e2e.support.givenLoadoutBinaryIsMissing
import e2e.support.givenLoadoutBinaryIsOnlyInHomeLocalBin
import e2e.support.givenLoadoutBinaryIsOnlyOnThePath
import e2e.support.givenOutputFileWasEdited
import e2e.support.postCheckoutHookPath
import e2e.support.postMergeHookPath
import e2e.support.requireBodyAfterGuidance
import e2e.support.requireWorkspaceFile
import e2e.support.shouldContainInStderr
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveGeneratedFiles
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain

private const val INITIAL_FRAGMENT_CONTENT = "## Initial Architect\n\nInitial hook sync guidance"

class HookE2eSpec : E2eBehaviorSuite({
    context("loadout hook auto-sync spec") {
        val initializedSharedGitRepository: ScenarioSeed = {
            givenGitRepositoryExists()
            runCommand("init")
            writeWorkspaceFile(architectFragmentPath, INITIAL_FRAGMENT_CONTENT)
            runCommand("fragment", "link", architectFragmentPath, "--to", "default")
            runCommand("sync")
            writeWorkspaceFile("tracked.txt", "tracked\n")
            commitAllFiles("initial commit")
        }

        given("a shared git repository has been initialized and committed") {
            action("git worktree add is run for a new branch") {
                val execution by memoizedExecution(seed = initializedSharedGitRepository) {
                    runGit("worktree", "add", "-b", "prompt-sync", workspacePath("worktrees/prompt-sync"))
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }

                then("it generates prompt files in the new worktree") {
                    val worktreeDirectory = execution.scenario.workspacePath("worktrees/prompt-sync")
                    execution.scenario.shouldHaveGeneratedFiles(directory = worktreeDirectory)
                }

                then("it records the resolved current loadout in the new worktree config") {
                    val worktreeDirectory = execution.scenario.workspacePath("worktrees/prompt-sync")
                    execution.scenario.readLocalLoadoutState(worktreeDirectory).activeLoadoutName shouldBe
                        "default"
                }
            }

            given("another branch changes the active fragment content") {
                val updatedContent = "## Updated Architect\n\nBranch-specific hook sync guidance"
                val updatedBranchChangesActiveFragmentContent: ScenarioSeed =
                    initializedSharedGitRepository.andThen {
                        runGit("switch", "-c", "updated").shouldHaveExitCode(0)
                        writeWorkspaceFile(architectFragmentPath, updatedContent)
                        commitAllFiles("updated fragment")
                        runGit("switch", "-").shouldHaveExitCode(0)
                    }

                action("git switch is run to that branch") {
                    val execution by memoizedExecution(seed = updatedBranchChangesActiveFragmentContent) {
                        runGit("switch", "updated")
                    }

                    then("it refreshes the generated prompt files for the checked out branch") {
                        execution.scenario.requireBodyAfterGuidance() shouldBe updatedContent
                    }
                }
            }

            given("a feature branch changes the active fragment content") {
                val mergedContent = "## Merged Architect\n\nMerged hook sync guidance"
                val featureBranchChangesActiveFragmentContent: ScenarioSeed =
                    initializedSharedGitRepository.andThen {
                        runGit("switch", "-c", "feature").shouldHaveExitCode(0)
                        writeWorkspaceFile(architectFragmentPath, mergedContent)
                        commitAllFiles("feature fragment update")
                        runGit("switch", "-").shouldHaveExitCode(0)
                    }

                action("git merge is run after that branch is merged") {
                    val execution by memoizedExecution(seed = featureBranchChangesActiveFragmentContent) {
                        runGit("merge", "--no-edit", "feature")
                    }

                    then("it refreshes the generated prompt files after the merge") {
                        execution.scenario.requireBodyAfterGuidance() shouldBe mergedContent
                    }
                }
            }

            given("CLAUDE.md was deleted") {
                val claudeFileWasDeleted: ScenarioSeed =
                    initializedSharedGitRepository.andThen {
                        deleteWorkspaceFile(claudeFilePath)
                    }

                action("git checkout is run for a tracked file only") {
                    val execution by memoizedExecution(seed = claudeFileWasDeleted) {
                        runGit("checkout", "HEAD", "--", "tracked.txt")
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }

                    then("it does not regenerate prompt files for a file checkout event") {
                        execution.scenario.readGeneratedFile(claudeFilePath) shouldBe null
                    }
                }
            }
        }

        given("a shared git repository with an invalid repo default loadout") {
            val sharedGitRepositoryWithInvalidRepoDefaultLoadout: ScenarioSeed =
                initializedSharedGitRepository.andThen {
                    writeRepositorySettings(RepositorySettings(defaultLoadoutName = "missing"))
                }

            action("git switch is run") {
                val execution by memoizedExecution(
                    seed = sharedGitRepositoryWithInvalidRepoDefaultLoadout
                ) {
                    runGit("switch", "-c", "invalid-default")
                }

                then("it preserves git success") {
                    execution.result.shouldHaveExitCode(0)
                }

                then("it reports one concise hook failure diagnostic") {
                    execution.result.shouldContainInStderr("missing")
                }

                then("it points to the messages that sync already printed") {
                    execution.result.shouldContainInStderr(
                        "Loadout 'missing' not found\n[Loadout] Auto-sync did not finish. See the messages above.\n"
                    )
                }
            }
        }

        given("a shared git repository on a branch without the launchers") {
            val launchersAreMissing: ScenarioSeed =
                initializedSharedGitRepository.andThen {
                    deleteWorkspaceFile(postCheckoutHookPath)
                    deleteWorkspaceFile(postMergeHookPath)
                    commitAllFiles("remove the launchers")
                }

            action("git switches to a new branch") {
                val execution by memoizedExecution(seed = launchersAreMissing) {
                    runGit("switch", "-c", "without-launchers")
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }

                then("it prints nothing about Loadout") {
                    execution.result.output.lowercase() shouldNotContain "loadout"
                }
            }
        }

        given("a shared git repository whose LOADOUT_BIN names a missing file") {
            val loadoutBinaryIsMissing: ScenarioSeed =
                initializedSharedGitRepository.andThen {
                    givenLoadoutBinaryIsMissing("/missing/loadout")
                }

            action("git switches to a new branch") {
                val execution by memoizedExecution(seed = loadoutBinaryIsMissing) {
                    runGit("switch", "-c", "missing-binary")
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }

                then("it names the missing file and how to fix it") {
                    execution.result.shouldContainInStderr(
                        "[Loadout] Could not find '/missing/loadout', so the output files were not synced.\n" +
                            "[Loadout] Add 'loadout' to your PATH, or set LOADOUT_BIN to its absolute path.\n"
                    )
                }
            }
        }

        given("a shared git repository with loadout on the PATH, no LOADOUT_BIN and no CLAUDE.md") {
            val loadoutIsOnlyOnThePath: ScenarioSeed =
                initializedSharedGitRepository.andThen {
                    givenLoadoutBinaryIsOnlyOnThePath()
                    deleteWorkspaceFile(claudeFilePath)
                }

            action("git switches to a new branch") {
                val execution by memoizedExecution(seed = loadoutIsOnlyOnThePath) {
                    runGit("switch", "-c", "loadout-on-path")
                }

                then("it regenerates CLAUDE.md") {
                    execution.scenario.requireBodyAfterGuidance() shouldBe INITIAL_FRAGMENT_CONTENT
                }
            }
        }

        given("a shared git repository with loadout only in ~/.local/bin and no CLAUDE.md") {
            val loadoutIsOnlyInHomeLocalBin: ScenarioSeed =
                initializedSharedGitRepository.andThen {
                    givenLoadoutBinaryIsOnlyInHomeLocalBin()
                    deleteWorkspaceFile(claudeFilePath)
                }

            action("git switches to a new branch") {
                val execution by memoizedExecution(seed = loadoutIsOnlyInHomeLocalBin) {
                    runGit("switch", "-c", "loadout-in-home")
                }

                then("it regenerates CLAUDE.md") {
                    execution.scenario.requireBodyAfterGuidance() shouldBe INITIAL_FRAGMENT_CONTENT
                }
            }
        }

        given("a shared git repository whose post-checkout launcher fails") {
            val launcherFails: ScenarioSeed =
                initializedSharedGitRepository.andThen {
                    givenHookScriptExists(postCheckoutHookPath, "#!/bin/sh\nexit 1\n")
                }

            action("git switches to a new branch") {
                val execution by memoizedExecution(seed = launcherFails) {
                    runGit("switch", "-c", "failing-launcher")
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }
            }
        }

        given("a feature branch changes the fragment and CLAUDE.md was edited") {
            val syncWillBeBlocked: ScenarioSeed =
                initializedSharedGitRepository.andThen {
                    runGit("switch", "-c", "feature").shouldHaveExitCode(0)
                    writeWorkspaceFile(architectFragmentPath, "## Feature Architect")
                    commitAllFiles("feature fragment update")
                    runGit("switch", "-").shouldHaveExitCode(0)
                    givenOutputFileWasEdited(claudeFilePath)
                }

            action("git merges the feature branch") {
                val execution by memoizedCapturedExecution(
                    seed = syncWillBeBlocked,
                    capture = { requireWorkspaceFile(claudeFilePath) },
                ) { runGit("merge", "--no-edit", "feature") }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }

                then("it reports the conflict") {
                    execution.result.shouldContainInStderr("CLAUDE.md: it was edited after Loadout generated it")
                }

                then("it preserves the edit") {
                    execution.scenario.requireWorkspaceFile(claudeFilePath) shouldBe execution.captured
                }
            }
        }
    }
})
