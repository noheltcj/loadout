@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import domain.policy.GENERATED_OUTPUT_HEADER
import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.agentsFilePath
import e2e.support.andThen
import e2e.support.claudeFilePath
import e2e.support.defaultOutputFilePaths
import e2e.support.geminiFilePath
import e2e.support.givenAnotherLoadoutLinksFragment
import e2e.support.givenHandWrittenAgentFileExists
import e2e.support.givenInitializedGitRepository
import e2e.support.givenNoUserConfigDirectoryCanBeDetermined
import e2e.support.givenOutputFilesWereCommitted
import e2e.support.givenRepositoryOutputFilesAreSet
import e2e.support.givenUninitializedGitRepository
import e2e.support.givenUserOutputFilesAreSet
import e2e.support.givenUserSettingsFileIsUnreadable
import e2e.support.handWrittenAgentGuidance
import e2e.support.readManagedPaths
import e2e.support.requireRepositorySettings
import e2e.support.requireWorkspaceFile
import e2e.support.shouldContainInStderr
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveExitCode
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith

private const val FIRST_RUN_HINT = "Only use some of these agents? Run: loadout config --user --output-files CLAUDE.md"
private const val NOTES_FILE_PATH = "docs/notes.md"
private const val NOTES_IN_FRAGMENTS_HOME = "fragments/notes.md"
private const val UNREADABLE_USER_SETTINGS = "Could not read the user settings in"

class UserOutputFilesE2eSpec : E2eBehaviorSuite({
    context("user output files spec") {
        given("an initialized repository") {
            val initializedRepository: ScenarioSeed = {
                givenInitializedGitRepository()
            }

            action("loadout config is run with --user --output-files CLAUDE.md") {
                val execution by memoizedCapturedExecution(
                    seed = initializedRepository,
                    capture = { requireRepositorySettings() },
                ) { _ ->
                    runCommand("config", "--user", "--output-files", claudeFilePath)
                }

                then("it saves the list to the user settings file under XDG_CONFIG_HOME") {
                    execution.scenario.readUserSettings()?.outputFiles.shouldNotBeNull()
                        .shouldContainExactly(claudeFilePath)
                }

                then("it writes nothing to the default config directory under HOME") {
                    execution.scenario.pathExists(execution.scenario.homePath(".config/loadout/config.json")) shouldBe
                        false
                }

                then("it leaves the repository settings unchanged") {
                    execution.scenario.requireRepositorySettings() shouldBe execution.captured
                }

                then("it reports where the user settings are stored") {
                    execution.result.shouldContainInStdout("User settings: ${execution.scenario.userSettingsPath}\n")
                }

                then("it tells the user that repositories apply the setting on their next sync") {
                    execution.result.shouldContainInStdout("Repositories apply this on their next sync.")
                }
            }

            action("loadout config is run with --user") {
                val execution by memoizedAction("config", "--user", seed = initializedRepository)

                then("it reports that the user settings file has not been created") {
                    execution.result.shouldContainInStdout(
                        "User settings: ${execution.scenario.userSettingsPath} (not created)"
                    )
                }

                then("it reports that no user output files are set") {
                    execution.result.shouldContainInStdout("Output files: not set")
                }
            }

            action("loadout config is run with --user --default-loadout default") {
                val execution by memoizedAction(
                    "config",
                    "--user",
                    "--default-loadout",
                    "default",
                    seed = initializedRepository,
                )

                then("it outputs an error that --default-loadout is a repository setting") {
                    execution.result.shouldContainInStderr("--default-loadout is a repository setting; remove --user.")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            action("loadout config is run with --user --output-files .git/notes.md") {
                val execution by memoizedAction(
                    "config",
                    "--user",
                    "--output-files",
                    ".git/notes.md",
                    seed = initializedRepository,
                )

                then("it outputs a validation error") {
                    execution.result.shouldContainInStderr("'.git/notes.md' is inside .git/")
                }

                then("it creates no user settings file") {
                    execution.scenario.readUserSettings().shouldBeNull()
                }
            }

            action("loadout config is run with --user and an empty --output-files value") {
                val execution by memoizedAction("config", "--user", "--output-files", "", seed = initializedRepository)

                then("it suggests removing the user setting with --user --unset-output-files") {
                    execution.result.shouldContainInStderr("'loadout config --user --unset-output-files'")
                }
            }

            given("the user output files are set to CLAUDE.md") {
                val userOutputFilesAreClaudeOnly: ScenarioSeed =
                    initializedRepository.andThen {
                        givenUserOutputFilesAreSet(claudeFilePath)
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = userOutputFilesAreClaudeOnly)

                    then("it deletes AGENTS.md") {
                        execution.scenario.readWorkspaceFile(agentsFilePath).shouldBeNull()
                    }

                    then("it deletes GEMINI.md") {
                        execution.scenario.readWorkspaceFile(geminiFilePath).shouldBeNull()
                    }
                }

                action("loadout is run without a subcommand") {
                    val execution by memoizedAction(seed = userOutputFilesAreClaudeOnly)

                    then("it warns that the output files are out of date") {
                        execution.result.shouldContainInStderr(
                            "Warning: Your output files are out of date (removes AGENTS.md, GEMINI.md)."
                        )
                    }
                }

                action("loadout config is run with --user --unset-output-files") {
                    val execution by memoizedAction(
                        "config",
                        "--user",
                        "--unset-output-files",
                        seed = userOutputFilesAreClaudeOnly,
                    )

                    then("it removes the list from the user settings file") {
                        execution.scenario.readUserSettings()?.outputFiles.shouldBeNull()
                    }
                }

                given("AGENTS.md was committed to the repository") {
                    val droppedFileWasCommitted: ScenarioSeed =
                        userOutputFilesAreClaudeOnly.andThen {
                            givenOutputFilesWereCommitted(agentsFilePath)
                        }

                    action("loadout sync is run") {
                        val execution by memoizedCapturedExecution(
                            seed = droppedFileWasCommitted,
                            capture = { requireWorkspaceFile(agentsFilePath) },
                        ) { _ ->
                            runCommand("sync")
                        }

                        then("it leaves AGENTS.md unchanged") {
                            execution.scenario.readWorkspaceFile(agentsFilePath) shouldBe execution.captured
                        }

                        then("it reports that it no longer manages AGENTS.md") {
                            execution.result.shouldContainInStderr(
                                "Kept AGENTS.md, which Loadout no longer manages: Git tracks it."
                            )
                        }
                    }
                }

                given("the repository output files are set to CLAUDE.md and AGENTS.md") {
                    val repositoryOutputFilesAreOverridden: ScenarioSeed =
                        userOutputFilesAreClaudeOnly.andThen {
                            givenRepositoryOutputFilesAreSet(claudeFilePath, agentsFilePath)
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = repositoryOutputFilesAreOverridden)

                        then("it does not write AGENTS.md") {
                            execution.scenario.readWorkspaceFile(agentsFilePath).shouldBeNull()
                        }
                    }

                    action("loadout config is run") {
                        val execution by memoizedAction("config", seed = repositoryOutputFilesAreOverridden)

                        then("it reports CLAUDE.md as the effective output files from the user setting") {
                            execution.result.shouldContainInStdout("Output files: CLAUDE.md (your user setting")
                        }

                        then("it reports that the user setting overrides the repository setting") {
                            execution.result.shouldContainInStdout(
                                "(your user setting; overrides the repository setting CLAUDE.md, AGENTS.md)"
                            )
                        }
                    }
                }
            }

            given("the user output files include a fragment of another loadout") {
                val userOutputFileIsFragment: ScenarioSeed =
                    initializedRepository.andThen {
                        givenHandWrittenAgentFileExists(NOTES_FILE_PATH)
                        givenAnotherLoadoutLinksFragment(NOTES_FILE_PATH)
                        givenUserOutputFilesAreSet(claudeFilePath, NOTES_FILE_PATH)
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = userOutputFileIsFragment)

                    then("it reports the conflict with the fragment") {
                        execution.result.shouldContainInStderr("$NOTES_FILE_PATH: it is a fragment of loadout 'team'")
                    }

                    then("it leaves the fragment unchanged") {
                        execution.scenario.readWorkspaceFile(NOTES_FILE_PATH) shouldBe handWrittenAgentGuidance
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            action("loadout config is run with --user and an output file beneath another output file") {
                val execution by memoizedAction(
                    "config",
                    "--user",
                    "--output-files",
                    "$NOTES_FILE_PATH,$NOTES_FILE_PATH/CLAUDE.md",
                    seed = initializedRepository,
                )

                then("it outputs a validation error naming both files") {
                    execution.result.shouldContainInStderr(
                        "'$NOTES_FILE_PATH/CLAUDE.md' and '$NOTES_FILE_PATH' cannot both be output files"
                    )
                }

                then("it creates no user settings file") {
                    execution.scenario.readUserSettings().shouldBeNull()
                }
            }

            given("the user output files are set to CLAUDE.md and a file in the fragments home") {
                val userOutputFileInFragmentsHome: ScenarioSeed =
                    initializedRepository.andThen {
                        givenUserOutputFilesAreSet(claudeFilePath, NOTES_IN_FRAGMENTS_HOME)
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = userOutputFileInFragmentsHome)

                    then("it warns that the file in the fragments home was ignored") {
                        execution.result.shouldContainInStderr(
                            "Warning: Invalid output file '$NOTES_IN_FRAGMENTS_HOME' in your user settings was ignored: "
                        )
                    }

                    then("it does not write the file in the fragments home") {
                        execution.scenario.readWorkspaceFile(NOTES_IN_FRAGMENTS_HOME).shouldBeNull()
                    }

                    then("it deletes AGENTS.md, which the remaining user list leaves out") {
                        execution.scenario.readWorkspaceFile(agentsFilePath).shouldBeNull()
                    }
                }
            }

            given("the user output files are set to only a file in the fragments home") {
                val userOutputFilesAreAllInFragmentsHome: ScenarioSeed =
                    initializedRepository.andThen {
                        givenUserOutputFilesAreSet(NOTES_IN_FRAGMENTS_HOME)
                    }

                action("loadout config is run") {
                    val execution by memoizedAction("config", seed = userOutputFilesAreAllInFragmentsHome)

                    then("it falls back to the built-in default") {
                        execution.result.shouldContainInStdout(
                            "Output files: CLAUDE.md, AGENTS.md, GEMINI.md (built-in default)"
                        )
                    }
                }

                action("loadout config is run with --user") {
                    val execution by memoizedAction("config", "--user", seed = userOutputFilesAreAllInFragmentsHome)

                    then("it warns that the file in the fragments home was ignored") {
                        execution.result.shouldContainInStderr(
                            "Warning: Invalid output file '$NOTES_IN_FRAGMENTS_HOME' in your user settings was ignored: "
                        )
                    }
                }
            }

            given("the user settings list NOTES.txt and a file in the fragments home") {
                val bothEntriesAreInvalidHere: ScenarioSeed =
                    initializedRepository.andThen {
                        writeUserSettingsFile("""{"outputFiles":["NOTES.txt","$NOTES_IN_FRAGMENTS_HOME"]}""")
                    }

                action("loadout config is run with --user") {
                    val execution by memoizedAction("config", "--user", seed = bothEntriesAreInvalidHere)

                    listOf("NOTES.txt", NOTES_IN_FRAGMENTS_HOME).forEach { invalidEntry ->
                        then("it warns once that $invalidEntry was ignored") {
                            execution.result.stderr
                                .split("Invalid output file '$invalidEntry' in your user settings") shouldHaveSize 2
                        }
                    }
                }
            }

            given("the repository output files are set to CLAUDE.md and AGENTS.md") {
                val repositoryOutputFilesAreSet: ScenarioSeed =
                    initializedRepository.andThen {
                        givenRepositoryOutputFilesAreSet(claudeFilePath, agentsFilePath)
                    }

                given("the user settings file is unreadable") {
                    val userSettingsAreUnreadable: ScenarioSeed =
                        repositoryOutputFilesAreSet.andThen {
                            givenUserSettingsFileIsUnreadable()
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = userSettingsAreUnreadable)

                        then("it keeps the output files that it already manages") {
                            execution.scenario.readManagedPaths().shouldContainExactly(defaultOutputFilePaths)
                        }

                        then("it warns that the user settings were ignored") {
                            execution.result.shouldContainInStderr(UNREADABLE_USER_SETTINGS)
                        }
                    }

                    action("loadout use is run with default and --adopt GEMINI.md") {
                        val execution by memoizedAction(
                            "use",
                            "default",
                            "--adopt",
                            geminiFilePath,
                            seed = userSettingsAreUnreadable,
                        )

                        then("it warns that the user settings were ignored") {
                            execution.result.shouldContainInStderr(UNREADABLE_USER_SETTINGS)
                        }

                        then("it rejects GEMINI.md because Loadout still manages it") {
                            execution.result.shouldContainInStderr(
                                "Cannot adopt GEMINI.md because Loadout already manages it\n"
                            )
                        }
                    }

                    action("loadout is run without a subcommand") {
                        val execution by memoizedAction(seed = userSettingsAreUnreadable)

                        then("it warns that the user settings were ignored") {
                            execution.result.shouldContainInStderr(UNREADABLE_USER_SETTINGS)
                        }

                        then("it does not print the content of the user settings file") {
                            execution.result.stderr shouldNotContain "this is not json"
                        }
                    }

                    action("loadout config is run with --user") {
                        val execution by memoizedAction("config", "--user", seed = userSettingsAreUnreadable)

                        then("it warns about the unreadable user settings only once") {
                            execution.result.stderr.split(UNREADABLE_USER_SETTINGS) shouldHaveSize 2
                        }
                    }

                    action("loadout config is run with --user --output-files CLAUDE.md") {
                        val execution by memoizedAction(
                            "config",
                            "--user",
                            "--output-files",
                            claudeFilePath,
                            seed = userSettingsAreUnreadable,
                        )

                        then("it replaces the unreadable user settings file") {
                            execution.scenario.readUserSettings()?.outputFiles.shouldNotBeNull()
                                .shouldContainExactly(claudeFilePath)
                        }

                        then("it warns that the unreadable user settings were replaced") {
                            execution.result.shouldContainInStderr("so Loadout replaced them.")
                        }
                    }
                }
            }
        }

        given("an uninitialized git repository and no user output files") {
            val uninitializedRepository: ScenarioSeed = {
                givenUninitializedGitRepository()
            }

            action("loadout init is run") {
                val execution by memoizedAction("init", seed = uninitializedRepository)

                then("it suggests loadout config --user --output-files") {
                    execution.result.shouldContainInStdout(FIRST_RUN_HINT)
                }
            }

            given("the user output files are set to CLAUDE.md") {
                val userOutputFilesAreClaudeOnly: ScenarioSeed =
                    uninitializedRepository.andThen {
                        givenUserOutputFilesAreSet(claudeFilePath)
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = userOutputFilesAreClaudeOnly)

                    then("it writes CLAUDE.md") {
                        execution.scenario.requireWorkspaceFile(claudeFilePath) shouldStartWith GENERATED_OUTPUT_HEADER
                    }

                    then("it does not write AGENTS.md") {
                        execution.scenario.readWorkspaceFile(agentsFilePath).shouldBeNull()
                    }

                    then("it does not write GEMINI.md") {
                        execution.scenario.readWorkspaceFile(geminiFilePath).shouldBeNull()
                    }

                    then("it does not suggest choosing output files") {
                        execution.result.stdout shouldNotContain FIRST_RUN_HINT
                    }
                }
            }
        }

        given("a workspace that is not a repository") {
            action("loadout config is run with --user --output-files CLAUDE.md") {
                val execution by memoizedAction("config", "--user", "--output-files", claudeFilePath)

                then("it saves the list to the user settings file") {
                    execution.scenario.readUserSettings()?.outputFiles.shouldNotBeNull()
                        .shouldContainExactly(claudeFilePath)
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }

                then("it creates nothing in the workspace") {
                    execution.scenario.listWorkspaceEntries().shouldBeEmpty()
                }
            }
        }

        given("no user config directory can be determined") {
            val userConfigDirectoryIsUndeterminable: ScenarioSeed = {
                givenNoUserConfigDirectoryCanBeDetermined()
            }

            action("loadout config is run with --user") {
                val execution by memoizedAction("config", "--user", seed = userConfigDirectoryIsUndeterminable)

                then("it outputs an error naming XDG_CONFIG_HOME and HOME") {
                    execution.result.shouldContainInStderr("Set XDG_CONFIG_HOME or HOME to an absolute path.")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            given("the workspace is an initialized repository") {
                val initializedRepositoryWithoutUserConfigDirectory: ScenarioSeed =
                    userConfigDirectoryIsUndeterminable.andThen {
                        givenInitializedGitRepository()
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = initializedRepositoryWithoutUserConfigDirectory)

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }

                    then("it prints no user settings warning") {
                        execution.result.stderr shouldNotContain "user settings"
                    }
                }
            }
        }
    }
})
