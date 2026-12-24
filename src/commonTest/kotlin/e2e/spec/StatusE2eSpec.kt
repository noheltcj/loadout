@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.claudeFilePath
import e2e.support.firstFragmentPath
import e2e.support.givenConflictBlocked
import e2e.support.givenCurrentLoadoutFragmentWasChanged
import e2e.support.givenCurrentLoadoutFragmentWasDeleted
import e2e.support.givenCurrentLoadoutIsSet
import e2e.support.givenCurrentLoadoutWasSynced
import e2e.support.givenDirectoryIsInaccessible
import e2e.support.givenGitCommandFails
import e2e.support.givenGitRepositoryExists
import e2e.support.givenLoadoutDefinitionWasDeleted
import e2e.support.givenLoadoutWasRemoved
import e2e.support.givenLocalStateIsUnreadable
import e2e.support.givenOutputFileWasEdited
import e2e.support.givenRepositoryOutputFilesAreSet
import e2e.support.givenRepositorySettingsAreUnreadable
import e2e.support.givenRepositorySettingsListOutputFiles
import e2e.support.givenUserSettingsFileIsUnreadable
import e2e.support.requireWorkspaceFile
import e2e.support.shouldContainInOutput
import e2e.support.shouldContainInStderr
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveNoUnexpectedStderr
import e2e.support.shouldHaveStaleWarning
import e2e.support.shouldNotHaveStaleWarning
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldEndWith

private data class BrokenSettingsCase(
    val description: String,
    val seed: ScenarioSeed,
    val expectedWarning: String,
    val expectedFallback: String,
)

private val brokenSettings =
    listOf(
        BrokenSettingsCase(
            description = "the repository settings list an invalid output file",
            seed = { givenRepositorySettingsListOutputFiles("NOTES.txt", claudeFilePath) },
            expectedWarning = "Warning: Invalid output file 'NOTES.txt' in .loadout.json was ignored: ",
            expectedFallback = "Until .loadout.json is fixed, Loadout will keep managing the same output files.\n",
        ),
        BrokenSettingsCase(
            description = "the repository settings are unreadable",
            seed = { givenRepositorySettingsAreUnreadable() },
            expectedWarning = "Warning: Could not read .loadout.json, so Loadout ignored it. ",
            expectedFallback =
            "Until .loadout.json is fixed, Loadout will keep managing the same output files and " +
                "leave the injected guidance out of generated files.\n",
        ),
        BrokenSettingsCase(
            description = "the user settings are unreadable",
            seed = { givenUserSettingsFileIsUnreadable() },
            expectedWarning = "Warning: Could not read the user settings in ",
            expectedFallback =
            "Until your user settings are fixed, Loadout will keep managing the same output files and " +
                "leave the injected guidance out of generated files.\n",
        ),
    )

class StatusE2eSpec : E2eBehaviorSuite({
    context("loadout status spec") {
        action("loadout is run without a subcommand") {
            val execution by memoizedAction()

            then("it outputs that no current loadout is set") {
                execution.result.shouldContainInStdout("No current loadout set.")
            }

            then("it exits with result 0") {
                execution.result.shouldHaveExitCode(0)
            }
        }

        given("a current loadout is set") {
            val currentLoadoutIsSet: ScenarioSeed = {
                givenCurrentLoadoutIsSet(name = "alpha")
            }

            action("loadout is run without a subcommand") {
                val execution by memoizedAction(seed = currentLoadoutIsSet)

                then("it outputs the current loadout name") {
                    execution.result.shouldContainInStdout("Current loadout: alpha")
                }

                then("it prints no warning") {
                    execution.result.shouldHaveNoUnexpectedStderr()
                }

                then("it outputs the fragment count") {
                    execution.result.shouldContainInStdout("Fragments: 1")
                }

                then("it outputs the character count of each generated file") {
                    val characterCount = execution.scenario.requireWorkspaceFile(claudeFilePath).length
                    execution.result.shouldContainInStdout("Generated files: $characterCount characters per file\n")
                }
            }

            given("the current loadout has a description") {
                val currentLoadoutHasDescription: ScenarioSeed =
                    currentLoadoutIsSet.andThen {
                        seedLoadout(
                            name = "alpha",
                            description = "Primary loadout",
                            fragments = listOf(firstFragmentPath)
                        )
                    }

                action("loadout is run without a subcommand") {
                    val execution by memoizedAction(seed = currentLoadoutHasDescription)

                    then("it outputs the current loadout description") {
                        execution.result.shouldContainInStdout("Description: Primary loadout")
                    }
                }
            }

            action("loadout is run without a subcommand and with --verbose") {
                val execution by memoizedAction("--verbose", seed = currentLoadoutIsSet)

                then("it lists the current loadout fragment paths") {
                    execution.result.stdout.shouldContain(firstFragmentPath)
                }
            }

            given("composing the current loadout fails") {
                val brokenCurrentLoadout: ScenarioSeed =
                    currentLoadoutIsSet.andThen {
                        givenCurrentLoadoutFragmentWasDeleted()
                    }

                action("loadout is run without a subcommand") {
                    val execution by memoizedAction(seed = brokenCurrentLoadout)

                    then("it outputs the composition error") {
                        execution.result.shouldContainInOutput("Fragment not found: $firstFragmentPath")
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("the local state cannot be read") {
                val localStateIsUnreadable: ScenarioSeed =
                    currentLoadoutIsSet.andThen {
                        givenLocalStateIsUnreadable()
                    }

                action("loadout is run without a subcommand") {
                    val execution by memoizedAction(seed = localStateIsUnreadable)

                    then("it outputs that no current loadout is set") {
                        execution.result.shouldContainInStdout("No current loadout set.")
                    }

                    then("it warns that the local state could not be read") {
                        execution.result.shouldContainInStderr(
                            "Warning: Could not read the local state in .loadout.local.json, " +
                                "so this worktree has no current loadout."
                        )
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }
            }

            given("CLAUDE.md was deleted") {
                val claudeFileIsMissing: ScenarioSeed =
                    currentLoadoutIsSet.andThen {
                        deleteWorkspaceFile(claudeFilePath)
                    }

                action("loadout is run without a subcommand") {
                    val execution by memoizedAction(seed = claudeFileIsMissing)

                    then("it warns that CLAUDE.md is missing") {
                        execution.result.shouldContainInStderr(
                            "Warning: CLAUDE.md is missing."
                        )
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }
            }

            given("CLAUDE.md was edited after Loadout generated it") {
                val claudeFileWasEdited: ScenarioSeed =
                    currentLoadoutIsSet.andThen {
                        givenOutputFileWasEdited(claudeFilePath)
                    }

                action("loadout is run without a subcommand") {
                    val execution by memoizedAction(seed = claudeFileWasEdited)

                    then("it warns about the conflict with the edit") {
                        execution.result.shouldContainInStderr(
                            "Warning: CLAUDE.md is in conflict: it was edited after Loadout generated it."
                        )
                    }

                    then("it says how to resolve the conflict") {
                        execution.result.stderr shouldEndWith "Run 'loadout sync' to see how to resolve this.\n"
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }

                given("the conflict then blocked loadout sync") {
                    val conflictIsUnresolved: ScenarioSeed =
                        claudeFileWasEdited.andThen {
                            givenConflictBlocked("sync")
                        }

                    action("loadout is run without a subcommand") {
                        val execution by memoizedAction(seed = conflictIsUnresolved)

                        then("it still warns about the conflict with the edit") {
                            execution.result.shouldContainInStderr(
                                "Warning: CLAUDE.md is in conflict: it was edited after Loadout generated it."
                            )
                        }
                    }
                }
            }

            brokenSettings.forEach { brokenSetting ->
                given(brokenSetting.description) {
                    val settingsAreBroken: ScenarioSeed = currentLoadoutIsSet.andThen(brokenSetting.seed)

                    action("loadout is run without a subcommand") {
                        val execution by memoizedAction(seed = settingsAreBroken)

                        then("it warns about the settings") {
                            execution.result.shouldContainInStderr(brokenSetting.expectedWarning)
                        }

                        then("it says what it does until the settings are fixed") {
                            execution.result.shouldContainInStderr(brokenSetting.expectedFallback)
                        }

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }
                    }
                }
            }

            given("docs/AGENTS.md was generated and then dropped from the output files") {
                val generatedFileWasDropped: ScenarioSeed =
                    currentLoadoutIsSet.andThen {
                        givenRepositoryOutputFilesAreSet(claudeFilePath, "docs/AGENTS.md")
                        givenCurrentLoadoutWasSynced()
                        givenRepositoryOutputFilesAreSet(claudeFilePath)
                    }

                given("docs cannot be accessed") {
                    val docsAreInaccessible: ScenarioSeed =
                        generatedFileWasDropped.andThen {
                            givenDirectoryIsInaccessible("docs")
                        }

                    action("loadout is run without a subcommand") {
                        val execution by memoizedAction(seed = docsAreInaccessible)

                        then("it names the file that it could not remove") {
                            execution.result.shouldContainInStderr("Could not remove docs/AGENTS.md: ")
                        }

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }
                    }
                }
            }

            given("CLAUDE.md was replaced with a directory") {
                val claudeFileIsDirectory: ScenarioSeed =
                    currentLoadoutIsSet.andThen {
                        deleteWorkspaceFile(claudeFilePath)
                        createWorkspaceDirectory(claudeFilePath)
                    }

                action("loadout is run without a subcommand") {
                    val execution by memoizedAction(seed = claudeFileIsDirectory)

                    then("it warns about the conflict with the directory") {
                        execution.result.shouldContainInStderr(
                            "Warning: CLAUDE.md is in conflict: it is not a regular file."
                        )
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }
            }

            given("the current loadout was removed") {
                val currentLoadoutWasRemoved: ScenarioSeed =
                    currentLoadoutIsSet.andThen {
                        givenLoadoutWasRemoved("alpha")
                    }

                action("loadout is run without a subcommand") {
                    val execution by memoizedAction(seed = currentLoadoutWasRemoved)

                    then("it lists the files that Loadout still manages") {
                        execution.result.shouldContainInStdout("Loadout still manages: CLAUDE.md, AGENTS.md, GEMINI.md")
                    }
                }
            }

            given("the current loadout fragments have changed since the last composition") {
                val currentLoadoutFragmentsChanged: ScenarioSeed =
                    currentLoadoutIsSet.andThen {
                        givenCurrentLoadoutFragmentWasChanged()
                    }

                action("loadout is run without a subcommand") {
                    val execution by memoizedAction(seed = currentLoadoutFragmentsChanged)

                    then("it outputs the synchronization warning on stderr") {
                        execution.result.shouldHaveStaleWarning()
                    }
                }
            }

            given("the definition of the current loadout was deleted") {
                val definitionWasDeleted: ScenarioSeed =
                    currentLoadoutIsSet.andThen {
                        givenLoadoutDefinitionWasDeleted("alpha")
                    }

                action("loadout is run without a subcommand") {
                    val execution by memoizedAction(seed = definitionWasDeleted)

                    then("it outputs that the current loadout no longer exists") {
                        execution.result.shouldContainInOutput("Loadout 'alpha' not found")
                    }

                    then("it prints no stale output warning") {
                        execution.result.shouldNotHaveStaleWarning()
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }
        }

        given("a git repository with a current loadout where git ls-files fails") {
            val gitIndexLookupFails: ScenarioSeed = {
                givenGitRepositoryExists()
                givenCurrentLoadoutIsSet(name = "alpha")
                givenGitCommandFails("ls-files")
            }

            action("loadout list is run") {
                val execution by memoizedAction("list", seed = gitIndexLookupFails)

                then("it warns that it could not check the output files") {
                    execution.result.shouldContainInStderr(
                        "Warning: Could not check whether the output files are up to date."
                    )
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }
            }
        }
    }
})
