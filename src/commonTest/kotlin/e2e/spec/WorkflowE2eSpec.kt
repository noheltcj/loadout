@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.firstFragmentContent
import e2e.support.firstFragmentPath
import e2e.support.givenCurrentLoadoutFragmentWasChanged
import e2e.support.givenCurrentLoadoutIsSet
import e2e.support.givenCurrentLoadoutWasSynced
import e2e.support.givenFragmentWasLinked
import e2e.support.givenLoadoutWasCreated
import e2e.support.givenRepoInitializedInSharedMode
import e2e.support.givenSourceLoadoutExists
import e2e.support.givenTwoLoadoutsExistAndAlphaIsCurrent
import e2e.support.secondFragmentContent
import e2e.support.secondFragmentPath
import e2e.support.shouldHaveActiveLoadoutName
import e2e.support.shouldHaveBodyAfterGuidance
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveGeneratedFiles
import e2e.support.shouldHaveLoadoutFragments
import e2e.support.shouldHaveRepositoryDefaultLoadoutName
import e2e.support.shouldHaveStaleWarning
import e2e.support.shouldNotHaveStaleWarning
import e2e.support.thirdFragmentContent
import e2e.support.thirdFragmentPath
import io.kotest.matchers.collections.shouldContain

class WorkflowE2eSpec : E2eBehaviorSuite({
    context("workflow spec") {
        action("loadout init is run") {
            val execution by memoizedAction("init")

            then("it makes the default loadout active") {
                execution.scenario.shouldHaveActiveLoadoutName("default")
            }

            then("it makes the default loadout the repository default") {
                execution.scenario.shouldHaveRepositoryDefaultLoadoutName("default")
            }
        }

        given("the workspace has been initialized in shared mode and a project fragment exists") {
            val projectFragmentExists: ScenarioSeed = {
                givenRepoInitializedInSharedMode()
                seedFragment(secondFragmentPath, secondFragmentContent)
            }

            action("loadout create is run for a project loadout with that fragment") {
                val execution by memoizedAction(
                    "create",
                    "project",
                    "--fragment",
                    secondFragmentPath,
                    seed = projectFragmentExists
                )

                then("it creates the requested loadout definition") {
                    execution.scenario.shouldHaveLoadoutFragments("project", listOf(secondFragmentPath))
                }
            }

            given("the project loadout was then created") {
                val projectLoadoutWasCreated: ScenarioSeed =
                    projectFragmentExists.andThen {
                        givenLoadoutWasCreated("project", "--fragment", secondFragmentPath)
                    }

                action("loadout use is run for the project loadout") {
                    val execution by memoizedAction("use", "project", seed = projectLoadoutWasCreated)

                    then("it switches the workspace to the new loadout cleanly") {
                        execution.scenario.shouldHaveActiveLoadoutName("project")
                    }

                    then("it writes CLAUDE.md, AGENTS.md, and GEMINI.md") {
                        execution.scenario.shouldHaveGeneratedFiles()
                    }

                    then("it composes the project fragment") {
                        execution.scenario.shouldHaveBodyAfterGuidance(secondFragmentContent)
                    }
                }
            }
        }

        given("two loadouts exist and alpha is current") {
            val alphaIsCurrent: ScenarioSeed = {
                givenTwoLoadoutsExistAndAlphaIsCurrent()
            }

            action("loadout use is run for the other loadout") {
                val execution by memoizedAction("use", "beta", seed = alphaIsCurrent)

                then("it leaves CLAUDE.md, AGENTS.md, and GEMINI.md in place") {
                    execution.scenario.shouldHaveGeneratedFiles()
                }

                then("it composes the fragment of the other loadout") {
                    execution.scenario.shouldHaveBodyAfterGuidance(secondFragmentContent)
                }

                then("it records the new current loadout") {
                    execution.scenario.shouldHaveActiveLoadoutName("beta")
                }
            }
        }

        given("a fragment exists that the current loadout does not link") {
            val currentLoadoutDoesNotLinkFragment: ScenarioSeed = {
                givenCurrentLoadoutIsSet(name = "alpha")
                seedFragment(secondFragmentPath, secondFragmentContent)
            }

            action("loadout fragment link is run for that fragment") {
                val execution by memoizedAction(
                    "fragment",
                    "link",
                    secondFragmentPath,
                    "--to",
                    "alpha",
                    seed = currentLoadoutDoesNotLinkFragment
                )

                then("it updates the loadout definition") {
                    execution.scenario.shouldHaveLoadoutFragments(
                        "alpha",
                        listOf(firstFragmentPath, secondFragmentPath)
                    )
                }
            }

            given("the fragment was then linked") {
                val fragmentWasLinked: ScenarioSeed =
                    currentLoadoutDoesNotLinkFragment.andThen {
                        givenFragmentWasLinked(secondFragmentPath, loadoutName = "alpha")
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = fragmentWasLinked)

                    then("it leaves CLAUDE.md, AGENTS.md, and GEMINI.md in place") {
                        execution.scenario.shouldHaveGeneratedFiles()
                    }

                    then("it composes the added fragment after the existing one") {
                        execution.scenario.shouldHaveBodyAfterGuidance(
                            "$firstFragmentContent\n\n$secondFragmentContent"
                        )
                    }
                }

                given("the current loadout was then synced") {
                    val linkedFragmentWasSynced: ScenarioSeed =
                        fragmentWasLinked.andThen {
                            givenCurrentLoadoutWasSynced()
                        }

                    action("loadout list is run") {
                        val execution by memoizedAction("list", seed = linkedFragmentWasSynced)

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }

                        then("it prints no stale output warning") {
                            execution.result.shouldNotHaveStaleWarning()
                        }
                    }
                }
            }
        }

        given("the current loadout fragment has changed since the last composition") {
            val currentLoadoutFragmentWasChanged: ScenarioSeed = {
                givenCurrentLoadoutIsSet(name = "alpha")
                givenCurrentLoadoutFragmentWasChanged()
            }

            action("loadout list is run") {
                val execution by memoizedAction("list", seed = currentLoadoutFragmentWasChanged)

                then("it warns that the current loadout is not synchronized") {
                    execution.result.shouldHaveStaleWarning()
                }
            }

            given("the current loadout was then synced") {
                val changedFragmentWasSynced: ScenarioSeed =
                    currentLoadoutFragmentWasChanged.andThen {
                        givenCurrentLoadoutWasSynced()
                    }

                action("loadout list is run") {
                    val execution by memoizedAction("list", seed = changedFragmentWasSynced)

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }

                    then("it prints no stale output warning") {
                        execution.result.shouldNotHaveStaleWarning()
                    }
                }
            }
        }

        given("a source loadout and a second fragment exist") {
            val sourceLoadoutAndSecondFragmentExist: ScenarioSeed = {
                givenSourceLoadoutExists()
                seedFragment(secondFragmentPath, secondFragmentContent)
            }

            action("loadout create is run with --clone and the second fragment") {
                val execution by memoizedAction(
                    "create",
                    "clone",
                    "--clone",
                    "source",
                    "--fragment",
                    secondFragmentPath,
                    seed = sourceLoadoutAndSecondFragmentExist
                )

                then("it preserves the source fragments") {
                    execution.scenario
                        .readLoadout("clone")
                        ?.fragments
                        .orEmpty()
                        .shouldContain(firstFragmentPath)
                }

                then("it appends the second fragment") {
                    execution.scenario.shouldHaveLoadoutFragments(
                        "clone",
                        listOf(firstFragmentPath, secondFragmentPath)
                    )
                }
            }

            given("a third fragment exists and the source loadout was cloned with both extra fragments") {
                val customizedCloneExists: ScenarioSeed =
                    sourceLoadoutAndSecondFragmentExist.andThen {
                        seedFragment(thirdFragmentPath, thirdFragmentContent)
                        givenLoadoutWasCreated(
                            "clone",
                            "--clone",
                            "source",
                            "--fragment",
                            secondFragmentPath,
                            "--fragment",
                            thirdFragmentPath
                        )
                    }

                action("loadout use is run for the cloned loadout") {
                    val execution by memoizedAction("use", "clone", seed = customizedCloneExists)

                    then("it writes CLAUDE.md, AGENTS.md, and GEMINI.md") {
                        execution.scenario.shouldHaveGeneratedFiles()
                    }

                    then("it composes the source fragment and then the extra fragments") {
                        execution.scenario.shouldHaveBodyAfterGuidance(
                            "$firstFragmentContent\n\n$secondFragmentContent\n\n$thirdFragmentContent"
                        )
                    }
                }
            }
        }
    }
})
