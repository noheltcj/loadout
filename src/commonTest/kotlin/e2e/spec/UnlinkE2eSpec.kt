@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.firstFragmentContent
import e2e.support.firstFragmentPath
import e2e.support.givenCurrentLoadoutIsSet
import e2e.support.givenFragmentWasUnlinked
import e2e.support.givenValidLoadout
import e2e.support.secondFragmentContent
import e2e.support.secondFragmentPath
import e2e.support.shouldContainInOutput
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveActiveLoadoutName
import e2e.support.shouldHaveBodyAfterGuidance
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveLoadoutFragments
import e2e.support.shouldHaveStaleWarning

class UnlinkE2eSpec : E2eBehaviorSuite({
    context("loadout fragment unlink spec") {
        given("the requested fragment path exists in the workspace") {
            val requestedFragmentExists: ScenarioSeed = {
                seedFragment(firstFragmentPath, firstFragmentContent)
            }

            action("loadout fragment unlink is run without --from") {
                val execution by memoizedAction(
                    "fragment",
                    "unlink",
                    firstFragmentPath,
                    seed = requestedFragmentExists
                )

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }

                then("it outputs parser guidance for the missing --from option") {
                    execution.result.shouldContainInOutput("--from")
                }
            }

            action("loadout fragment unlink is run with --from referencing a missing loadout") {
                val execution by memoizedAction(
                    "fragment",
                    "unlink",
                    firstFragmentPath,
                    "--from",
                    "missing",
                    seed = requestedFragmentExists
                )

                then("it outputs that the specified loadout was not found") {
                    execution.result.shouldContainInOutput("Loadout 'missing' not found")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            action("loadout fragment unlink is run with an empty --from value") {
                val execution by memoizedAction(
                    "fragment",
                    "unlink",
                    firstFragmentPath,
                    "--from",
                    "",
                    seed = requestedFragmentExists
                )

                then("it outputs the validation error") {
                    execution.result.shouldContainInOutput("Validation error")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }
        }

        given("a target loadout links the requested fragment and is not current") {
            val targetLinksRequestedFragment: ScenarioSeed = {
                givenValidLoadout(name = "target")
            }

            action("loadout fragment unlink is run for a fragment that is not in the target loadout") {
                val execution by memoizedAction(
                    "fragment",
                    "unlink",
                    secondFragmentPath,
                    "--from",
                    "target",
                    seed = targetLinksRequestedFragment
                )

                then("it outputs a fragment-not-in-loadout error") {
                    execution.result.shouldContainInOutput("is not in loadout")
                }

                then("it does not change the loadout definition") {
                    execution.scenario.shouldHaveLoadoutFragments("target", listOf(firstFragmentPath))
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            action("loadout fragment unlink is run for the only fragment in the target loadout") {
                val execution by memoizedAction(
                    "fragment",
                    "unlink",
                    firstFragmentPath,
                    "--from",
                    "target",
                    seed = targetLinksRequestedFragment
                )

                then("it reports that the loadout is now empty") {
                    execution.result.shouldContainInStdout("Loadout is now empty.")
                }
            }

            given("the target loadout also links a second fragment") {
                val targetLinksTwoFragments: ScenarioSeed =
                    targetLinksRequestedFragment.andThen {
                        seedFragment(secondFragmentPath, secondFragmentContent)
                        seedLoadout(name = "target", fragments = listOf(firstFragmentPath, secondFragmentPath))
                    }

                action("loadout fragment unlink is run with a ./ prefixed path matching a stored fragment") {
                    val execution by memoizedAction(
                        "fragment",
                        "unlink",
                        "./$firstFragmentPath",
                        "--from",
                        "target",
                        seed = targetLinksTwoFragments
                    )

                    then("it removes the fragment using the normalized path") {
                        execution.scenario.shouldHaveLoadoutFragments("target", listOf(secondFragmentPath))
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }

                given("another loadout is current") {
                    val anotherLoadoutIsCurrent: ScenarioSeed =
                        targetLinksTwoFragments.andThen {
                            givenCurrentLoadoutIsSet(
                                name = "current",
                                fragments = listOf(secondFragmentPath to secondFragmentContent)
                            )
                        }

                    action("loadout fragment unlink is run") {
                        val execution by memoizedAction(
                            "fragment",
                            "unlink",
                            firstFragmentPath,
                            "--from",
                            "target",
                            seed = anotherLoadoutIsCurrent
                        )

                        then("it removes the fragment from the loadout") {
                            execution.scenario.shouldHaveLoadoutFragments("target", listOf(secondFragmentPath))
                        }

                        then("it outputs the remaining fragment list") {
                            execution.result.shouldContainInStdout(secondFragmentPath)
                        }

                        then("it does not change the current loadout") {
                            execution.scenario.shouldHaveActiveLoadoutName("current")
                        }
                    }
                }

                given("the target loadout stores the requested fragment with a ./ prefix") {
                    val storedPathHasLegacyPrefix: ScenarioSeed =
                        targetLinksTwoFragments.andThen {
                            seedLoadout(
                                name = "target",
                                fragments = listOf("./$firstFragmentPath", secondFragmentPath)
                            )
                        }

                    action("loadout fragment unlink is run without the prefix") {
                        val execution by memoizedAction(
                            "fragment",
                            "unlink",
                            firstFragmentPath,
                            "--from",
                            "target",
                            seed = storedPathHasLegacyPrefix
                        )

                        then("it removes the fragment even when the stored path uses the legacy prefix") {
                            execution.scenario.shouldHaveLoadoutFragments("target", listOf(secondFragmentPath))
                        }

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }
                    }
                }
            }
        }

        given("the current loadout links two fragments") {
            val currentLoadoutLinksTwoFragments: ScenarioSeed = {
                givenCurrentLoadoutIsSet(
                    name = "alpha",
                    fragments =
                    listOf(
                        firstFragmentPath to firstFragmentContent,
                        secondFragmentPath to secondFragmentContent
                    )
                )
            }

            action("loadout fragment unlink is run for one of them") {
                val execution by memoizedAction(
                    "fragment",
                    "unlink",
                    secondFragmentPath,
                    "--from",
                    "alpha",
                    seed = currentLoadoutLinksTwoFragments
                )

                then("it updates the current loadout definition") {
                    execution.scenario.shouldHaveLoadoutFragments("alpha", listOf(firstFragmentPath))
                }

                then("it outputs the remaining fragment list") {
                    execution.result.shouldContainInStdout(firstFragmentPath)
                }

                then("it does not rewrite generated files automatically") {
                    execution.scenario.shouldHaveBodyAfterGuidance("$firstFragmentContent\n\n$secondFragmentContent")
                }
            }

            given("one of the fragments was then unlinked") {
                val fragmentWasUnlinked: ScenarioSeed =
                    currentLoadoutLinksTwoFragments.andThen {
                        givenFragmentWasUnlinked(secondFragmentPath, loadoutName = "alpha")
                    }

                action("loadout list is run") {
                    val execution by memoizedAction("list", seed = fragmentWasUnlinked)

                    then("it warns that the current loadout is not synchronized") {
                        execution.result.shouldHaveStaleWarning()
                    }
                }
            }
        }
    }
})
