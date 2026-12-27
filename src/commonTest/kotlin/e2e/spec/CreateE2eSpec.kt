@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.firstFragmentContent
import e2e.support.firstFragmentPath
import e2e.support.givenSourceLoadoutExists
import e2e.support.givenValidLoadout
import e2e.support.secondFragmentContent
import e2e.support.secondFragmentPath
import e2e.support.shouldContainInOutput
import e2e.support.shouldContainInStdout
import e2e.support.shouldContainLoadoutFragmentsInOrder
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveLoadoutFragments
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe

class CreateE2eSpec : E2eBehaviorSuite({
    context("loadout create spec") {
        action("loadout create is run with no --fragment values") {
            val execution by memoizedAction("create", "alpha")

            then("it creates the loadout definition") {
                execution.scenario.readLoadout("alpha").shouldNotBeNull()
            }

            then("it creates an empty loadout") {
                execution.scenario.readLoadout("alpha")?.fragments shouldBe emptyList()
            }

            then("it outputs that the loadout was created") {
                execution.result.shouldContainInStdout("Created loadout 'alpha'")
            }
        }

        action("loadout create is run with --desc") {
            val execution by memoizedAction(
                "create",
                "alpha",
                "--desc",
                "Primary loadout"
            )

            then("it creates the loadout definition") {
                execution.scenario.readLoadout("alpha").shouldNotBeNull()
            }

            then("it persists the description") {
                execution.scenario.readLoadout("alpha")?.description shouldBe "Primary loadout"
            }

            then("it outputs that the loadout was created") {
                execution.result.shouldContainInStdout("Created loadout 'alpha'")
            }

            then("it outputs the description") {
                execution.result.shouldContainInStdout("Description: Primary loadout")
            }
        }

        action("loadout create is run with an empty --desc") {
            val execution by memoizedAction(
                "create",
                "alpha",
                "--desc",
                ""
            )

            then("it outputs a validation error") {
                execution.result.shouldContainInOutput("Validation error")
            }

            then("it does not create the loadout definition") {
                execution.scenario.readLoadout("alpha").shouldBeNull()
            }

            then("it exits with result 1") {
                execution.result.shouldHaveExitCode(1)
            }
        }

        action("loadout create is run with --clone for a missing source loadout") {
            val execution by memoizedAction(
                "create",
                "copy",
                "--clone",
                "missing"
            )

            then("it outputs that the source loadout was not found") {
                execution.result.shouldContainInOutput("Loadout 'missing' not found")
            }

            then("it exits with result 1") {
                execution.result.shouldHaveExitCode(1)
            }
        }

        action("loadout create is run with a --fragment that does not exist") {
            val execution by memoizedAction(
                "create",
                "alpha",
                "--fragment",
                firstFragmentPath
            )

            then("it outputs a fragment-not-found error") {
                execution.result.shouldContainInOutput("Fragment not found")
            }

            then("it does not create the loadout definition") {
                execution.scenario.readLoadout("alpha").shouldBeNull()
            }

            then("it exits with result 1") {
                execution.result.shouldHaveExitCode(1)
            }
        }

        action("loadout create is run with an invalid name") {
            val execution by memoizedAction("create", "bad name")

            then("it outputs the validation error") {
                execution.result.shouldContainInOutput("Validation error")
            }

            then("it does not create the loadout definition") {
                execution.scenario.readLoadout("bad name").shouldBeNull()
            }

            then("it exits with result 1") {
                execution.result.shouldHaveExitCode(1)
            }
        }

        action("loadout create is run with a name that starts with a hyphen") {
            val execution by memoizedAction("create", "--", "-alpha")

            then("it outputs the validation error") {
                execution.result.shouldContainInOutput("must not start with a hyphen")
            }

            then("it does not create the loadout definition") {
                execution.scenario.readLoadout("-alpha").shouldBeNull()
            }
        }

        action("loadout create is run with an empty name") {
            val execution by memoizedAction("create", "")

            then("it outputs the validation error") {
                execution.result.shouldContainInOutput("Validation error")
            }

            then("it does not create the loadout definition") {
                execution.scenario.readLoadout("").shouldBeNull()
            }

            then("it exits with result 1") {
                execution.result.shouldHaveExitCode(1)
            }
        }

        given("a fragment exists") {
            val fragmentExists: ScenarioSeed = {
                seedFragment(firstFragmentPath, firstFragmentContent)
            }

            action("loadout create is run with duplicate --fragment values") {
                val execution by memoizedAction(
                    "create",
                    "alpha",
                    "--fragment",
                    firstFragmentPath,
                    "--fragment",
                    firstFragmentPath,
                    seed = fragmentExists
                )

                then("it outputs a validation error") {
                    execution.result.shouldContainInOutput("Validation error")
                }

                then("it does not create the loadout") {
                    execution.scenario.readLoadout("alpha").shouldBeNull()
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            action("loadout create is run with semantically duplicate --fragment paths") {
                val execution by memoizedAction(
                    "create",
                    "alpha",
                    "--fragment",
                    "./$firstFragmentPath",
                    "--fragment",
                    firstFragmentPath,
                    seed = fragmentExists
                )

                then("it outputs a validation error about duplicate fragments") {
                    execution.result.shouldContainInOutput("Duplicate fragments")
                }

                then("it does not create the loadout") {
                    execution.scenario.readLoadout("alpha").shouldBeNull()
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            action("loadout create is run with a ./ prefixed --fragment path") {
                val execution by memoizedAction(
                    "create",
                    "alpha",
                    "--fragment",
                    "./$firstFragmentPath",
                    seed = fragmentExists
                )

                then("it creates the loadout definition") {
                    execution.scenario.readLoadout("alpha").shouldNotBeNull()
                }

                then("it stores the normalized fragment path") {
                    execution.scenario.shouldHaveLoadoutFragments(
                        "alpha",
                        listOf(firstFragmentPath)
                    )
                }
            }

            given("a second fragment exists") {
                val twoFragmentsExist: ScenarioSeed =
                    fragmentExists.andThen {
                        seedFragment(secondFragmentPath, secondFragmentContent)
                    }

                action("loadout create is run with both --fragment values") {
                    val execution by memoizedAction(
                        "create",
                        "alpha",
                        "--fragment",
                        firstFragmentPath,
                        "--fragment",
                        secondFragmentPath,
                        seed = twoFragmentsExist
                    )

                    then("it creates the loadout definition") {
                        execution.scenario.readLoadout("alpha").shouldNotBeNull()
                    }

                    then("it persists the fragments in the given order") {
                        execution.scenario.shouldHaveLoadoutFragments(
                            "alpha",
                            listOf(firstFragmentPath, secondFragmentPath)
                        )
                    }

                    then("it outputs that the loadout was created") {
                        execution.result.shouldContainInStdout("Created loadout 'alpha'")
                    }

                    then("it lists the fragments in success output") {
                        execution.result.shouldContainInStdout(firstFragmentPath, secondFragmentPath)
                    }
                }
            }
        }

        given("a script exists in the fragments directory") {
            val scriptExists: ScenarioSeed = {
                seedFragment("fragments/script.sh", "#!/bin/bash")
            }

            action("loadout create is run with the script as a --fragment") {
                val execution by memoizedAction(
                    "create",
                    "alpha",
                    "--fragment",
                    "fragments/script.sh",
                    seed = scriptExists
                )

                then("it outputs a validation error about the markdown extension") {
                    execution.result.shouldContainInOutput("Validation error")
                }

                then("it does not create the loadout") {
                    execution.scenario.readLoadout("alpha").shouldBeNull()
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }
        }

        given("a binary file exists in the fragments directory") {
            val binaryFileExists: ScenarioSeed = {
                seedFragment("fragments/image.png", "\u0000PNG binary content")
            }

            action("loadout create is run with the binary file as a --fragment") {
                val execution by memoizedAction(
                    "create",
                    "alpha",
                    "--fragment",
                    "fragments/image.png",
                    seed = binaryFileExists
                )

                then("it outputs a validation error about the markdown extension") {
                    execution.result.shouldContainInOutput("Validation error")
                }

                then("it does not create the loadout") {
                    execution.scenario.readLoadout("alpha").shouldBeNull()
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }
        }

        given("a loadout without fragments exists") {
            val emptyLoadoutExists: ScenarioSeed = {
                givenSourceLoadoutExists(fragments = emptyList())
            }

            action("loadout create is run with --clone from that loadout") {
                val execution by memoizedAction(
                    "create",
                    "copy",
                    "--clone",
                    "source",
                    seed = emptyLoadoutExists
                )

                then("it creates the loadout definition") {
                    execution.scenario.readLoadout("copy").shouldNotBeNull()
                }

                then("it copies the empty fragment list") {
                    execution.scenario
                        .readLoadout("copy")
                        ?.fragments
                        .shouldBe(emptyList())
                }

                then("it reuses the source description") {
                    execution.scenario.readLoadout("copy")?.description shouldBe "Source loadout"
                }

                then("it outputs that the loadout was created") {
                    execution.result.shouldContainInStdout("Created loadout 'copy' (cloned from 'source')")
                }
            }
        }

        given("a loadout with a fragment exists") {
            val sourceLoadoutExists: ScenarioSeed = {
                givenSourceLoadoutExists()
            }

            action("loadout create is run with --clone and no new --desc") {
                val execution by memoizedAction(
                    "create",
                    "copy",
                    "--clone",
                    "source",
                    seed = sourceLoadoutExists
                )

                then("it creates the loadout definition") {
                    execution.scenario.readLoadout("copy").shouldNotBeNull()
                }

                then("it copies the source loadout fragments") {
                    execution.scenario.shouldHaveLoadoutFragments("copy", listOf(firstFragmentPath))
                }

                then("it reuses the source description") {
                    execution.scenario.readLoadout("copy")?.description shouldBe "Source loadout"
                }

                then("it outputs that the loadout was created") {
                    execution.result.shouldContainInStdout("Created loadout 'copy' (cloned from 'source')")
                }
            }

            action("loadout create is run with --clone and a new --desc") {
                val execution by memoizedAction(
                    "create",
                    "copy",
                    "--clone",
                    "source",
                    "--desc",
                    "Copied loadout",
                    seed = sourceLoadoutExists
                )

                then("it creates the loadout definition") {
                    execution.scenario.readLoadout("copy").shouldNotBeNull()
                }

                then("it copies the source loadout fragments") {
                    execution.scenario.shouldHaveLoadoutFragments("copy", listOf(firstFragmentPath))
                }

                then("it overrides the source description with the new description") {
                    execution.scenario.readLoadout("copy")?.description shouldBe "Copied loadout"
                }

                then("it outputs that the loadout was created") {
                    execution.result.shouldContainInStdout("Created loadout 'copy' (cloned from 'source')")
                }
            }

            given("a second fragment exists") {
                val secondFragmentExists: ScenarioSeed =
                    sourceLoadoutExists.andThen {
                        seedFragment(secondFragmentPath, secondFragmentContent)
                    }

                action("loadout create is run with --clone and the second fragment") {
                    val execution by memoizedAction(
                        "create",
                        "copy",
                        "--clone",
                        "source",
                        "--fragment",
                        secondFragmentPath,
                        seed = secondFragmentExists
                    )

                    then("it creates the loadout definition") {
                        execution.scenario.readLoadout("copy").shouldNotBeNull()
                    }

                    then("it copies the source loadout fragments") {
                        execution.scenario
                            .readLoadout("copy")
                            ?.fragments
                            .orEmpty()
                            .shouldContain(firstFragmentPath)
                    }

                    then("it appends the second fragment after the cloned fragments") {
                        execution.scenario.shouldHaveLoadoutFragments(
                            "copy",
                            listOf(firstFragmentPath, secondFragmentPath)
                        )
                    }

                    then("it outputs that the loadout was created") {
                        execution.result.shouldContainInStdout("Created loadout 'copy' (cloned from 'source')")
                    }
                }
            }

            given("the source loadout references a fragment that no longer exists") {
                val sourceFragmentWasDeleted: ScenarioSeed =
                    sourceLoadoutExists.andThen {
                        deleteWorkspaceFile(firstFragmentPath)
                    }

                action("loadout create is run with --clone") {
                    val execution by memoizedAction(
                        "create",
                        "copy",
                        "--clone",
                        "source",
                        seed = sourceFragmentWasDeleted
                    )

                    then("it outputs a fragment-not-found error") {
                        execution.result.shouldContainInOutput("Fragment not found: $firstFragmentPath")
                    }

                    then("it does not create the cloned loadout") {
                        execution.scenario.readLoadout("copy").shouldBeNull()
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }
        }

        given("a loadout named alpha exists") {
            val alphaExists: ScenarioSeed = {
                givenValidLoadout(name = "alpha", description = "Original")
            }

            action("loadout create is run with that name") {
                val execution by memoizedAction("create", "alpha", seed = alphaExists)

                then("it outputs a loadout-already-exists error") {
                    execution.result.shouldContainInOutput("Loadout 'alpha' already exists")
                }

                then("it keeps the description of the existing loadout") {
                    execution.scenario.readLoadout("alpha")?.description shouldBe "Original"
                }

                then("it keeps the fragments of the existing loadout") {
                    execution.scenario.shouldContainLoadoutFragmentsInOrder("alpha", listOf(firstFragmentPath))
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }
        }
    }
})
