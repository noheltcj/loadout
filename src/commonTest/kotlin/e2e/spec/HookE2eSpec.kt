@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import domain.entity.RepositorySettings
import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.architectFragmentPath
import e2e.support.claudeFilePath
import e2e.support.givenBranchChangesFragment
import e2e.support.givenCurrentLoadoutWasSynced
import e2e.support.givenFragmentWasLinked
import e2e.support.givenGitRepositoryExists
import e2e.support.givenHookScriptExists
import e2e.support.givenLoadoutBinaryIsMissing
import e2e.support.givenLoadoutBinaryIsOnlyInHomeLocalBin
import e2e.support.givenLoadoutBinaryIsOnlyOnThePath
import e2e.support.givenOutputFileWasEdited
import e2e.support.givenRepoInitializedInSharedMode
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
        given("a shared git repository with a linked fragment has been initialized, synced, and committed") {
            val initializedSharedGitRepository: ScenarioSeed = {
                givenGitRepositoryExists()
                givenRepoInitializedInSharedMode()
                seedFragment(architectFragmentPath, INITIAL_FRAGMENT_CONTENT)
                givenFragmentWasLinked(architectFragmentPath, loadoutName = "default")
                givenCurrentLoadoutWasSynced()
                writeWorkspaceFile("tracked.txt", "tracked\n")
                commitAllFiles("initial commit")
            }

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
                        givenBranchChangesFragment("updated", architectFragmentPath, updatedContent)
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
                        givenBranchChangesFragment("feature", architectFragmentPath, mergedContent)
                    }

                action("git merge is run for that branch") {
                    val execution by memoizedExecution(seed = featureBranchChangesActiveFragmentContent) {
                        runGit("merge", "--no-edit", "feature")
                    }

                    then("it refreshes the generated prompt files after the merge") {
                        execution.scenario.requireBodyAfterGuidance() shouldBe mergedContent
                    }
                }

                given("CLAUDE.md was edited") {
                    val syncWillBeBlocked: ScenarioSeed =
                        featureBranchChangesActiveFragmentContent.andThen {
                            givenOutputFileWasEdited(claudeFilePath)
                        }

                    action("git merge is run for that branch") {
                        val execution by memoizedCapturedExecution(
                            seed = syncWillBeBlocked,
                            capture = { requireWorkspaceFile(claudeFilePath) },
                        ) { runGit("merge", "--no-edit", "feature") }

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }

                        then("it reports the conflict") {
                            execution.result.shouldContainInStderr(
                                "CLAUDE.md: it was edited after Loadout generated it"
                            )
                        }

                        then("it preserves the edit") {
                            execution.scenario.requireWorkspaceFile(claudeFilePath) shouldBe execution.captured
                        }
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

            given("the repository default loadout does not exist") {
                val repositoryDefaultLoadoutIsMissing: ScenarioSeed =
                    initializedSharedGitRepository.andThen {
                        writeRepositorySettings(RepositorySettings(defaultLoadoutName = "missing"))
                    }

                action("git switch is run") {
                    val execution by memoizedExecution(seed = repositoryDefaultLoadoutIsMissing) {
                        runGit("switch", "-c", "invalid-default")
                    }

                    then("it preserves git success") {
                        execution.result.shouldHaveExitCode(0)
                    }

                    then("it names the missing loadout") {
                        execution.result.shouldContainInStderr("missing")
                    }

                    then("it points to the messages that sync already printed") {
                        execution.result.shouldContainInStderr(
                            "Loadout 'missing' not found\n[Loadout] Auto-sync did not finish. See the messages above.\n"
                        )
                    }
                }
            }

            given("the current branch has no launchers") {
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

            given("LOADOUT_BIN names a missing file") {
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

            given("loadout is only on the PATH, LOADOUT_BIN is not set, and CLAUDE.md was deleted") {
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

            given("loadout is only in ~/.local/bin and CLAUDE.md was deleted") {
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

            given("the post-checkout launcher fails") {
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
        }
    }
})
