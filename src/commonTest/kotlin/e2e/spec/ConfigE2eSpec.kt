@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import domain.entity.RepositorySettings
import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.firstFragmentContent
import e2e.support.firstFragmentPath
import e2e.support.givenCurrentLoadoutIsSet
import e2e.support.givenGitRepositoryExists
import e2e.support.givenLoadoutFileHoldsName
import e2e.support.givenRepositorySettingsAreUnreadable
import e2e.support.repositorySettingsPath
import e2e.support.requireRepositorySettings
import e2e.support.shouldContainInOutput
import e2e.support.shouldContainInStderr
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveActiveLoadoutName
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveNoUnexpectedStderr
import e2e.support.shouldHaveRepositoryDefaultLoadoutName
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith

private data class InvalidSettingCase(
    val settings: RepositorySettings,
    val description: String,
    val correction: List<String>,
)

class ConfigE2eSpec : E2eBehaviorSuite({
    context("loadout config spec") {
        given("a shared git repository has been initialized") {
            val initializedSharedGitRepository: ScenarioSeed = {
                givenGitRepositoryExists()
                runCommand("init")
            }

            action("loadout config is run without flags") {
                val execution by memoizedAction("config", seed = initializedSharedGitRepository)

                then("it reports the current repo default loadout") {
                    execution.result.shouldContainInStdout("Default loadout: default")
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }

                then("it reports the fragment copy defaults") {
                    execution.result.shouldContainInStdout(
                        "Fragments home: fragments",
                        "Trusted fragment source hosts: none",
                        "Maximum fragment copy size: 200000 bytes",
                    )
                }
            }

            given("another valid loadout exists") {
                val anotherValidLoadoutExists: ScenarioSeed =
                    initializedSharedGitRepository.andThen {
                        seedFragment(firstFragmentPath, firstFragmentContent)
                        seedLoadout(name = "alpha", fragments = listOf(firstFragmentPath))
                    }

                action("loadout config is run with --default-loadout and that loadout name") {
                    val execution by memoizedAction(
                        "config",
                        "--default-loadout",
                        "alpha",
                        seed = anotherValidLoadoutExists
                    )

                    then("it updates the repo default loadout selection") {
                        execution.scenario.shouldHaveRepositoryDefaultLoadoutName("alpha")
                    }

                    then("it reports the new repo default loadout") {
                        execution.result.shouldContainInStdout("Default loadout: alpha")
                    }

                    then("it leaves local state unchanged") {
                        execution.scenario.shouldHaveActiveLoadoutName("default")
                    }
                }
            }

            given("the file of another loadout holds a different name") {
                val anotherLoadoutFileHoldsDifferentName: ScenarioSeed =
                    initializedSharedGitRepository.andThen {
                        seedLoadout("alpha")
                        givenLoadoutFileHoldsName("alpha", "other")
                    }

                action("loadout config is run with --default-loadout alpha") {
                    val execution by memoizedAction(
                        "config",
                        "--default-loadout",
                        "alpha",
                        seed = anotherLoadoutFileHoldsDifferentName,
                    )

                    then("it reports the loadout file whose name does not match") {
                        execution.result.stderr shouldStartWith
                            "Invalid loadout .loadouts/alpha.json: its name must match the file name exactly\n"
                    }

                    then("it keeps the repository default loadout") {
                        execution.scenario.shouldHaveRepositoryDefaultLoadoutName("default")
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            action("loadout config is run with --default-loadout Default") {
                val execution by memoizedAction(
                    "config",
                    "--default-loadout",
                    "Default",
                    seed = initializedSharedGitRepository,
                )

                then("it reports that no loadout has that exact name") {
                    execution.result.shouldContainInStderr("Loadout 'Default' not found")
                }

                then("it keeps the repository default loadout") {
                    execution.scenario.shouldHaveRepositoryDefaultLoadoutName("default")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            action("loadout config is run with --unset-default-loadout") {
                val execution by memoizedAction(
                    "config",
                    "--unset-default-loadout",
                    seed = initializedSharedGitRepository
                )

                then("it clears the repo default loadout selection") {
                    execution.scenario.shouldHaveRepositoryDefaultLoadoutName(null)
                }

                then("it reports that no repo default loadout is set") {
                    execution.result.shouldContainInStdout("No repository default loadout set.")
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }
            }

            action("loadout config is run with both --default-loadout and --unset-default-loadout") {
                val execution by memoizedAction(
                    "config",
                    "--default-loadout",
                    "default",
                    "--unset-default-loadout",
                    seed = initializedSharedGitRepository
                )

                then("it rejects the conflicting request") {
                    execution.result.shouldContainInOutput("Change one repository setting per invocation.")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            action("loadout config is run with --default-loadout for a missing loadout") {
                val execution by memoizedAction(
                    "config",
                    "--default-loadout",
                    "missing",
                    seed = initializedSharedGitRepository
                )

                then("it outputs the validation error") {
                    execution.result.shouldContainInOutput("Loadout 'missing' not found")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }

                then("it leaves the repo default loadout unchanged") {
                    execution.scenario.shouldHaveRepositoryDefaultLoadoutName("default")
                }
            }
        }

        given("the workspace has no repository settings file") {
            action("loadout config is run with --fragments-home") {
                val execution by memoizedAction("config", "--fragments-home", "guidance/library")

                then("it persists the custom fragments home") {
                    execution.scenario.requireRepositorySettings().fragmentsHome shouldBe "guidance/library"
                }
            }

            action("loadout config is run with --trust-fragment-host in mixed case") {
                val execution by memoizedAction(
                    "config",
                    "--trust-fragment-host",
                    "RAW.GITHUBUSERCONTENT.COM",
                )

                then("it persists the normalized host") {
                    execution.scenario.requireRepositorySettings().trustedFragmentSourceHosts
                        .shouldContainExactly("raw.githubusercontent.com")
                }
            }

            action("loadout config is run with a fragments home that escapes the repository") {
                val execution by memoizedAction("config", "--fragments-home", "../outside")

                then("it outputs the validation error") {
                    execution.result.shouldContainInOutput("safe repository-relative directory")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }

                then("it writes no repository settings file") {
                    execution.scenario.readRepositorySettings().shouldBeNull()
                }
            }
        }

        given("the repository settings file is malformed") {
            val malformedSettings: ScenarioSeed = {
                writeWorkspaceFile(repositorySettingsPath, "{ this is not json")
            }

            action("loadout config is run with a repair value") {
                val execution by memoizedAction(
                    "config",
                    "--fragments-home",
                    "guidance/library",
                    seed = malformedSettings,
                )

                then("it warns that it replaced the malformed file") {
                    execution.result.shouldContainInOutput("Could not read .loadout.json, so Loadout replaced it.")
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }

                then("it replaces the malformed file with validated settings") {
                    execution.scenario.requireRepositorySettings().fragmentsHome shouldBe "guidance/library"
                }
            }
        }

        given("the repository settings contain invalid field values") {
            val invalidSettings: ScenarioSeed = {
                writeRepositorySettings(
                    RepositorySettings(
                        fragmentsHome = "../outside",
                        trustedFragmentSourceHosts = listOf("example.com", "169.254.169.254"),
                        maximumFragmentCopyBytes = 0,
                    )
                )
            }

            action("loadout config is run without updates") {
                val execution by memoizedAction("config", seed = invalidSettings)

                then("it warns that it ignored each invalid value") {
                    execution.result.stderr shouldBe
                        "Warning: Invalid fragments home '../outside' was ignored.\n" +
                        "Warning: Invalid trusted fragment host '169.254.169.254' was ignored.\n" +
                        "Warning: Invalid fragment copy limit 0 was ignored.\n"
                }

                then("it displays the valid settings and reports the others as unknown") {
                    execution.result.shouldContainInStdout(
                        "Fragments home: unknown\n",
                        "Trusted fragment source hosts: example.com\n",
                        "Maximum fragment copy size: unknown\n",
                    )
                }
            }

            action("loadout config is run with --fragments-home guidance") {
                val execution by memoizedAction("config", "--fragments-home", "guidance", seed = invalidSettings)

                then("it warns that it replaced or removed the other invalid values") {
                    execution.result.stderr shouldBe
                        "Warning: Invalid trusted fragment host '169.254.169.254' was removed.\n" +
                        "Warning: Invalid fragment copy limit 0 was replaced with 200000 bytes.\n"
                }
            }

            action("loadout config is run with --unset-default-loadout") {
                val execution by memoizedAction("config", "--unset-default-loadout", seed = invalidSettings)

                then("it warns that it replaced or removed each invalid value") {
                    execution.result.stderr shouldBe
                        "Warning: Invalid fragments home '../outside' was replaced with 'fragments'.\n" +
                        "Warning: Invalid trusted fragment host '169.254.169.254' was removed.\n" +
                        "Warning: Invalid fragment copy limit 0 was replaced with 200000 bytes.\n"
                }

                then("it displays the saved settings") {
                    execution.result.shouldContainInStdout(
                        "Fragments home: fragments\n",
                        "Trusted fragment source hosts: example.com\n",
                        "Maximum fragment copy size: 200000 bytes\n",
                    )
                }
            }
        }

        given("a current loadout is set and the repository settings are unreadable") {
            val settingsAreUnreadable: ScenarioSeed = {
                givenCurrentLoadoutIsSet()
                givenRepositorySettingsAreUnreadable()
            }

            action("loadout config is run without updates") {
                val execution by memoizedAction("config", seed = settingsAreUnreadable)

                then("it warns about the unreadable settings only once") {
                    execution.result.stderr.split("Warning: Could not read .loadout.json") shouldHaveSize 2
                }
            }

            listOf(
                listOf("config", "--user"),
                listOf("config", "--user", "--output-files", "CLAUDE.md"),
                listOf("config", "--maximum-fragment-bytes", "many"),
            ).forEach { command ->
                action("loadout ${command.joinToString(" ")} is run") {
                    val execution by memoizedAction(*command.toTypedArray(), seed = settingsAreUnreadable)

                    then("it warns that .loadout.json could not be read") {
                        execution.result.shouldContainInStderr(
                            "Warning: Could not read .loadout.json, so Loadout ignored it. "
                        )
                    }
                }
            }
        }

        listOf(
            InvalidSettingCase(
                settings = RepositorySettings(fragmentsHome = "guides/"),
                description = "an invalid fragments home",
                correction = listOf("--fragments-home", "guides"),
            ),
            InvalidSettingCase(
                settings = RepositorySettings(maximumFragmentCopyBytes = 0),
                description = "an invalid fragment copy limit",
                correction = listOf("--maximum-fragment-bytes", "1024"),
            ),
            InvalidSettingCase(
                settings = RepositorySettings(outputFiles = listOf("NOTES.txt")),
                description = "an invalid output file",
                correction = listOf("--output-files", "NOTES.md"),
            ),
            InvalidSettingCase(
                settings = RepositorySettings(outputFiles = emptyList()),
                description = "an empty output file list",
                correction = listOf("--unset-output-files"),
            ),
        ).forEach { invalidSetting ->
            given("the repository settings contain only ${invalidSetting.description}") {
                val settingIsInvalid: ScenarioSeed = {
                    writeRepositorySettings(invalidSetting.settings)
                }

                action("loadout config is run with ${invalidSetting.correction.joinToString(" ")}") {
                    val execution by memoizedAction(
                        "config",
                        *invalidSetting.correction.toTypedArray(),
                        seed = settingIsInvalid,
                    )

                    then("it prints no warning about the value that the command replaced") {
                        execution.result.shouldHaveNoUnexpectedStderr()
                    }
                }
            }
        }
    }
})
