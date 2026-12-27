@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.firstFragmentPath
import e2e.support.givenCurrentLoadoutFragmentWasChanged
import e2e.support.givenCurrentLoadoutIsSet
import e2e.support.givenLoadoutDefinitionWasDeleted
import e2e.support.givenTwoValidLoadoutsExist
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveStaleWarning
import e2e.support.shouldNotHaveStaleWarning
import io.kotest.matchers.string.shouldContain

class ListE2eSpec : E2eBehaviorSuite({
    context("loadout list spec") {
        action("loadout list is run") {
            val execution by memoizedAction("list")

            then("it outputs the empty-state message") {
                execution.result.stdout.shouldContain("No loadouts found.")
            }

            then("it exits with result 0") {
                execution.result.shouldHaveExitCode(0)
            }
        }

        given("loadouts exist") {
            val loadoutsExist: ScenarioSeed = {
                givenTwoValidLoadoutsExist()
            }

            action("loadout list is run") {
                val execution by memoizedAction("list", seed = loadoutsExist)

                then("it outputs every loadout name") {
                    execution.result.shouldContainInStdout("alpha", "beta")
                }

                then("it outputs each loadout's fragment count") {
                    execution.result.shouldContainInStdout("Fragments: 1")
                }

                then("it outputs each description when present") {
                    execution.result.shouldContainInStdout("Alpha loadout", "Beta loadout")
                }
            }

            action("loadout list is run with --verbose") {
                val execution by memoizedAction("list", "--verbose", seed = loadoutsExist)

                then("it lists fragment paths under each loadout") {
                    execution.result.stdout.shouldContain(firstFragmentPath)
                }
            }

            given("another loadout has a name that starts with a hyphen") {
                val loadoutNameStartsWithHyphen: ScenarioSeed =
                    loadoutsExist.andThen {
                        seedLoadout("-gamma")
                    }

                action("loadout list is run") {
                    val execution by memoizedAction("list", seed = loadoutNameStartsWithHyphen)

                    then("it reports the loadout file and the name rule") {
                        execution.result.stderr shouldContain
                            Regex("Invalid loadout \\.loadouts/-gamma\\.json: .*must not start with a hyphen")
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }
        }

        given("a current loadout is set") {
            val currentLoadoutIsSet: ScenarioSeed = {
                givenCurrentLoadoutIsSet(name = "alpha")
            }

            given("its fragment has changed since the last composition") {
                val fragmentWasChanged: ScenarioSeed =
                    currentLoadoutIsSet.andThen {
                        givenCurrentLoadoutFragmentWasChanged()
                    }

                action("loadout list is run") {
                    val execution by memoizedAction("list", seed = fragmentWasChanged)

                    then("it lists the available loadouts") {
                        execution.result.stdout.shouldContain("Available loadouts:")
                    }

                    then("it warns that the current loadout is not synchronized") {
                        execution.result.shouldHaveStaleWarning()
                    }
                }
            }

            given("its definition was deleted") {
                val definitionWasDeleted: ScenarioSeed =
                    currentLoadoutIsSet.andThen {
                        givenLoadoutDefinitionWasDeleted("alpha")
                    }

                action("loadout list is run") {
                    val execution by memoizedAction("list", seed = definitionWasDeleted)

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }

                    then("it does not emit a misleading synchronization warning for a loadout that no longer exists") {
                        execution.result.shouldNotHaveStaleWarning()
                    }
                }
            }
        }
    }
})
