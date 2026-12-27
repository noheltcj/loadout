@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import domain.policy.GENERATED_OUTPUT_HEADER
import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.agentsFilePath
import e2e.support.andThen
import e2e.support.claudeFilePath
import e2e.support.firstFragmentContent
import e2e.support.givenActivationCouldNotWrite
import e2e.support.givenAnotherLoadoutLinksFragment
import e2e.support.givenCurrentLoadoutWasSynced
import e2e.support.givenDirectoryIsReadOnly
import e2e.support.givenDirectoryIsWritableAgain
import e2e.support.givenFileExistsOutsideWorkspace
import e2e.support.givenHandWrittenAgentFileExists
import e2e.support.givenInitializedGitRepository
import e2e.support.givenLoadoutFileHoldsName
import e2e.support.givenOutputFileWasEdited
import e2e.support.givenOutputFilesWereCommitted
import e2e.support.givenRepositoryDefaultLoadoutIsSet
import e2e.support.givenRepositoryOutputFilesAreSet
import e2e.support.givenRepositorySettingsAreUnreadable
import e2e.support.givenSymbolicLinkExists
import e2e.support.givenTwoLoadoutsExistAndAlphaIsCurrent
import e2e.support.givenTwoValidLoadoutsExist
import e2e.support.givenUserOutputFilesAreSet
import e2e.support.handWrittenAgentGuidance
import e2e.support.secondFragmentContent
import e2e.support.shouldContainInOutput
import e2e.support.shouldContainInStderr
import e2e.support.shouldHaveActiveLoadoutName
import e2e.support.shouldHaveBodyAfterGuidance
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveNoBackups
import e2e.support.shouldHaveRecordedCurrentContentOf
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldEndWith
import io.kotest.matchers.string.shouldNotContain

private const val UNRELATED_FILE_PATH = "docs/notes.md"
private const val NESTED_CLAUDE_FILE_PATH = "docs/CLAUDE.md"

class OutputAdoptionE2eSpec : E2eBehaviorSuite({
    context("output adoption spec") {
        given("two loadouts exist and alpha is current") {
            val alphaIsCurrent: ScenarioSeed = {
                givenTwoLoadoutsExistAndAlphaIsCurrent()
            }

            action("loadout sync is run with --adopt CLAUDE.md") {
                val execution by memoizedAction("sync", "--adopt", claudeFilePath, seed = alphaIsCurrent)

                then("it rejects CLAUDE.md because Loadout already manages it") {
                    execution.result.shouldContainInStderr(
                        "Cannot adopt CLAUDE.md because Loadout already manages it\n"
                    )
                }

                then("it creates no backup") {
                    execution.scenario.shouldHaveNoBackups()
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            given("docs/notes.md exists and is not an output file") {
                val unrelatedFileExists: ScenarioSeed =
                    alphaIsCurrent.andThen {
                        givenHandWrittenAgentFileExists(UNRELATED_FILE_PATH)
                    }

                action("loadout use is run with beta, --adopt docs/notes.md, and --adopt CLAUDE.md") {
                    val execution by memoizedAction(
                        "use",
                        "beta",
                        "--adopt",
                        UNRELATED_FILE_PATH,
                        "--adopt",
                        claudeFilePath,
                        seed = unrelatedFileExists,
                    )

                    then("it names each rejected path with its reason") {
                        execution.result.shouldContainInStderr(
                            "Cannot adopt docs/notes.md because it is not an output file\n" +
                                "Cannot adopt CLAUDE.md because Loadout already manages it\n"
                        )
                    }

                    then("it leaves the output files unchanged") {
                        execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                    }

                    then("it keeps alpha as current") {
                        execution.scenario.shouldHaveActiveLoadoutName("alpha")
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("CLAUDE.md was deleted") {
                val claudeFileIsMissing: ScenarioSeed =
                    alphaIsCurrent.andThen {
                        deleteWorkspaceFile(claudeFilePath)
                    }

                action("loadout sync is run with --adopt CLAUDE.md") {
                    val execution by memoizedAction("sync", "--adopt", claudeFilePath, seed = claudeFileIsMissing)

                    then("it rejects CLAUDE.md because it does not exist") {
                        execution.result.shouldContainInStderr("Cannot adopt CLAUDE.md because it does not exist\n")
                    }

                    then("it does not create CLAUDE.md") {
                        execution.scenario.readWorkspaceFile(claudeFilePath).shouldBeNull()
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("CLAUDE.md is a symbolic link") {
                val claudeFileIsSymbolicLink: ScenarioSeed =
                    alphaIsCurrent.andThen {
                        val target = givenFileExistsOutsideWorkspace("outside/notes.md", handWrittenAgentGuidance)
                        deleteWorkspaceFile(claudeFilePath)
                        givenSymbolicLinkExists(claudeFilePath, target)
                    }

                action("loadout sync is run with --adopt CLAUDE.md") {
                    val execution by memoizedAction("sync", "--adopt", claudeFilePath, seed = claudeFileIsSymbolicLink)

                    then("it reports only the conflict with the link") {
                        execution.result.stderr shouldBe
                            "No output files were changed. Resolve these conflicts first:\n" +
                            "  • CLAUDE.md: it is a symbolic link\n"
                    }

                    then("it keeps the link") {
                        execution.scenario.workspacePathIsSymbolicLink(claudeFilePath) shouldBe true
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("CLAUDE.md is a fragment of another loadout") {
                val claudeFileIsFragment: ScenarioSeed =
                    alphaIsCurrent.andThen {
                        givenHandWrittenAgentFileExists()
                        givenAnotherLoadoutLinksFragment(claudeFilePath)
                    }

                action("loadout sync is run with --adopt CLAUDE.md") {
                    val execution by memoizedAction("sync", "--adopt", claudeFilePath, seed = claudeFileIsFragment)

                    then("it reports only the conflict with the fragment") {
                        execution.result.stderr shouldBe
                            "No output files were changed. Resolve these conflicts first:\n" +
                            "  • CLAUDE.md: it is a fragment of loadout 'team'\n"
                    }

                    then("it leaves the fragment unchanged") {
                        execution.scenario.readWorkspaceFile(claudeFilePath) shouldBe handWrittenAgentGuidance
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("CLAUDE.md and docs/CLAUDE.md were generated and then edited, and docs is read-only") {
                val secondFileCannotBeWritten: ScenarioSeed =
                    alphaIsCurrent.andThen {
                        givenRepositoryOutputFilesAreSet(claudeFilePath, NESTED_CLAUDE_FILE_PATH)
                        givenCurrentLoadoutWasSynced()
                        givenOutputFileWasEdited(claudeFilePath)
                        givenOutputFileWasEdited(NESTED_CLAUDE_FILE_PATH)
                        givenDirectoryIsReadOnly("docs")
                    }

                action("loadout use is run with beta, --adopt CLAUDE.md, and --adopt docs/CLAUDE.md") {
                    val execution by memoizedAction(
                        "use",
                        "beta",
                        "--adopt",
                        claudeFilePath,
                        "--adopt",
                        NESTED_CLAUDE_FILE_PATH,
                        seed = secondFileCannotBeWritten,
                    )

                    then("it reports the failed write") {
                        execution.result.shouldContainInStderr(
                            "Could not write docs/CLAUDE.md: Cannot write file: docs/CLAUDE.md " +
                                "(cannot create a temporary file in docs)\n"
                        )
                    }

                    then("it lists CLAUDE.md as already written") {
                        execution.result.shouldContainInStderr("Files already written: CLAUDE.md\n")
                    }

                    then("it suggests adopting only docs/CLAUDE.md to try again") {
                        execution.result.shouldContainInStderr(
                            "To try again, run:\n  loadout use beta --adopt docs/CLAUDE.md\n"
                        )
                    }

                    then("it keeps alpha as current") {
                        execution.scenario.shouldHaveActiveLoadoutName("alpha")
                    }

                    then("it records the content it wrote to CLAUDE.md") {
                        execution.scenario.shouldHaveRecordedCurrentContentOf(claudeFilePath)
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                action("loadout sync is run with --adopt CLAUDE.md and --adopt docs/CLAUDE.md") {
                    val execution by memoizedAction(
                        "sync",
                        "--adopt",
                        claudeFilePath,
                        "--adopt",
                        NESTED_CLAUDE_FILE_PATH,
                        seed = secondFileCannotBeWritten,
                    )

                    then("it suggests adopting only docs/CLAUDE.md to try again") {
                        execution.result.shouldContainInStderr(
                            "To try again, run:\n  loadout sync --adopt docs/CLAUDE.md\n"
                        )
                    }
                }

                given("the write to docs/CLAUDE.md then failed and docs is writable again") {
                    val adoptionIsUnfinished: ScenarioSeed =
                        secondFileCannotBeWritten.andThen {
                            givenActivationCouldNotWrite(
                                NESTED_CLAUDE_FILE_PATH,
                                "use",
                                "beta",
                                "--adopt",
                                claudeFilePath,
                                "--adopt",
                                NESTED_CLAUDE_FILE_PATH,
                            )
                            givenDirectoryIsWritableAgain("docs")
                        }

                    action("loadout use is run with beta and --adopt docs/CLAUDE.md") {
                        val execution by memoizedAction(
                            "use",
                            "beta",
                            "--adopt",
                            NESTED_CLAUDE_FILE_PATH,
                            seed = adoptionIsUnfinished,
                        )

                        then("it writes beta's composed body to docs/CLAUDE.md") {
                            execution.scenario.shouldHaveBodyAfterGuidance(
                                secondFragmentContent,
                                NESTED_CLAUDE_FILE_PATH
                            )
                        }

                        then("it marks beta as current") {
                            execution.scenario.shouldHaveActiveLoadoutName("beta")
                        }

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }
                    }
                }
            }

            given("CLAUDE.md was replaced with hand-written content") {
                val claudeFileWasReplaced: ScenarioSeed =
                    alphaIsCurrent.andThen {
                        givenHandWrittenAgentFileExists()
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = claudeFileWasReplaced)

                    then("it reports the conflict and how to resolve it") {
                        execution.result.stderr shouldBe
                            "No output files were changed. Resolve these conflicts first:\n" +
                            "  • CLAUDE.md: it was edited after Loadout generated it\n" +
                            "To back it up and let Loadout replace it, run:\n" +
                            "  loadout sync --adopt CLAUDE.md\n" +
                            "Put lasting guidance in a fragment. You can also change the output files with 'loadout config'.\n"
                    }
                }

                action("loadout sync is run with --adopt ./CLAUDE.md") {
                    val execution by memoizedAction("sync", "--adopt", "./CLAUDE.md", seed = claudeFileWasReplaced)

                    then("it replaces CLAUDE.md") {
                        execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                    }
                }

                action("loadout sync is run with --adopt .\\CLAUDE.md") {
                    val execution by memoizedAction("sync", "--adopt", ".\\CLAUDE.md", seed = claudeFileWasReplaced)

                    then("it replaces CLAUDE.md") {
                        execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                    }
                }

                action("loadout sync is run with --std-out and --adopt CLAUDE.md") {
                    val execution by memoizedAction(
                        "sync",
                        "--std-out",
                        "--adopt",
                        claudeFilePath,
                        seed = claudeFileWasReplaced,
                    )

                    then("it outputs a usage error") {
                        execution.result.shouldContainInOutput("--adopt cannot be used with --std-out")
                    }

                    then("it does not print the composed content") {
                        execution.result.stdout shouldNotContain firstFragmentContent
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                action("loadout use is run with beta, --std-out, and --adopt CLAUDE.md") {
                    val execution by memoizedAction(
                        "use",
                        "beta",
                        "--std-out",
                        "--adopt",
                        claudeFilePath,
                        seed = claudeFileWasReplaced,
                    )

                    then("it outputs a usage error") {
                        execution.result.shouldContainInOutput("--adopt cannot be used with --std-out")
                    }

                    then("it does not print the composed content") {
                        execution.result.stdout shouldNotContain secondFragmentContent
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                action("loadout sync is run with --auto and --adopt CLAUDE.md") {
                    val execution by memoizedAction(
                        "sync",
                        "--auto",
                        "--adopt",
                        claudeFilePath,
                        seed = claudeFileWasReplaced,
                    )

                    then("it outputs a usage error") {
                        execution.result.shouldContainInOutput("--adopt cannot be used with --auto")
                    }

                    then("it prints the usage of loadout sync") {
                        execution.result.shouldContainInOutput("Usage: loadout sync")
                    }

                    then("it leaves CLAUDE.md unchanged") {
                        execution.scenario.readWorkspaceFile(claudeFilePath) shouldBe handWrittenAgentGuidance
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                given("beta is the repository default loadout") {
                    val betaIsRepositoryDefault: ScenarioSeed =
                        claudeFileWasReplaced.andThen {
                            givenRepositoryDefaultLoadoutIsSet("beta")
                        }

                    action("loadout sync is run with --auto") {
                        val execution by memoizedAction("sync", "--auto", seed = betaIsRepositoryDefault)

                        then("it suggests selecting beta with --adopt CLAUDE.md") {
                            execution.result.shouldContainInStderr("  loadout use beta --adopt CLAUDE.md\n")
                        }
                    }
                }

                given("AGENTS.md was also replaced with hand-written content") {
                    val twoFilesWereReplaced: ScenarioSeed =
                        claudeFileWasReplaced.andThen {
                            givenHandWrittenAgentFileExists(agentsFilePath)
                        }

                    action("loadout use is run with beta") {
                        val execution by memoizedAction("use", "beta", seed = twoFilesWereReplaced)

                        then("it suggests one command that adopts both files") {
                            execution.result.shouldContainInStderr(
                                "To back them up and let Loadout replace them, run:\n" +
                                    "  loadout use beta --adopt CLAUDE.md --adopt AGENTS.md\n" +
                                    "Put lasting guidance in a fragment. " +
                                    "You can also change the output files with 'loadout config'.\n"
                            )
                        }
                    }

                    action("loadout use is run with beta and --adopt AGENTS.md") {
                        val execution by memoizedAction(
                            "use",
                            "beta",
                            "--adopt",
                            agentsFilePath,
                            seed = twoFilesWereReplaced,
                        )

                        then("it repeats --adopt AGENTS.md in the suggested command") {
                            execution.result.shouldContainInStderr(
                                "  loadout use beta --adopt AGENTS.md --adopt CLAUDE.md\n"
                            )
                        }

                        then("it leaves AGENTS.md unchanged") {
                            execution.scenario.readWorkspaceFile(agentsFilePath) shouldBe handWrittenAgentGuidance
                        }

                        then("it creates no backup") {
                            execution.scenario.shouldHaveNoBackups()
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }
                    }
                }

                given("AGENTS.md is a symbolic link") {
                    val agentsFileIsSymbolicLink: ScenarioSeed =
                        claudeFileWasReplaced.andThen {
                            val target = givenFileExistsOutsideWorkspace("outside/notes.md", handWrittenAgentGuidance)
                            deleteWorkspaceFile(agentsFilePath)
                            givenSymbolicLinkExists(agentsFilePath, target)
                        }

                    action("loadout use is run with beta") {
                        val execution by memoizedAction("use", "beta", seed = agentsFileIsSymbolicLink)

                        then("it reports the link first and then how to adopt CLAUDE.md") {
                            execution.result.stderr shouldBe
                                "No output files were changed. Resolve these conflicts first:\n" +
                                "  • AGENTS.md: it is a symbolic link\n" +
                                "Once those are resolved, run:\n" +
                                "  loadout use beta --adopt CLAUDE.md\n" +
                                "That command backs up and replaces:\n" +
                                "  • CLAUDE.md: it was edited after Loadout generated it\n" +
                                "Put lasting guidance in a fragment. " +
                                "You can also change the output files with 'loadout config'.\n"
                        }
                    }

                    action("loadout use is run with beta, --adopt CLAUDE.md, and --adopt AGENTS.md") {
                        val execution by memoizedAction(
                            "use",
                            "beta",
                            "--adopt",
                            claudeFilePath,
                            "--adopt",
                            agentsFilePath,
                            seed = agentsFileIsSymbolicLink,
                        )

                        then("it leaves the link out of the suggested command") {
                            execution.result.stderr shouldBe
                                "No output files were changed. Resolve these conflicts first:\n" +
                                "  • AGENTS.md: it is a symbolic link\n" +
                                "Once those are resolved, run:\n" +
                                "  loadout use beta --adopt CLAUDE.md\n"
                        }

                        then("it creates no backup") {
                            execution.scenario.shouldHaveNoBackups()
                        }
                    }
                }
            }
        }

        given("two loadouts exist and neither is current") {
            val noLoadoutIsCurrent: ScenarioSeed = {
                givenTwoValidLoadoutsExist()
            }

            given("a hand-written CLAUDE.md exists") {
                val handWrittenClaudeFile: ScenarioSeed =
                    noLoadoutIsCurrent.andThen {
                        givenHandWrittenAgentFileExists()
                    }

                action("loadout use is run with beta") {
                    val execution by memoizedAction("use", "beta", seed = handWrittenClaudeFile)

                    then("it suggests moving the file into a fragment") {
                        execution.result.stderr shouldBe
                            "No output files were changed. Resolve these conflicts first:\n" +
                            "  • CLAUDE.md: Loadout did not generate it\n" +
                            "To back it up and let Loadout replace it, run:\n" +
                            "  loadout use beta --adopt CLAUDE.md\n" +
                            "You can also move it into a fragment, or change the output files with 'loadout config'.\n"
                    }
                }

                given("the repository settings are unreadable") {
                    val repositorySettingsAreUnreadable: ScenarioSeed =
                        handWrittenClaudeFile.andThen {
                            givenRepositorySettingsAreUnreadable()
                        }

                    action("loadout use is run with beta") {
                        val execution by memoizedAction("use", "beta", seed = repositorySettingsAreUnreadable)

                        then("it says to fix .loadout.json and repeat the command") {
                            execution.result.shouldContainInStderr(
                                "Fix .loadout.json and run 'loadout use beta'. Until then, Loadout uses its default output files.\n"
                            )
                        }

                        then("it does not suggest changing the output files with loadout config") {
                            execution.result.stderr shouldNotContain "loadout config"
                        }
                    }

                    given("the user settings list CLAUDE.md") {
                        val userSettingsListClaudeFile: ScenarioSeed =
                            repositorySettingsAreUnreadable.andThen {
                                givenUserOutputFilesAreSet(claudeFilePath)
                            }

                        action("loadout use is run with beta") {
                            val execution by memoizedAction("use", "beta", seed = userSettingsListClaudeFile)

                            then("it says to fix .loadout.json without mentioning the default output files") {
                                execution.result.shouldContainInStderr(
                                    "\nFix .loadout.json and run 'loadout use beta'.\nNo output files were changed."
                                )
                            }
                        }
                    }
                }

                given("a hand-written AGENTS.md also exists") {
                    val handWrittenAgentFiles: ScenarioSeed =
                        handWrittenClaudeFile.andThen {
                            givenHandWrittenAgentFileExists(agentsFilePath)
                        }

                    action("loadout use is run with beta") {
                        val execution by memoizedAction("use", "beta", seed = handWrittenAgentFiles)

                        then("it suggests moving both files into fragments") {
                            execution.result.shouldContainInStderr(
                                "\nYou can also move them into fragments, " +
                                    "or change the output files with 'loadout config'.\n"
                            )
                        }
                    }
                }

                given("AGENTS.md has a generated header and Loadout has no record of it") {
                    val generatedFileHasNoRecord: ScenarioSeed =
                        handWrittenClaudeFile.andThen {
                            givenHandWrittenAgentFileExists(agentsFilePath, GENERATED_OUTPUT_HEADER)
                        }

                    given("the repository settings are unreadable") {
                        val repositorySettingsAreUnreadable: ScenarioSeed =
                            generatedFileHasNoRecord.andThen {
                                givenRepositorySettingsAreUnreadable()
                            }

                        action("loadout use is run with beta") {
                            val execution by memoizedAction("use", "beta", seed = repositorySettingsAreUnreadable)

                            then("it suggests moving only CLAUDE.md into a fragment") {
                                execution.result.stderr shouldEndWith
                                    "\nPut lasting guidance in a fragment. " +
                                    "You can also move CLAUDE.md into a fragment.\n"
                            }
                        }
                    }

                    action("loadout use is run with beta") {
                        val execution by memoizedAction("use", "beta", seed = generatedFileHasNoRecord)

                        then("it suggests moving only CLAUDE.md into a fragment") {
                            execution.result.shouldContainInStderr(
                                "\nPut lasting guidance in a fragment. You can also move CLAUDE.md into a fragment, " +
                                    "or change the output files with 'loadout config'.\n"
                            )
                        }
                    }
                }

                given("beta is the repository default loadout and its file holds a different name") {
                    val defaultLoadoutNameIsInvalid: ScenarioSeed =
                        handWrittenClaudeFile.andThen {
                            givenRepositoryDefaultLoadoutIsSet("beta")
                            givenLoadoutFileHoldsName("beta", "x; touch injected #")
                        }

                    action("loadout sync is run with --auto") {
                        val execution by memoizedAction("sync", "--auto", seed = defaultLoadoutNameIsInvalid)

                        then("it reports only the loadout file whose name does not match") {
                            execution.result.stderr shouldBe
                                "Invalid loadout .loadouts/beta.json: its name must match the file name exactly\n"
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }
                    }
                }
            }
        }

        given("an initialized repository where a hand-written CLAUDE.md was committed") {
            val claudeFileWasCommitted: ScenarioSeed = {
                givenInitializedGitRepository()
                givenHandWrittenAgentFileExists()
                givenOutputFilesWereCommitted(claudeFilePath)
            }

            action("loadout sync is run with --adopt CLAUDE.md") {
                val execution by memoizedAction("sync", "--adopt", claudeFilePath, seed = claudeFileWasCommitted)

                then("it rejects CLAUDE.md because Git tracks it") {
                    execution.result.shouldContainInStderr("Cannot adopt CLAUDE.md because Git tracks it\n")
                }

                then("it leaves CLAUDE.md unchanged") {
                    execution.scenario.readWorkspaceFile(claudeFilePath) shouldBe handWrittenAgentGuidance
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }
        }
    }
})
