@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import cli.Constants
import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.defaultOutputFilePaths
import e2e.support.firstFragmentContent
import e2e.support.firstFragmentPath
import e2e.support.givenCurrentLoadoutIsSet
import e2e.support.givenDirectoryIsReadOnly
import e2e.support.givenLoadoutWasRemoved
import e2e.support.givenTwoLoadoutsExistAndAlphaIsCurrent
import e2e.support.readManagedPaths
import e2e.support.secondFragmentContent
import e2e.support.shouldContainInOutput
import e2e.support.shouldContainInStderr
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveActiveLoadoutName
import e2e.support.shouldHaveBodyAfterGuidance
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveNoBackups
import e2e.support.shouldHaveNoUnexpectedStderr
import e2e.support.shouldHaveRepositoryDefaultLoadoutName
import e2e.support.shouldNotHaveStaleWarning
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

class RemoveE2eSpec : E2eBehaviorSuite({
    context("loadout remove spec") {
        action("loadout remove is run without a name") {
            val execution by memoizedAction("remove")

            then("it exits with result 1") {
                execution.result.shouldHaveExitCode(1)
            }

            then("it outputs usage guidance for the missing name argument") {
                execution.result.shouldContainInOutput("Usage:")
            }
        }

        action("loadout remove is run with an empty name") {
            val execution by memoizedAction("remove", "")

            then("it outputs the validation error") {
                execution.result.shouldContainInOutput("Validation error")
            }

            then("it exits with result 1") {
                execution.result.shouldHaveExitCode(1)
            }
        }

        action("loadout remove is run for a loadout that does not exist") {
            val execution by memoizedAction("remove", "missing")

            then("it outputs that the specified loadout was not found") {
                execution.result.shouldContainInOutput("Loadout 'missing' not found")
            }

            then("it exits with result 1") {
                execution.result.shouldHaveExitCode(1)
            }
        }

        given("two loadouts exist and alpha is current") {
            val alphaIsCurrent: ScenarioSeed = {
                givenTwoLoadoutsExistAndAlphaIsCurrent()
            }

            action("loadout remove is run with Alpha") {
                val execution by memoizedAction("remove", "Alpha", seed = alphaIsCurrent)

                then("it reports that no loadout has that exact name") {
                    execution.result.shouldContainInStderr("Loadout 'Alpha' not found")
                }

                then("it keeps the alpha definition") {
                    execution.scenario.readLoadout("alpha").shouldNotBeNull()
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            action("loadout remove is run with beta") {
                val execution by memoizedAction("remove", "beta", seed = alphaIsCurrent)

                then("it removes the requested loadout definition") {
                    execution.scenario.readLoadout("beta").shouldBeNull()
                }

                then("it keeps the current loadout selection unchanged") {
                    execution.scenario.shouldHaveActiveLoadoutName("alpha")
                }

                then("it does not rewrite the existing generated files") {
                    execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                }

                then("it reports that the loadout was removed") {
                    execution.result.shouldContainInStdout("Removed loadout 'beta'")
                }
            }

            action("loadout remove is run with alpha") {
                val execution by memoizedAction("remove", "alpha", seed = alphaIsCurrent)

                then("it removes the loadout definition") {
                    execution.scenario.readLoadout("alpha").shouldBeNull()
                }

                then("it keeps the other loadout definition") {
                    execution.scenario.readLoadout("beta").shouldNotBeNull()
                }

                then("it clears the current loadout") {
                    execution.scenario.shouldHaveActiveLoadoutName(null)
                }

                then("it keeps the records of the generated files") {
                    execution.scenario.readManagedPaths().shouldContainExactly(defaultOutputFilePaths)
                }

                then("it leaves repository settings untouched") {
                    execution.scenario.shouldHaveRepositoryDefaultLoadoutName(null)
                }

                then("it leaves the generated files untouched") {
                    execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                }

                then("it reports that the current selection was cleared") {
                    execution.result.shouldContainInStdout("Cleared the current loadout selection.")
                }
            }

            given(".loadouts is read-only") {
                val alphaCannotBeDeleted: ScenarioSeed =
                    alphaIsCurrent.andThen {
                        givenDirectoryIsReadOnly(Constants.LOADOUTS_DIR)
                    }

                action("loadout remove is run with alpha") {
                    val execution by memoizedAction("remove", "alpha", seed = alphaCannotBeDeleted)

                    then("it keeps alpha as the current loadout") {
                        execution.scenario.shouldHaveActiveLoadoutName("alpha")
                    }

                    then("it keeps the records of the generated files") {
                        execution.scenario.readManagedPaths().shouldContainExactly(defaultOutputFilePaths)
                    }

                    then("it reports that it could not delete the definition") {
                        execution.result.stderr shouldBe "Failed to delete file: .loadouts/alpha.json\n"
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("alpha was then removed") {
                val alphaWasRemoved: ScenarioSeed =
                    alphaIsCurrent.andThen {
                        givenLoadoutWasRemoved("alpha")
                    }

                action("loadout is run without a subcommand") {
                    val execution by memoizedAction(seed = alphaWasRemoved)

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }

                    then("it outputs that no current loadout is set") {
                        execution.result.stdout.shouldContain("No current loadout set.")
                    }
                }

                action("loadout list is run") {
                    val execution by memoizedAction("list", seed = alphaWasRemoved)

                    then("it prints no stale output warning") {
                        execution.result.shouldNotHaveStaleWarning()
                    }
                }

                action("loadout use is run with beta") {
                    val execution by memoizedAction("use", "beta", seed = alphaWasRemoved)

                    then("it replaces the generated files") {
                        execution.scenario.shouldHaveBodyAfterGuidance(secondFragmentContent)
                    }

                    then("it creates no backup") {
                        execution.scenario.shouldHaveNoBackups()
                    }

                    then("it prints nothing to stderr") {
                        execution.result.shouldHaveNoUnexpectedStderr()
                    }
                }
            }
        }

        given("the current loadout is the only loadout") {
            val onlyLoadoutIsCurrent: ScenarioSeed = {
                givenCurrentLoadoutIsSet(
                    name = "alpha",
                    fragments = listOf(firstFragmentPath to firstFragmentContent)
                )
            }

            action("loadout remove is run for that loadout") {
                val execution by memoizedAction("remove", "alpha", seed = onlyLoadoutIsCurrent)

                then("it removes the last remaining loadout") {
                    execution.scenario.readLoadout("alpha").shouldBeNull()
                }
            }

            given("that loadout was then removed") {
                val onlyLoadoutWasRemoved: ScenarioSeed =
                    onlyLoadoutIsCurrent.andThen {
                        givenLoadoutWasRemoved("alpha")
                    }

                action("loadout list is run") {
                    val execution by memoizedAction("list", seed = onlyLoadoutWasRemoved)

                    then("it outputs the empty-state message") {
                        execution.result.stdout.shouldContain("No loadouts found.")
                    }
                }
            }
        }
    }
})
