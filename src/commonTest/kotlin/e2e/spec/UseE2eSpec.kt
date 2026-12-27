@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import cli.Constants
import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.claudeFilePath
import e2e.support.firstFragmentContent
import e2e.support.firstFragmentPath
import e2e.support.givenCurrentLoadoutIsSet
import e2e.support.givenDirectoryIsReadOnly
import e2e.support.givenValidLoadout
import e2e.support.requireWorkspaceFile
import e2e.support.secondFragmentContent
import e2e.support.secondFragmentPath
import e2e.support.shouldContainInOutput
import e2e.support.shouldContainInStderr
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveActiveLoadoutName
import e2e.support.shouldHaveBodyAfterGuidance
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveGeneratedFiles
import e2e.support.shouldHaveNoBackups
import e2e.support.shouldNotHaveGeneratedFiles
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

class UseE2eSpec : E2eBehaviorSuite({
    context("loadout use spec") {
        given("the specified loadout is invalid") {
            action("loadout use is run") {
                val execution by memoizedAction("use", "missing")

                then("it outputs that the specified loadout was not found") {
                    execution.result.shouldContainInOutput("Loadout 'missing' not found")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            given("another loadout is currently active") {
                val invalidLoadoutWithCurrent: ScenarioSeed = {
                    givenCurrentLoadoutIsSet(
                        name = "current",
                        fragments = listOf(secondFragmentPath to secondFragmentContent)
                    )
                }

                action("loadout use is run") {
                    val execution by memoizedAction(
                        "use",
                        "missing",
                        seed = invalidLoadoutWithCurrent
                    )

                    then("it does not change the current loadout") {
                        execution.scenario.shouldHaveActiveLoadoutName("current")
                    }
                }
            }
        }

        given("the specified loadout is valid") {
            val validLoadout: ScenarioSeed = {
                givenValidLoadout(name = "alpha", fragments = listOf(firstFragmentPath to firstFragmentContent))
            }

            action("loadout use is run") {
                val execution by memoizedAction("use", "alpha", seed = validLoadout)

                then("it composes that loadout") {
                    execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                }

                then("it marks that loadout as current") {
                    execution.scenario.shouldHaveActiveLoadoutName("alpha")
                }

                then("it does not create repository settings") {
                    execution.scenario.readRepositorySettings().shouldBeNull()
                }

                then("it writes CLAUDE.md, AGENTS.md, and GEMINI.md") {
                    execution.scenario.shouldHaveGeneratedFiles()
                }
            }

            given("a directory occupies the local state path") {
                val localStatePathIsDirectory: ScenarioSeed =
                    validLoadout.andThen {
                        createWorkspaceDirectory(Constants.LOCAL_LOADOUT_STATE_FILE)
                    }

                action("loadout use is run") {
                    val execution by memoizedAction("use", "alpha", seed = localStatePathIsDirectory)

                    then("it reports that it could not back up the local state") {
                        execution.result.shouldContainInStderr(
                            "Could not back up .loadout.local.json, so no output files were changed: "
                        )
                    }

                    then("it does not write CLAUDE.md, AGENTS.md, or GEMINI.md") {
                        execution.scenario.shouldNotHaveGeneratedFiles()
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("the workspace directory is read-only") {
                val workspaceIsReadOnly: ScenarioSeed =
                    validLoadout.andThen {
                        givenDirectoryIsReadOnly(".")
                    }

                action("loadout use is run") {
                    val execution by memoizedAction("use", "alpha", seed = workspaceIsReadOnly)

                    then("it reports the failed save once") {
                        execution.result.stderr.lines().count { line ->
                            line.startsWith("Failed to write local state file: Cannot write file: .loadout.local.json")
                        } shouldBe 1
                    }

                    then("it reports that no output files were changed") {
                        execution.result.shouldContainInStderr("No output files were changed.\n")
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            action("loadout use is run with --std-out") {
                val execution by memoizedAction("use", "alpha", "--std-out", seed = validLoadout)

                then("it prints the composed content") {
                    execution.result.shouldContainInStdout(firstFragmentContent)
                }

                then("it does not write CLAUDE.md, AGENTS.md, or GEMINI.md") {
                    execution.scenario.shouldNotHaveGeneratedFiles()
                }
            }

            given("another loadout is currently active") {
                val validLoadoutWithCurrent: ScenarioSeed =
                    validLoadout.andThen {
                        givenCurrentLoadoutIsSet(
                            name = "current",
                            fragments = listOf(secondFragmentPath to secondFragmentContent)
                        )
                    }

                action("loadout use is run with --std-out") {
                    val execution by memoizedAction("use", "alpha", "--std-out", seed = validLoadoutWithCurrent)

                    then("it does not change the current loadout") {
                        execution.scenario.shouldHaveActiveLoadoutName("current")
                    }

                    then("it leaves the generated body unchanged") {
                        execution.scenario.shouldHaveBodyAfterGuidance(secondFragmentContent)
                    }
                }
            }
        }

        given("the current loadout has the same content as the specified loadout") {
            val currentLoadoutMatchesSpecifiedContent: ScenarioSeed = {
                givenCurrentLoadoutIsSet(name = "alpha")
                givenValidLoadout(name = "clone", fragments = listOf(firstFragmentPath to firstFragmentContent))
            }

            action("loadout use is run") {
                val execution by memoizedAction("use", "clone", seed = currentLoadoutMatchesSpecifiedContent)

                then("it names the specified loadout in the header") {
                    execution.scenario.requireWorkspaceFile(claudeFilePath) shouldContain "<!-- Loadout: clone -->"
                }

                then("it keeps the composed body") {
                    execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                }

                then("it creates no backup") {
                    execution.scenario.shouldHaveNoBackups()
                }
            }
        }

        given("composing the specified loadout fails") {
            action("loadout use is run") {
                val execution by memoizedAction(
                    "use",
                    "broken",
                    seed = {
                        seedLoadout(name = "broken", fragments = listOf(firstFragmentPath))
                    }
                )

                then("it outputs the composition error") {
                    execution.result.shouldContainInOutput("Fragment not found: $firstFragmentPath")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }
        }
    }
})
