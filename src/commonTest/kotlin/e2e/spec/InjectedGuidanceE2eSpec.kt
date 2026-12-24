@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import domain.entity.UserSettings
import e2e.support.E2eBehaviorSuite
import e2e.support.E2eScenario
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.claudeFilePath
import e2e.support.defaultOutputFilePaths
import e2e.support.firstFragmentContent
import e2e.support.firstFragmentPath
import e2e.support.generatedFile
import e2e.support.gitExcludeLockPath
import e2e.support.givenAnotherProcessLocks
import e2e.support.givenCurrentLoadoutWasSynced
import e2e.support.givenFragmentsHomeIsConfigured
import e2e.support.givenInitializedRepositoryHasLinkedFragment
import e2e.support.givenOutputFilesHaveEarlierReleaseGuidance
import e2e.support.givenRepoInitializedInSharedMode
import e2e.support.givenRepositorySettingsAreUnreadable
import e2e.support.givenRepositorySettingsNameFragmentsHome
import e2e.support.givenRepositoryTurnedGuidanceInjectionOff
import e2e.support.givenUninitializedGitRepository
import e2e.support.givenUserSettingsFileIsUnreadable
import e2e.support.givenUserTurnedGuidanceInjectionOff
import e2e.support.givenValidLoadout
import e2e.support.repositorySettingsPath
import e2e.support.requireWorkspaceFile
import e2e.support.secondFragmentContent
import e2e.support.secondFragmentPath
import e2e.support.shouldContainInStderr
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveActiveLoadoutName
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveNoBackups
import e2e.support.shouldHaveNoUnexpectedStderr
import e2e.support.shouldHaveStaleWarning
import e2e.support.staleWarningLine
import e2e.support.usageGuidance
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldEndWith
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith

/** Mordant would expand the tab and drop the escape sequence. */
private const val TERMINAL_SENSITIVE_CONTENT = "all:\n\tmake  test\n\nPrint \u001B[31mred\u001B[0m text."

/** The steps for adding a first fragment are the only place where `init` names this command. */
private const val LINK_COMMAND = "loadout fragment link"
private const val INVALID_FRAGMENTS_HOME_WARNING = "Warning: Invalid fragments home '../outside' was ignored.\n"

private data class UnreadableSettingsCase(
    val description: String,
    val seed: ScenarioSeed,
    val settingsToFix: String,
    val expectedFallback: String,
)

private val unreadableSettings =
    listOf(
        UnreadableSettingsCase(
            description = "the repository settings became unreadable",
            seed = { givenRepositorySettingsAreUnreadable() },
            settingsToFix = ".loadout.json",
            expectedFallback =
            "Until .loadout.json is fixed, Loadout will leave the injected guidance out of generated files.\n",
        ),
        UnreadableSettingsCase(
            description = "the user settings became unreadable",
            seed = { givenUserSettingsFileIsUnreadable() },
            settingsToFix = "your user settings",
            expectedFallback =
            "Until your user settings are fixed, Loadout will leave the injected guidance out of generated files.\n",
        ),
    )

private fun E2eScenario.readOutputFiles(): Map<String, String?> =
    defaultOutputFilePaths.associateWith(::readWorkspaceFile)

class InjectedGuidanceE2eSpec : E2eBehaviorSuite({
    context("injected guidance spec") {
        given("a new repository") {
            val newRepository: ScenarioSeed = { givenUninitializedGitRepository() }

            action("loadout init is run") {
                val execution by memoizedAction("init", seed = newRepository)

                then("it writes the usage guidance to every output file") {
                    execution.scenario.readOutputFiles().values.forEach { content ->
                        content.shouldNotBeNull() shouldEndWith "\n\n${usageGuidance()}"
                    }
                }

                then("it reports 0 fragments") {
                    execution.result.shouldContainInStdout("0 fragments")
                }

                then("it reports the actual character count of one generated file") {
                    val characterCount = execution.scenario.requireWorkspaceFile(claudeFilePath).length
                    execution.result.shouldContainInStdout("$characterCount characters")
                }

                then("it prints how to add the first fragment") {
                    execution.result.shouldContainInStdout(
                        "  $LINK_COMMAND fragments/conventions.md --to default\n"
                    )
                }
            }

            given("the repository settings name an invalid fragments home") {
                val invalidFragmentsHome: ScenarioSeed =
                    newRepository.andThen {
                        givenRepositorySettingsNameFragmentsHome("../outside")
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = invalidFragmentsHome)

                    then("it says to run init again") {
                        execution.result.shouldContainInStderr("Fix the file and run 'loadout init' again.\n")
                    }

                    then("it does not print how to add the first fragment") {
                        execution.result.stdout shouldNotContain LINK_COMMAND
                    }

                    then("it does not suggest choosing output files") {
                        execution.result.stdout shouldNotContain "--output-files"
                    }
                }
            }

            given("another process is updating the Git ignore rules") {
                val ignoreRulesAreLocked: ScenarioSeed =
                    newRepository.andThen {
                        givenAnotherProcessLocks(gitExcludeLockPath)
                    }

                action("loadout init is run with --mode local") {
                    val execution by memoizedAction("init", "--mode", "local", seed = ignoreRulesAreLocked)

                    then("it says to run init again") {
                        execution.result.shouldContainInStderr("run 'loadout init --mode local'.\n")
                    }

                    then("it does not print how to add the first fragment") {
                        execution.result.stdout shouldNotContain LINK_COMMAND
                    }
                }
            }

            given("loadout init ran and then the settings named an invalid fragments home") {
                val fragmentsHomeBecameInvalid: ScenarioSeed =
                    newRepository.andThen {
                        givenRepoInitializedInSharedMode()
                        givenRepositorySettingsNameFragmentsHome("../outside")
                    }

                action("loadout init is run again") {
                    val execution by memoizedAction("init", seed = fragmentsHomeBecameInvalid)

                    then("it prints how to add the first fragment without a directory") {
                        execution.result.shouldContainInStdout("  $LINK_COMMAND <path> --to default\n")
                    }
                }
            }
        }

        given("an initialized repository with a linked fragment") {
            val linkedFragment: ScenarioSeed = { givenInitializedRepositoryHasLinkedFragment() }

            action("loadout init is run again") {
                val execution by memoizedAction("init", seed = linkedFragment)

                then("it does not print how to add the first fragment") {
                    execution.result.stdout shouldNotContain LINK_COMMAND
                }
            }

            action("loadout sync is run") {
                val execution by memoizedAction("sync", seed = linkedFragment)

                then("it writes the usage guidance before the first fragment") {
                    execution.scenario.requireWorkspaceFile(claudeFilePath) shouldBe
                        generatedFile(usageGuidance(), firstFragmentContent)
                }

                then("it reports the actual character count of one generated file") {
                    val characterCount = execution.scenario.requireWorkspaceFile(claudeFilePath).length
                    execution.result.shouldContainInStdout("$characterCount characters")
                }
            }

            action("loadout sync is run with --std-out") {
                val execution by memoizedCapturedExecution(
                    seed = linkedFragment,
                    capture = { readOutputFiles() },
                ) { _ ->
                    runCommand("sync", "--std-out")
                }

                then("it prints exactly the full generated file including the header and usage block") {
                    execution.result.stdout shouldBe generatedFile(usageGuidance(), firstFragmentContent)
                }

                then("it prints nothing to stderr") {
                    execution.result.shouldHaveNoUnexpectedStderr()
                }

                then("it leaves the output files unchanged") {
                    execution.scenario.readOutputFiles() shouldBe execution.captured
                }
            }

            action("loadout is run") {
                val execution by memoizedAction(seed = linkedFragment)

                then("it reports the full rendered character count") {
                    val characterCount = generatedFile(usageGuidance(), firstFragmentContent).length
                    execution.result.shouldContainInStdout("$characterCount characters")
                }
            }

            given("the fragment has text that a terminal would reformat") {
                val terminalSensitiveFragment: ScenarioSeed =
                    linkedFragment.andThen {
                        seedFragment(firstFragmentPath, TERMINAL_SENSITIVE_CONTENT)
                    }

                action("loadout sync is run with --std-out") {
                    val execution by memoizedAction("sync", "--std-out", seed = terminalSensitiveFragment)

                    then("it prints the fragment text exactly") {
                        execution.result.stdout shouldEndWith "\n\n$TERMINAL_SENSITIVE_CONTENT"
                    }
                }
            }

            given("a second loadout") {
                val secondLoadoutFile =
                    generatedFile(usageGuidance(loadoutName = "beta"), secondFragmentContent, loadoutName = "beta")
                val secondLoadout: ScenarioSeed =
                    linkedFragment.andThen {
                        givenValidLoadout(
                            name = "beta",
                            fragments = listOf(secondFragmentPath to secondFragmentContent)
                        )
                    }

                action("loadout use is run for the second loadout with --std-out") {
                    val execution by memoizedAction("use", "beta", "--std-out", seed = secondLoadout)

                    then("it prints the exact file that activating the second loadout would write") {
                        execution.result.stdout shouldBe secondLoadoutFile
                    }

                    then("it leaves the current loadout selected") {
                        execution.scenario.shouldHaveActiveLoadoutName("default")
                    }
                }

                action("loadout use is run for the second loadout") {
                    val execution by memoizedAction("use", "beta", seed = secondLoadout)

                    then("it writes the exact file that names the second loadout in the link command") {
                        execution.scenario.requireWorkspaceFile(claudeFilePath) shouldBe secondLoadoutFile
                    }
                }
            }

            given("the fragments home is docs/agents") {
                val customFragmentsHome: ScenarioSeed =
                    linkedFragment.andThen {
                        givenFragmentsHomeIsConfigured("docs/agents")
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = customFragmentsHome)

                    then("it names docs/agents in the usage guidance") {
                        execution.scenario.requireWorkspaceFile(claudeFilePath) shouldContain
                            usageGuidance(sourceFragment = "the source fragment in `docs/agents/`")
                    }
                }
            }

            given("an invalid fragments home") {
                val invalidFragmentsHome: ScenarioSeed =
                    linkedFragment.andThen {
                        givenRepositorySettingsNameFragmentsHome("../outside")
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = invalidFragmentsHome)

                    then("it writes the usage guidance without a directory") {
                        execution.scenario.requireWorkspaceFile(claudeFilePath) shouldContain
                            usageGuidance(sourceFragment = "the source fragment")
                    }
                }

                listOf(listOf("sync", "--std-out"), listOf("use", "default", "--std-out")).forEach { command ->
                    action("loadout ${command.joinToString(" ")} is run") {
                        val execution by memoizedAction(*command.toTypedArray(), seed = invalidFragmentsHome)

                        then("it warns that the invalid fragments home was ignored") {
                            execution.result.stderr shouldBe INVALID_FRAGMENTS_HOME_WARNING
                        }
                    }
                }
            }

            given("guidance injection is off in the repository settings") {
                val repositoryInjectionIsOff: ScenarioSeed =
                    linkedFragment.andThen {
                        givenRepositoryTurnedGuidanceInjectionOff()
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = repositoryInjectionIsOff)

                    then("it writes no injected guidance") {
                        execution.scenario.requireWorkspaceFile(claudeFilePath) shouldBe
                            generatedFile(firstFragmentContent)
                    }
                }

                action("loadout config is run with --inject-guidance on") {
                    val execution by memoizedAction(
                        "config",
                        "--inject-guidance",
                        "on",
                        seed = repositoryInjectionIsOff
                    )

                    then("it removes injectGuidance from the repository settings") {
                        execution.scenario.requireWorkspaceFile(
                            repositorySettingsPath
                        ) shouldNotContain "injectGuidance"
                    }

                    then("it reports that injected guidance is on") {
                        execution.result.shouldContainInStdout("Injected guidance: on\n")
                    }
                }

                action("loadout config is run") {
                    val execution by memoizedAction("config", seed = repositoryInjectionIsOff)

                    then("it names the repository setting that turns injected guidance off") {
                        execution.result.shouldContainInStdout("Injected guidance: off (repository setting)\n")
                    }
                }

                given("the repository settings became unreadable") {
                    val settingIsUnreadable: ScenarioSeed =
                        repositoryInjectionIsOff.andThen {
                            givenRepositorySettingsAreUnreadable()
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = settingIsUnreadable)

                        then("it writes no injected guidance") {
                            execution.scenario.requireWorkspaceFile(claudeFilePath) shouldBe
                                generatedFile(firstFragmentContent)
                        }
                    }
                }

                given("guidance injection is also off in the user settings") {
                    val injectionIsOffInBothSettings: ScenarioSeed =
                        repositoryInjectionIsOff.andThen {
                            givenUserTurnedGuidanceInjectionOff()
                        }

                    action("loadout config is run") {
                        val execution by memoizedAction("config", seed = injectionIsOffInBothSettings)

                        then("it names both settings that turn injected guidance off") {
                            execution.result.shouldContainInStdout(
                                "Injected guidance: off (repository setting and your user setting)\n"
                            )
                        }
                    }

                    action("loadout config is run with --inject-guidance on") {
                        val execution by memoizedAction(
                            "config",
                            "--inject-guidance",
                            "on",
                            seed = injectionIsOffInBothSettings,
                        )

                        then("it reports that the user setting still turns injected guidance off") {
                            execution.result.shouldContainInStdout("Injected guidance: off (your user setting)\n")
                        }
                    }
                }
            }

            given("guidance injection is off in the user settings") {
                val userInjectionIsOff: ScenarioSeed =
                    linkedFragment.andThen {
                        givenUserTurnedGuidanceInjectionOff()
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = userInjectionIsOff)

                    then("it writes no injected guidance") {
                        execution.scenario.requireWorkspaceFile(claudeFilePath) shouldBe
                            generatedFile(firstFragmentContent)
                    }
                }

                given("the user settings became unreadable") {
                    val settingIsUnreadable: ScenarioSeed =
                        userInjectionIsOff.andThen {
                            givenUserSettingsFileIsUnreadable()
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = settingIsUnreadable)

                        then("it writes no injected guidance") {
                            execution.scenario.requireWorkspaceFile(claudeFilePath) shouldBe
                                generatedFile(firstFragmentContent)
                        }
                    }
                }

                given("the repository settings became unreadable") {
                    val repositorySettingIsUnreadable: ScenarioSeed =
                        userInjectionIsOff.andThen {
                            givenRepositorySettingsAreUnreadable()
                        }

                    action("loadout config is run") {
                        val execution by memoizedAction("config", seed = repositorySettingIsUnreadable)

                        then("it reports that the user setting turns injected guidance off") {
                            execution.result.shouldContainInStdout("Injected guidance: off (your user setting)\n")
                        }
                    }
                }

                action("loadout config is run with --user") {
                    val execution by memoizedAction("config", "--user", seed = userInjectionIsOff)

                    then("it reports that the user setting is off") {
                        execution.result.shouldContainInStdout("Injected guidance: off\n")
                    }
                }

                action("loadout config is run with --user and --inject-guidance on") {
                    val execution by memoizedAction(
                        "config",
                        "--user",
                        "--inject-guidance",
                        "on",
                        seed = userInjectionIsOff,
                    )

                    then("it removes injectGuidance from the user settings") {
                        execution.scenario.requireWorkspaceFile(execution.scenario.userSettingsPath) shouldNotContain
                            "injectGuidance"
                    }
                }
            }

            action("loadout config is run with --inject-guidance maybe") {
                val execution by memoizedAction("config", "--inject-guidance", "maybe", seed = linkedFragment)

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            given("user settings that list NOTES.txt and CLAUDE.md as output files") {
                val userListIsInvalid: ScenarioSeed =
                    linkedFragment.andThen {
                        writeUserSettingsFile("""{"outputFiles":["NOTES.txt","$claudeFilePath"]}""")
                    }

                action("loadout config is run with --user and --inject-guidance off") {
                    val execution by memoizedAction(
                        "config",
                        "--user",
                        "--inject-guidance",
                        "off",
                        seed = userListIsInvalid,
                    )

                    then("it turns injected guidance off") {
                        execution.scenario.readUserSettings().shouldNotBeNull().injectGuidance shouldBe false
                    }

                    then("it keeps the listed output files") {
                        execution.scenario.readUserSettings().shouldNotBeNull().outputFiles shouldBe
                            listOf("NOTES.txt", claudeFilePath)
                    }

                    then("it warns that the invalid output file was ignored") {
                        execution.result.shouldContainInStderr(
                            "Warning: Invalid output file 'NOTES.txt' in your user settings was ignored: "
                        )
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }
            }

            given("the user settings are unreadable") {
                val userSettingsAreUnreadable: ScenarioSeed =
                    linkedFragment.andThen {
                        givenUserSettingsFileIsUnreadable()
                    }

                action("loadout config is run with --user and --inject-guidance off") {
                    val execution by memoizedAction(
                        "config",
                        "--user",
                        "--inject-guidance",
                        "off",
                        seed = userSettingsAreUnreadable,
                    )

                    then("it replaces the unreadable user settings file") {
                        execution.scenario.readUserSettings() shouldBe UserSettings(injectGuidance = false)
                    }

                    then("it warns that the unreadable user settings were replaced") {
                        execution.result.shouldContainInStderr("so Loadout replaced them.")
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }
            }

            given("the loadout was synced") {
                val syncedLoadout: ScenarioSeed =
                    linkedFragment.andThen {
                        givenCurrentLoadoutWasSynced()
                    }

                listOf(
                    listOf("config", "--fragments-home", "docs/agents"),
                    listOf("config", "--inject-guidance", "off"),
                ).forEach { command ->
                    action("loadout ${command.joinToString(" ")} is run") {
                        val execution by memoizedAction(*command.toTypedArray(), seed = syncedLoadout)

                        then("it warns that the active loadout's output has changed") {
                            execution.result.shouldHaveStaleWarning()
                        }
                    }
                }

                unreadableSettings.forEach { settings ->
                    given(settings.description) {
                        val settingsAreUnreadable: ScenarioSeed = syncedLoadout.andThen(settings.seed)

                        action("loadout sync is run") {
                            val execution by memoizedAction("sync", seed = settingsAreUnreadable)

                            then("it leaves the injected guidance out") {
                                execution.scenario.requireWorkspaceFile(claudeFilePath) shouldBe
                                    generatedFile(firstFragmentContent)
                            }

                            then("it says that the guidance stays out until the settings are fixed") {
                                execution.result.shouldContainInStderr(
                                    "Loadout will keep managing the same output files and " +
                                        "leave the injected guidance out of generated files.\n"
                                )
                            }
                        }

                        action("loadout is run") {
                            val execution by memoizedAction(seed = settingsAreUnreadable)

                            then("it warns that the active loadout's output has changed") {
                                execution.result.shouldContainInStderr("$staleWarningLine\n")
                            }

                            then("it says to fix the settings before the sync") {
                                execution.result.stderr shouldEndWith
                                    "Fix ${settings.settingsToFix}, then run 'loadout sync' and restart your agent.\n"
                            }
                        }

                        action("loadout config is run") {
                            val execution by memoizedAction("config", seed = settingsAreUnreadable)

                            then("it reports injected guidance as unknown and names the settings to fix") {
                                execution.result.shouldContainInStdout(
                                    "Injected guidance: unknown (could not read ${settings.settingsToFix})\n"
                                )
                            }
                        }

                        listOf(listOf("sync", "--std-out"), listOf("use", "default", "--std-out")).forEach { command ->
                            action("loadout ${command.joinToString(" ")} is run") {
                                val execution by memoizedAction(*command.toTypedArray(), seed = settingsAreUnreadable)

                                then("it prints exactly the file without the injected guidance") {
                                    execution.result.stdout shouldBe generatedFile(firstFragmentContent)
                                }

                                then("it warns that it could not read the settings") {
                                    execution.result.stderr shouldStartWith "Warning: Could not read "
                                }

                                then("it says that the guidance stays out until the settings are fixed") {
                                    execution.result.stderr shouldEndWith settings.expectedFallback
                                }
                            }
                        }
                    }
                }

                given("output files with an earlier release's guidance") {
                    val earlierGuidance: ScenarioSeed =
                        syncedLoadout.andThen {
                            givenOutputFilesHaveEarlierReleaseGuidance()
                        }

                    action("loadout is run") {
                        val execution by memoizedAction(seed = earlierGuidance)

                        then("it warns that the active loadout's output has changed") {
                            execution.result.shouldHaveStaleWarning()
                        }
                    }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = earlierGuidance)

                        then("it replaces the guidance") {
                            execution.scenario.requireWorkspaceFile(claudeFilePath) shouldBe
                                generatedFile(usageGuidance(), firstFragmentContent)
                        }

                        then("it creates no backup") {
                            execution.scenario.shouldHaveNoBackups()
                        }
                    }
                }
            }
        }
    }
})
