@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.firstFragmentContent
import e2e.support.firstFragmentPath
import e2e.support.givenCurrentLoadoutIsSet
import e2e.support.givenFragmentWasLinked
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
import e2e.support.thirdFragmentContent
import e2e.support.thirdFragmentPath
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

class LinkE2eSpec : E2eBehaviorSuite({
    context("loadout fragment link spec") {
        given("the requested fragment path exists in the workspace") {
            val requestedFragmentExists: ScenarioSeed = {
                seedFragment(firstFragmentPath, firstFragmentContent)
            }

            action("loadout fragment link is run without --to") {
                val execution by memoizedAction(
                    "fragment",
                    "link",
                    firstFragmentPath,
                    seed = requestedFragmentExists
                )

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }

                then("it outputs parser guidance for the missing --to option") {
                    execution.result.shouldContainInOutput("--to")
                }
            }

            action("loadout fragment link is run with --to referencing a missing loadout") {
                val execution by memoizedAction(
                    "fragment",
                    "link",
                    firstFragmentPath,
                    "--to",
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

            action("loadout fragment link is run with an empty --to value") {
                val execution by memoizedAction(
                    "fragment",
                    "link",
                    firstFragmentPath,
                    "--to",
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

        given("a target loadout is not current") {
            val targetIsNotCurrent: ScenarioSeed = {
                givenValidLoadout(name = "target")
            }

            action("loadout fragment link is run for a fragment that does not exist") {
                val execution by memoizedAction(
                    "fragment",
                    "link",
                    secondFragmentPath,
                    "--to",
                    "target",
                    seed = targetIsNotCurrent
                )

                then("it outputs a fragment-not-found error") {
                    execution.result.shouldContainInOutput("Fragment not found")
                }

                then("it does not change the loadout definition") {
                    execution.scenario.shouldHaveLoadoutFragments("target", listOf(firstFragmentPath))
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            action("loadout fragment link is run for a fragment already in the target loadout") {
                val execution by memoizedAction(
                    "fragment",
                    "link",
                    firstFragmentPath,
                    "--to",
                    "target",
                    seed = targetIsNotCurrent
                )

                then("it outputs a duplicate fragment error") {
                    execution.result.shouldContainInOutput("already in loadout")
                }

                then("it does not change the loadout definition") {
                    execution.scenario.shouldHaveLoadoutFragments("target", listOf(firstFragmentPath))
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            given("the target loadout stores its fragment with a ./ prefix") {
                val storedPathHasLegacyPrefix: ScenarioSeed =
                    targetIsNotCurrent.andThen {
                        seedLoadout(name = "target", fragments = listOf("./$firstFragmentPath"))
                    }

                action("loadout fragment link is run for that fragment without the prefix") {
                    val execution by memoizedAction(
                        "fragment",
                        "link",
                        firstFragmentPath,
                        "--to",
                        "target",
                        seed = storedPathHasLegacyPrefix
                    )

                    then("it outputs a duplicate fragment error") {
                        execution.result.shouldContainInOutput("already in loadout")
                    }

                    then("it does not append a second copy of the same fragment") {
                        execution.scenario.shouldHaveLoadoutFragments("target", listOf("./$firstFragmentPath"))
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("a script exists in the fragments directory") {
                val scriptExists: ScenarioSeed =
                    targetIsNotCurrent.andThen {
                        seedFragment("fragments/script.sh", "#!/bin/bash")
                    }

                action("loadout fragment link is run for the script") {
                    val execution by memoizedAction(
                        "fragment",
                        "link",
                        "fragments/script.sh",
                        "--to",
                        "target",
                        seed = scriptExists
                    )

                    then("it outputs a validation error") {
                        execution.result.shouldContainInOutput("Validation error")
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("a fragment exists that the target loadout does not link") {
                val anotherFragmentIsNotLinked: ScenarioSeed =
                    targetIsNotCurrent.andThen {
                        seedFragment(thirdFragmentPath, thirdFragmentContent)
                    }

                action(
                    "loadout fragment link is run with --after referencing a fragment that is not in the target loadout"
                ) {
                    val execution by memoizedAction(
                        "fragment",
                        "link",
                        thirdFragmentPath,
                        "--to",
                        "target",
                        "--after",
                        "fragments/missing.md",
                        seed = anotherFragmentIsNotLinked
                    )

                    then("it appends the new fragment to the end of the loadout instead of failing") {
                        execution.scenario.shouldHaveLoadoutFragments(
                            "target",
                            listOf(firstFragmentPath, thirdFragmentPath)
                        )
                    }

                    then("it outputs the updated fragment list") {
                        execution.result.shouldContainInStdout(thirdFragmentPath)
                    }
                }

                action("loadout fragment link is run with differently formatted paths but same semantic location") {
                    val execution by memoizedAction(
                        "fragment",
                        "link",
                        "./$thirdFragmentPath", // Normalized internally -> thirdFragmentPath
                        "--to",
                        "target",
                        seed = anotherFragmentIsNotLinked
                    )

                    then("it appends the new fragment to the loadout using the normalized path") {
                        execution.scenario.shouldHaveLoadoutFragments(
                            "target",
                            listOf(firstFragmentPath, thirdFragmentPath)
                        )
                    }

                    then("it marks the newly added fragment with the normalized path in the output") {
                        execution.result.stdout.shouldContain("$thirdFragmentPath ← NEW")
                    }
                }

                given("another loadout is current") {
                    val anotherLoadoutIsCurrent: ScenarioSeed =
                        anotherFragmentIsNotLinked.andThen {
                            givenCurrentLoadoutIsSet(
                                name = "current",
                                fragments = listOf(secondFragmentPath to secondFragmentContent)
                            )
                        }

                    action("loadout fragment link is run without --after") {
                        val execution by memoizedAction(
                            "fragment",
                            "link",
                            thirdFragmentPath,
                            "--to",
                            "target",
                            seed = anotherLoadoutIsCurrent
                        )

                        then("it appends the fragment to the end of the loadout") {
                            execution.scenario.shouldHaveLoadoutFragments(
                                "target",
                                listOf(firstFragmentPath, thirdFragmentPath)
                            )
                        }

                        then("it outputs the updated fragment list") {
                            execution.result.shouldContainInStdout(thirdFragmentPath)
                        }

                        then("it marks the newly added fragment in the output") {
                            execution.result.stdout.shouldContain("$thirdFragmentPath ← NEW")
                        }

                        then("it does not mark existing fragments as new") {
                            execution.result.stdout.shouldNotContain("$firstFragmentPath ← NEW")
                        }

                        then("it does not change the current loadout") {
                            execution.scenario.shouldHaveActiveLoadoutName("current")
                        }
                    }
                }

                given("the target loadout links a second fragment") {
                    val targetLinksTwoFragments: ScenarioSeed =
                        anotherFragmentIsNotLinked.andThen {
                            seedFragment(secondFragmentPath, secondFragmentContent)
                            seedLoadout(
                                name = "target",
                                fragments = listOf(firstFragmentPath, secondFragmentPath)
                            )
                        }

                    action("loadout fragment link is run with --after referencing the first fragment") {
                        val execution by memoizedAction(
                            "fragment",
                            "link",
                            thirdFragmentPath,
                            "--to",
                            "target",
                            "--after",
                            firstFragmentPath,
                            seed = targetLinksTwoFragments
                        )

                        then("it inserts the new fragment immediately after that fragment") {
                            execution.scenario.shouldHaveLoadoutFragments(
                                "target",
                                listOf(firstFragmentPath, thirdFragmentPath, secondFragmentPath)
                            )
                        }

                        then("it outputs the updated fragment list") {
                            execution.result.shouldContainInStdout(thirdFragmentPath)
                        }

                        then("it marks the inserted fragment in the output") {
                            execution.result.stdout.shouldContain("$thirdFragmentPath ← NEW")
                        }

                        then("it does not mark the first pre-existing fragment as new") {
                            execution.result.stdout.shouldNotContain("$firstFragmentPath ← NEW")
                        }

                        then("it does not mark the second pre-existing fragment as new") {
                            execution.result.stdout.shouldNotContain("$secondFragmentPath ← NEW")
                        }
                    }
                }
            }
        }

        given("a fragment exists that the current loadout does not link") {
            val currentLoadoutDoesNotLinkFragment: ScenarioSeed = {
                givenCurrentLoadoutIsSet(name = "alpha")
                seedFragment(secondFragmentPath, secondFragmentContent)
            }

            action("loadout fragment link is run with --to naming the current loadout") {
                val execution by memoizedAction(
                    "fragment",
                    "link",
                    secondFragmentPath,
                    "--to",
                    "alpha",
                    seed = currentLoadoutDoesNotLinkFragment
                )

                then("it updates the current loadout definition") {
                    execution.scenario.shouldHaveLoadoutFragments(
                        "alpha",
                        listOf(firstFragmentPath, secondFragmentPath)
                    )
                }

                then("it outputs the updated fragment list") {
                    execution.result.shouldContainInStdout(secondFragmentPath)
                }

                then("it does not rewrite generated files automatically") {
                    execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                }
            }

            given("the fragment was then linked to the current loadout") {
                val fragmentWasLinked: ScenarioSeed =
                    currentLoadoutDoesNotLinkFragment.andThen {
                        givenFragmentWasLinked(secondFragmentPath, loadoutName = "alpha")
                    }

                action("loadout list is run") {
                    val execution by memoizedAction("list", seed = fragmentWasLinked)

                    then("it warns that the current loadout is not synchronized") {
                        execution.result.shouldHaveStaleWarning()
                    }
                }
            }
        }
    }
})
