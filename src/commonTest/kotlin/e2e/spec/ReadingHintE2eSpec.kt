@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import e2e.support.E2eBehaviorSuite
import e2e.support.GuidancePart
import e2e.support.OUTLINED_GUIDE_OUTLINE
import e2e.support.OUTLINED_GUIDE_PATH
import e2e.support.READING_GUIDANCE
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.claudeFilePath
import e2e.support.firstFragmentContent
import e2e.support.firstFragmentPath
import e2e.support.generatedFile
import e2e.support.givenCurrentLoadoutWasSynced
import e2e.support.givenIndexedDocsAreOn
import e2e.support.givenInitializedRepositoryHasLinkedFragment
import e2e.support.givenOutlinedGuideExists
import e2e.support.givenRepositorySettingsAreUnreadable
import e2e.support.givenRepositoryTurnedGuidanceInjectionOff
import e2e.support.givenUserSettingsFileIsUnreadable
import e2e.support.givenUserTurnedGuidanceInjectionOff
import e2e.support.repositorySettingsPath
import e2e.support.requireWorkspaceFile
import e2e.support.shouldContainInStderr
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveBodyAfterGuidance
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveStaleWarning
import e2e.support.usageGuidance
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

private const val EDITED_FRAGMENT_CONTENT = "## Alpha Fragment\n\nUpdated guidance"

class ReadingHintE2eSpec : E2eBehaviorSuite({
    context("reading hint spec") {
        given("an initialized repository with a linked fragment and a Markdown guide that has no Index") {
            val repositoryWithGuide: ScenarioSeed = {
                givenInitializedRepositoryHasLinkedFragment()
                givenOutlinedGuideExists()
            }

            action("loadout config is run") {
                val execution by memoizedAction("config", seed = repositoryWithGuide)

                then("it reports that the reading hint is off because indexed documents are off") {
                    execution.result.shouldContainInStdout("Reading hint: off (indexed documents are off)\n")
                }
            }

            action("loadout config is run with --indexed-docs on") {
                val execution by memoizedAction("config", "--indexed-docs", "on", seed = repositoryWithGuide)

                then("it saves indexedDocs in the repository settings") {
                    execution.scenario.requireWorkspaceFile(repositorySettingsPath) shouldContain
                        "\"indexedDocs\": true"
                }

                then("it reports that the reading hint is on") {
                    execution.result.shouldContainInStdout("Reading hint: on\n")
                }
            }

            action("loadout config is run with --user and --indexed-docs on") {
                val execution by memoizedAction("config", "--user", "--indexed-docs", "on", seed = repositoryWithGuide)

                then("it reports that indexed documents are a repository setting") {
                    execution.result.shouldContainInStderr("--indexed-docs is a repo setting. Omit --user.\n")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }

                then("it saves no user settings") {
                    execution.scenario.readUserSettings().shouldBeNull()
                }
            }

            action("loadout config is run with --indexed-docs maybe") {
                val execution by memoizedAction("config", "--indexed-docs", "maybe", seed = repositoryWithGuide)

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            given("the loadout was synced") {
                val syncedLoadout: ScenarioSeed = repositoryWithGuide.andThen { givenCurrentLoadoutWasSynced() }

                action("loadout config is run with --indexed-docs on") {
                    val execution by memoizedAction("config", "--indexed-docs", "on", seed = syncedLoadout)

                    then("it warns that the active loadout's output has changed") {
                        execution.result.shouldHaveStaleWarning()
                    }
                }
            }

            given("indexedDocs is on in the repository") {
                val indexedDocsAreOn: ScenarioSeed = repositoryWithGuide.andThen { givenIndexedDocsAreOn() }

                action("loadout config is run with --indexed-docs off") {
                    val execution by memoizedAction("config", "--indexed-docs", "off", seed = indexedDocsAreOn)

                    then("it removes indexedDocs from the repository settings") {
                        execution.scenario.requireWorkspaceFile(repositorySettingsPath) shouldNotContain "indexedDocs"
                    }
                }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = indexedDocsAreOn)

                    then("it writes the reading guidance after the usage guidance") {
                        execution.scenario.requireWorkspaceFile(claudeFilePath) shouldBe
                            generatedFile(usageGuidance(), READING_GUIDANCE, firstFragmentContent)
                    }
                }

                action("loadout read is run for the guide without bounds") {
                    val execution by memoizedAction("read", OUTLINED_GUIDE_PATH, seed = indexedDocsAreOn)

                    then("it prints the heading outline") {
                        execution.result.stdout shouldBe OUTLINED_GUIDE_OUTLINE
                    }
                }

                given("the linked fragment was edited") {
                    val editedFragment: ScenarioSeed =
                        indexedDocsAreOn.andThen { seedFragment(firstFragmentPath, EDITED_FRAGMENT_CONTENT) }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = editedFragment)

                        then("it writes the edited fragment after both guidance paragraphs") {
                            execution.scenario.shouldHaveBodyAfterGuidance(
                                EDITED_FRAGMENT_CONTENT,
                                guidance = listOf(GuidancePart.Usage, GuidancePart.DocumentationReading),
                            )
                        }
                    }
                }

                given("guidance injection is off in the repository settings") {
                    val repositoryInjectionIsOff: ScenarioSeed =
                        indexedDocsAreOn.andThen { givenRepositoryTurnedGuidanceInjectionOff() }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = repositoryInjectionIsOff)

                        then("it writes no injected guidance") {
                            execution.scenario.requireWorkspaceFile(claudeFilePath) shouldBe
                                generatedFile(firstFragmentContent)
                        }
                    }

                    action("loadout config is run") {
                        val execution by memoizedAction("config", seed = repositoryInjectionIsOff)

                        then("it says the repository settings suppress the reading hint") {
                            execution.result.shouldContainInStdout(
                                "Reading hint: off (the repository settings turn injected guidance off)\n"
                            )
                        }
                    }

                    given("guidance injection is also off in the user settings") {
                        val injectionIsOffInBothSettings: ScenarioSeed =
                            repositoryInjectionIsOff.andThen { givenUserTurnedGuidanceInjectionOff() }

                        action("loadout config is run") {
                            val execution by memoizedAction("config", seed = injectionIsOffInBothSettings)

                            then("it says both settings suppress the reading hint") {
                                execution.result.shouldContainInStdout(
                                    "Reading hint: off (the repository settings and your user settings " +
                                        "turn injected guidance off)\n"
                                )
                            }
                        }
                    }
                }

                given("guidance injection is off in the user settings") {
                    val userInjectionIsOff: ScenarioSeed =
                        indexedDocsAreOn.andThen { givenUserTurnedGuidanceInjectionOff() }

                    action("loadout config is run") {
                        val execution by memoizedAction("config", seed = userInjectionIsOff)

                        then("it says the user setting suppresses the reading hint") {
                            execution.result.shouldContainInStdout(
                                "Reading hint: off (your user settings turn injected guidance off)\n"
                            )
                        }
                    }
                }

                listOf(
                    UnreadableSettings("your user settings") { givenUserSettingsFileIsUnreadable() },
                    UnreadableSettings(repositorySettingsPath) { givenRepositorySettingsAreUnreadable() },
                ).forEach { unreadable ->
                    given("Loadout can no longer read ${unreadable.settingsToFix}") {
                        val settingsAreUnreadable: ScenarioSeed = indexedDocsAreOn.andThen(unreadable.seed)

                        action("loadout config is run") {
                            val execution by memoizedAction("config", seed = settingsAreUnreadable)

                            then("it reports the reading hint as unknown and names the settings to fix") {
                                execution.result.shouldContainInStdout(
                                    "Reading hint: unknown (could not read ${unreadable.settingsToFix})\n"
                                )
                            }
                        }
                    }
                }
            }
        }
    }
})

private data class UnreadableSettings(
    val settingsToFix: String,
    val seed: ScenarioSeed,
)
