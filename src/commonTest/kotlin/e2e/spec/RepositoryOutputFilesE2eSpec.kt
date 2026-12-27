@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import domain.policy.GENERATED_OUTPUT_HEADER
import e2e.support.E2eBehaviorSuite
import e2e.support.POST_MERGE_REGISTRATION_NAME
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.agentsFilePath
import e2e.support.andThen
import e2e.support.claudeFilePath
import e2e.support.copilotInstructionsFilePath
import e2e.support.defaultOutputFilePaths
import e2e.support.geminiFilePath
import e2e.support.gitignorePath
import e2e.support.givenAnotherLoadoutLinksFragment
import e2e.support.givenCurrentLoadoutWasSynced
import e2e.support.givenDirectoryExistsOutsideWorkspace
import e2e.support.givenDirectoryIsReadOnly
import e2e.support.givenDirectoryIsWritableAgain
import e2e.support.givenDirectoryWasReplacedWithLink
import e2e.support.givenFileExistsOutsideWorkspace
import e2e.support.givenGitCommandFails
import e2e.support.givenGitIndexContains
import e2e.support.givenGitIndexUsesVersion4
import e2e.support.givenHandWrittenAgentFileExists
import e2e.support.givenInitializedGitRepository
import e2e.support.givenLinkedWorktreeWasAdded
import e2e.support.givenLocalGitHookWasRemoved
import e2e.support.givenOutputFileWasEdited
import e2e.support.givenOutputFilesWereCommitted
import e2e.support.givenRepositoryOutputFilesAreSet
import e2e.support.givenRepositorySettingsListOutputFiles
import e2e.support.givenSubmoduleExists
import e2e.support.givenSymbolicLinkExists
import e2e.support.givenSyncCouldNotRemove
import e2e.support.handWrittenAgentGuidance
import e2e.support.linkedWorktreePath
import e2e.support.readManagedPaths
import e2e.support.requireBackupContent
import e2e.support.requireBackupPath
import e2e.support.requireRecordedDigest
import e2e.support.requireRepositorySettings
import e2e.support.requireWorkspaceFile
import e2e.support.shouldBeHiddenFromGitStatus
import e2e.support.shouldBeVisibleToGitStatus
import e2e.support.shouldContainInStderr
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveBodyAfterGuidance
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveGeneratedFiles
import e2e.support.shouldHaveNoBackups
import e2e.support.shouldHaveNoUnexpectedStderr
import e2e.support.shouldHaveRecordedCurrentContentOf
import e2e.support.shouldListLocalGitHook
import e2e.support.shouldListOnlyInWorktreeExcludeSection
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith

// A fresh default loadout has no fragments, so nothing follows the header and the injected guidance.
private const val DEFAULT_LOADOUT_BODY = ""
private const val MAIN_WORKTREE_EXCLUDE_KEY = "main"
private const val OUTPUT_FILES_VALIDATION_ERROR = "Validation error in 'output-files'"
private const val NESTED_CLAUDE_FILE_PATH = "docs/CLAUDE.md"
private const val NESTED_AGENTS_FILE_PATH = "docs/AGENTS.md"
private const val OUTSIDE_DOCS_PATH = "outside-docs"
private const val FRAGMENT_LINK_PATH = "fragments/linked-guidance.md"
private const val LOWERCASE_AGENTS_FILE_PATH = "agents.md"
private const val NESTED_REPOSITORY_PATH = "vendor/library"
private const val NESTED_REPOSITORY_CLAUDE_FILE_PATH = "$NESTED_REPOSITORY_PATH/CLAUDE.md"
private const val INVALID_OUTSIDE_OUTPUT_FILE_WARNING =
    "Warning: Invalid output file '../outside.md' in .loadout.json was ignored"

class RepositoryOutputFilesE2eSpec : E2eBehaviorSuite({
    context("repository output files spec") {
        given("an initialized repository") {
            val initializedRepository: ScenarioSeed = {
                givenInitializedGitRepository()
            }

            action("loadout sync is run") {
                val execution by memoizedAction("sync", seed = initializedRepository)

                then("it writes CLAUDE.md, AGENTS.md, and GEMINI.md") {
                    execution.scenario.shouldHaveGeneratedFiles()
                }
            }

            action("loadout config is run with --output-files CLAUDE.md,AGENTS.md") {
                val execution by memoizedAction(
                    "config",
                    "--output-files",
                    "CLAUDE.md,AGENTS.md",
                    seed = initializedRepository,
                )

                then("it saves the list to the repository settings") {
                    execution.scenario.requireRepositorySettings().outputFiles.shouldNotBeNull()
                        .shouldContainExactly(claudeFilePath, agentsFilePath)
                }

                then("it reports CLAUDE.md, AGENTS.md as the effective output files from the repository setting") {
                    execution.result.shouldContainInStdout("Output files: CLAUDE.md, AGENTS.md (repository setting)")
                }

                then("it tells the user to run loadout sync") {
                    execution.result.shouldContainInStderr("Run 'loadout sync' to apply.")
                }
            }

            action("loadout config is run with --output-files .github/copilot-instructions.md") {
                val execution by memoizedAction(
                    "config",
                    "--output-files",
                    copilotInstructionsFilePath,
                    seed = initializedRepository,
                )

                then("it saves the list to the repository settings") {
                    execution.scenario.requireRepositorySettings().outputFiles.shouldNotBeNull()
                        .shouldContainExactly(copilotInstructionsFilePath)
                }
            }

            action("loadout config is run with --output-files ../outside.md") {
                val execution by memoizedCapturedExecution(
                    seed = initializedRepository,
                    capture = { requireRepositorySettings() },
                ) { _ ->
                    runCommand("config", "--output-files", "../outside.md")
                }

                then("it outputs a validation error naming ../outside.md") {
                    execution.result.shouldContainInStderr("$OUTPUT_FILES_VALIDATION_ERROR: '../outside.md'")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }

                then("it leaves the repository settings unchanged") {
                    execution.scenario.requireRepositorySettings() shouldBe execution.captured
                }
            }

            action("loadout config is run with --output-files .git/notes.md") {
                val execution by memoizedAction(
                    "config",
                    "--output-files",
                    ".git/notes.md",
                    seed = initializedRepository,
                )

                then("it outputs a validation error") {
                    execution.result.shouldContainInStderr(
                        "$OUTPUT_FILES_VALIDATION_ERROR: '.git/notes.md' is inside .git/"
                    )
                }
            }

            action("loadout config is run with --output-files fragments/notes.md") {
                val execution by memoizedAction(
                    "config",
                    "--output-files",
                    "fragments/notes.md",
                    seed = initializedRepository,
                )

                then("it outputs a validation error") {
                    execution.result.shouldContainInStderr(
                        "$OUTPUT_FILES_VALIDATION_ERROR: 'fragments/notes.md' is inside fragments/"
                    )
                }
            }

            action("loadout config is run with --output-files CLAUDE.md,claude.md") {
                val execution by memoizedAction(
                    "config",
                    "--output-files",
                    "CLAUDE.md,claude.md",
                    seed = initializedRepository,
                )

                then("it outputs a validation error") {
                    execution.result.shouldContainInStderr(
                        "$OUTPUT_FILES_VALIDATION_ERROR: 'claude.md' and 'CLAUDE.md' differ only by case"
                    )
                }
            }

            action("loadout config is run with an empty --output-files value") {
                val execution by memoizedAction("config", "--output-files", "", seed = initializedRepository)

                then("it outputs a validation error that suggests --unset-output-files") {
                    execution.result.shouldContainInStderr(
                        "List at least one output file, or remove the repository setting with " +
                            "'loadout config --unset-output-files'."
                    )
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            given("the repository output files are set to CLAUDE.md and docs/NEW.md") {
                val outputFilesIncludeNewFile: ScenarioSeed =
                    initializedRepository.andThen {
                        givenRepositoryOutputFilesAreSet(claudeFilePath, "docs/NEW.md")
                    }

                action("loadout is run without a subcommand") {
                    val execution by memoizedAction(seed = outputFilesIncludeNewFile)

                    then("it warns which output files the next sync adds and removes") {
                        execution.result.shouldContainInStderr(
                            "Warning: Your output files are out of date " +
                                "(adds docs/NEW.md; removes AGENTS.md, GEMINI.md)."
                        )
                    }
                }
            }

            given("the repository output files are set to CLAUDE.md") {
                val outputFilesAreClaudeOnly: ScenarioSeed =
                    initializedRepository.andThen {
                        givenRepositoryOutputFilesAreSet(claudeFilePath)
                    }

                action("loadout is run without a subcommand") {
                    val execution by memoizedAction(seed = outputFilesAreClaudeOnly)

                    then("it warns that the output files are out of date") {
                        execution.result.shouldContainInStderr(
                            "Warning: Your output files are out of date (removes AGENTS.md, GEMINI.md)."
                        )
                    }
                }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = outputFilesAreClaudeOnly)

                    then("it deletes AGENTS.md") {
                        execution.scenario.readWorkspaceFile(agentsFilePath).shouldBeNull()
                    }

                    then("it deletes GEMINI.md") {
                        execution.scenario.readWorkspaceFile(geminiFilePath).shouldBeNull()
                    }

                    then("it reports the removed files") {
                        execution.result.shouldContainInStdout(
                            "Removed output files that are no longer configured:\n  • AGENTS.md\n  • GEMINI.md\n"
                        )
                    }

                    then("it lists only /CLAUDE.md in this worktree's exclude section") {
                        execution.scenario.shouldListOnlyInWorktreeExcludeSection(
                            MAIN_WORKTREE_EXCLUDE_KEY,
                            "/CLAUDE.md",
                        )
                    }
                }

                given("AGENTS.md was committed to the repository") {
                    val trackedAgentsFile: ScenarioSeed =
                        outputFilesAreClaudeOnly.andThen {
                            givenOutputFilesWereCommitted(agentsFilePath)
                        }

                    action("loadout sync is run") {
                        val execution by memoizedCapturedExecution(
                            seed = trackedAgentsFile,
                            capture = { requireWorkspaceFile(agentsFilePath) },
                        ) { _ ->
                            runCommand("sync")
                        }

                        then("it leaves AGENTS.md unchanged") {
                            execution.scenario.readWorkspaceFile(agentsFilePath) shouldBe execution.captured
                        }

                        then("it reports that it no longer manages AGENTS.md") {
                            execution.result.shouldContainInStderr(
                                "Kept AGENTS.md, which Loadout no longer manages: Git tracks it.\n"
                            )
                        }

                        then("it deletes the untracked GEMINI.md") {
                            execution.scenario.readWorkspaceFile(geminiFilePath).shouldBeNull()
                        }

                        then("it records only CLAUDE.md") {
                            execution.scenario.readManagedPaths().shouldContainExactly(claudeFilePath)
                        }

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }
                    }
                }

                action("loadout config is run with --unset-output-files") {
                    val execution by memoizedAction("config", "--unset-output-files", seed = outputFilesAreClaudeOnly)

                    then("it removes the list from the repository settings") {
                        execution.scenario.requireRepositorySettings().outputFiles.shouldBeNull()
                    }

                    then("it reports the built-in default as the effective output files") {
                        execution.result.shouldContainInStdout(
                            "Output files: CLAUDE.md, AGENTS.md, GEMINI.md (built-in default)"
                        )
                    }
                }

                given("AGENTS.md was replaced with an empty directory") {
                    val agentsFileIsDirectory: ScenarioSeed =
                        outputFilesAreClaudeOnly.andThen {
                            deleteWorkspaceFile(agentsFilePath)
                            createWorkspaceDirectory(agentsFilePath)
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = agentsFileIsDirectory)

                        then("it reports that it no longer manages AGENTS.md without saying whether git shows it") {
                            execution.result.shouldContainInStderr(
                                "Kept AGENTS.md, which Loadout no longer manages: it is not a regular file.\n"
                            )
                        }
                    }
                }

                given("AGENTS.md was replaced with a symbolic link") {
                    val agentsFileIsSymbolicLink: ScenarioSeed =
                        outputFilesAreClaudeOnly.andThen {
                            deleteWorkspaceFile(agentsFilePath)
                            givenSymbolicLinkExists(
                                linkPath = agentsFilePath,
                                targetPath = givenFileExistsOutsideWorkspace("team-agents.md", "# Team\n"),
                            )
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = agentsFileIsSymbolicLink)

                        then("it reports that it no longer manages AGENTS.md and that git now shows it") {
                            execution.result.shouldContainInStderr(
                                "Kept AGENTS.md, which Loadout no longer manages: it is a symbolic link. " +
                                    "Git now shows it.\n"
                            )
                        }
                    }
                }

                given("AGENTS.md was edited after Loadout generated it") {
                    val agentsFileWasEdited: ScenarioSeed =
                        outputFilesAreClaudeOnly.andThen {
                            givenOutputFileWasEdited(agentsFilePath)
                        }

                    action("loadout is run without a subcommand") {
                        val execution by memoizedAction(seed = agentsFileWasEdited)

                        then("it warns that the next sync stops managing AGENTS.md") {
                            execution.result.shouldContainInStderr(
                                "Warning: The next successful sync keeps AGENTS.md and stops managing it: it was edited."
                            )
                        }
                    }

                    action("loadout sync is run") {
                        val execution by memoizedCapturedExecution(
                            seed = agentsFileWasEdited,
                            capture = { requireWorkspaceFile(agentsFilePath) },
                        ) { _ ->
                            runCommand("sync")
                        }

                        then("it keeps AGENTS.md") {
                            execution.scenario.readWorkspaceFile(agentsFilePath) shouldBe execution.captured
                        }

                        then("it reports that it no longer manages AGENTS.md and that git now shows it") {
                            execution.result.shouldContainInStderr(
                                "Kept AGENTS.md, which Loadout no longer manages: it was edited. Git now shows it.\n"
                            )
                        }

                        then("it leaves AGENTS.md visible to git status") {
                            execution.scenario.shouldBeVisibleToGitStatus(agentsFilePath)
                        }
                    }

                    given(".gitignore lists AGENTS.md") {
                        val editedFileIsIgnoredByUser: ScenarioSeed =
                            agentsFileWasEdited.andThen {
                                writeWorkspaceFile(gitignorePath, "$agentsFilePath\n")
                            }

                        action("loadout sync is run") {
                            val execution by memoizedAction("sync", seed = editedFileIsIgnoredByUser)

                            then("it reports that git still ignores AGENTS.md and how to find the rule") {
                                execution.result.shouldContainInStderr(
                                    "Kept AGENTS.md, which Loadout no longer manages: it was edited. " +
                                        "Git still ignores it; 'git check-ignore -v AGENTS.md' names the rule.\n"
                                )
                            }
                        }
                    }

                    given("git check-ignore fails") {
                        val visibilityCannotBeChecked: ScenarioSeed =
                            agentsFileWasEdited.andThen {
                                givenGitCommandFails("check-ignore")
                            }

                        action("loadout sync is run") {
                            val execution by memoizedAction("sync", seed = visibilityCannotBeChecked)

                            then("it reports that it no longer manages AGENTS.md without saying whether git shows it") {
                                execution.result.shouldContainInStderr(
                                    "Kept AGENTS.md, which Loadout no longer manages: it was edited.\n"
                                )
                            }

                            then("it exits with result 0") {
                                execution.result.shouldHaveExitCode(0)
                            }
                        }
                    }

                    given("the current loadout was then synced") {
                        val editedFileWasReleased: ScenarioSeed =
                            agentsFileWasEdited.andThen {
                                givenCurrentLoadoutWasSynced()
                            }

                        given("the repository output files include AGENTS.md again") {
                            val editedFileIsListedAgain: ScenarioSeed =
                                editedFileWasReleased.andThen {
                                    givenRepositoryOutputFilesAreSet(claudeFilePath, agentsFilePath)
                                }

                            action("loadout sync is run with --auto") {
                                val execution by memoizedCapturedExecution(
                                    seed = editedFileIsListedAgain,
                                    capture = { requireWorkspaceFile(agentsFilePath) },
                                ) { _ ->
                                    runCommand("sync", "--auto")
                                }

                                then("it preserves the edit") {
                                    execution.scenario.readWorkspaceFile(agentsFilePath) shouldBe execution.captured
                                }

                                then("it reports the conflict") {
                                    execution.result.shouldContainInStderr(
                                        "AGENTS.md: Loadout has no record of writing it"
                                    )
                                }

                                then("it suggests adopting AGENTS.md with loadout use") {
                                    execution.result.shouldContainInStderr(
                                        "  loadout use default --adopt AGENTS.md\n"
                                    )
                                }

                                then("it exits with result 1") {
                                    execution.result.shouldHaveExitCode(1)
                                }
                            }

                            action("loadout sync is run with --adopt AGENTS.md") {
                                val execution by memoizedCapturedExecution(
                                    seed = editedFileIsListedAgain,
                                    capture = { requireWorkspaceFile(agentsFilePath) },
                                ) { _ ->
                                    runCommand("sync", "--adopt", agentsFilePath)
                                }

                                then("it saves the edited content to a backup") {
                                    execution.scenario.requireBackupContent(agentsFilePath) shouldBe execution.captured
                                }

                                then("it writes the composed body to AGENTS.md") {
                                    execution.scenario.shouldHaveBodyAfterGuidance(DEFAULT_LOADOUT_BODY, agentsFilePath)
                                }

                                then("it records the content it wrote to AGENTS.md") {
                                    execution.scenario.shouldHaveRecordedCurrentContentOf(agentsFilePath)
                                }
                            }
                        }
                    }
                }

                given("the current loadout was then synced") {
                    val outputFilesWereSynced: ScenarioSeed =
                        outputFilesAreClaudeOnly.andThen {
                            givenCurrentLoadoutWasSynced()
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = outputFilesWereSynced)

                        then("it outputs that the current loadout is active and up to date") {
                            execution.result.shouldContainInStdout(
                                "Loadout `default` is active and up to date. Nothing to do."
                            )
                        }
                    }
                }
            }

            given("the repository output files are set to CLAUDE.md and .github/copilot-instructions.md") {
                val outputFilesIncludeCopilotInstructions: ScenarioSeed =
                    initializedRepository.andThen {
                        givenRepositoryOutputFilesAreSet(claudeFilePath, copilotInstructionsFilePath)
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = outputFilesIncludeCopilotInstructions)

                    then("it writes .github/copilot-instructions.md in a new .github directory") {
                        execution.scenario.requireWorkspaceFile(copilotInstructionsFilePath) shouldStartWith
                            GENERATED_OUTPUT_HEADER
                    }

                    then("it leaves .github/copilot-instructions.md out of git status") {
                        execution.scenario.shouldBeHiddenFromGitStatus(copilotInstructionsFilePath)
                    }
                }

                given("a hand-written .github/copilot-instructions.md exists") {
                    val handWrittenCopilotInstructions: ScenarioSeed =
                        outputFilesIncludeCopilotInstructions.andThen {
                            givenHandWrittenAgentFileExists(copilotInstructionsFilePath)
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = handWrittenCopilotInstructions)

                        then("it leaves .github/copilot-instructions.md unchanged") {
                            execution.scenario.readWorkspaceFile(copilotInstructionsFilePath) shouldBe
                                handWrittenAgentGuidance
                        }

                        then("it reports the conflict") {
                            execution.result.shouldContainInStderr(
                                ".github/copilot-instructions.md: Loadout did not generate it"
                            )
                        }

                        then("it does not remove the files that are no longer configured") {
                            execution.scenario.readWorkspaceFile(agentsFilePath).shouldNotBeNull()
                        }

                        then("it leaves this worktree's exclude section unchanged") {
                            execution.scenario.shouldListOnlyInWorktreeExcludeSection(
                                MAIN_WORKTREE_EXCLUDE_KEY,
                                "/CLAUDE.md",
                                "/AGENTS.md",
                                "/GEMINI.md",
                            )
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }
                    }

                    action("loadout sync is run with --adopt .github/copilot-instructions.md") {
                        val execution by memoizedAction(
                            "sync",
                            "--adopt",
                            copilotInstructionsFilePath,
                            seed = handWrittenCopilotInstructions,
                        )

                        then("it saves the hand-written content to a backup") {
                            execution.scenario.requireBackupContent(copilotInstructionsFilePath) shouldBe
                                handWrittenAgentGuidance
                        }

                        then("it writes the composed body to .github/copilot-instructions.md") {
                            execution.scenario.shouldHaveBodyAfterGuidance(
                                expected = DEFAULT_LOADOUT_BODY,
                                fileName = copilotInstructionsFilePath,
                            )
                        }
                    }
                }
            }

            given("docs/AGENTS.md was generated, and the repository output files are now set to CLAUDE.md") {
                val nestedFileIsNoLongerListed: ScenarioSeed =
                    initializedRepository.andThen {
                        givenRepositoryOutputFilesAreSet(claudeFilePath, NESTED_AGENTS_FILE_PATH)
                        givenCurrentLoadoutWasSynced()
                        givenRepositoryOutputFilesAreSet(claudeFilePath)
                    }

                given("docs is read-only") {
                    val nestedFileCannotBeRemoved: ScenarioSeed =
                        nestedFileIsNoLongerListed.andThen {
                            givenDirectoryIsReadOnly("docs")
                        }

                    action("loadout sync is run") {
                        val execution by memoizedCapturedExecution(
                            seed = nestedFileCannotBeRemoved,
                            capture = { requireRecordedDigest(NESTED_AGENTS_FILE_PATH) },
                        ) { _ ->
                            runCommand("sync")
                        }

                        then("it reports that it could not remove docs/AGENTS.md") {
                            execution.result.shouldContainInStderr(
                                "Could not remove docs/AGENTS.md: Failed to delete file: docs/AGENTS.md. " +
                                    "Run 'loadout sync' to try again."
                            )
                        }

                        then("it keeps docs/AGENTS.md out of git status") {
                            execution.scenario.shouldBeHiddenFromGitStatus(NESTED_AGENTS_FILE_PATH)
                        }

                        then("it keeps the recorded digest of docs/AGENTS.md") {
                            execution.scenario.requireRecordedDigest(NESTED_AGENTS_FILE_PATH) shouldBe
                                execution.captured
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }
                    }

                    given("the post-merge hook was removed") {
                        val postMergeHookWasRemoved: ScenarioSeed =
                            nestedFileCannotBeRemoved.andThen {
                                givenLocalGitHookWasRemoved(POST_MERGE_REGISTRATION_NAME)
                            }

                        action("loadout init is run again") {
                            val execution by memoizedAction("init", seed = postMergeHookWasRemoved)

                            then("it reports that it could not remove docs/AGENTS.md") {
                                execution.result.shouldContainInStderr("Could not remove docs/AGENTS.md")
                            }

                            then("git lists the post-merge hook as registered in this clone") {
                                execution.scenario.shouldListLocalGitHook("post-merge", POST_MERGE_REGISTRATION_NAME)
                            }

                            then("it does not report success") {
                                execution.result.stdout shouldNotContain "Loadout initialized successfully!"
                            }

                            then("it exits with result 1") {
                                execution.result.shouldHaveExitCode(1)
                            }
                        }
                    }

                    given("the cleanup of docs/AGENTS.md then failed and docs is writable again") {
                        val cleanupIsPending: ScenarioSeed =
                            nestedFileCannotBeRemoved.andThen {
                                givenSyncCouldNotRemove(NESTED_AGENTS_FILE_PATH)
                                givenDirectoryIsWritableAgain("docs")
                            }

                        action("loadout sync is run") {
                            val execution by memoizedAction("sync", seed = cleanupIsPending)

                            then("it removes the unchanged docs/AGENTS.md") {
                                execution.scenario.readWorkspaceFile(NESTED_AGENTS_FILE_PATH).shouldBeNull()
                            }

                            then("it records only CLAUDE.md") {
                                execution.scenario.readManagedPaths().shouldContainExactly(claudeFilePath)
                            }

                            then("it exits with result 0") {
                                execution.result.shouldHaveExitCode(0)
                            }
                        }

                        given("docs/AGENTS.md was edited after the failure") {
                            val pendingFileWasEdited: ScenarioSeed =
                                cleanupIsPending.andThen {
                                    givenOutputFileWasEdited(NESTED_AGENTS_FILE_PATH)
                                }

                            action("loadout sync is run") {
                                val execution by memoizedCapturedExecution(
                                    seed = pendingFileWasEdited,
                                    capture = { requireWorkspaceFile(NESTED_AGENTS_FILE_PATH) },
                                ) { _ ->
                                    runCommand("sync")
                                }

                                then("it keeps the edited file") {
                                    execution.scenario.readWorkspaceFile(NESTED_AGENTS_FILE_PATH) shouldBe
                                        execution.captured
                                }

                                then("it records only CLAUDE.md") {
                                    execution.scenario.readManagedPaths().shouldContainExactly(claudeFilePath)
                                }

                                then("it leaves docs/AGENTS.md visible to git status") {
                                    execution.scenario.shouldBeVisibleToGitStatus(NESTED_AGENTS_FILE_PATH)
                                }
                            }
                        }
                    }
                }
            }

            given("CLAUDE.md was edited after Loadout generated it") {
                val claudeFileWasEdited: ScenarioSeed =
                    initializedRepository.andThen {
                        givenOutputFileWasEdited(claudeFilePath)
                    }

                action("loadout sync is run") {
                    val execution by memoizedCapturedExecution(
                        seed = claudeFileWasEdited,
                        capture = { requireWorkspaceFile(claudeFilePath) },
                    ) { _ ->
                        runCommand("sync")
                    }

                    then("it leaves CLAUDE.md unchanged") {
                        execution.scenario.readWorkspaceFile(claudeFilePath) shouldBe execution.captured
                    }

                    then("it reports the conflict") {
                        execution.result.shouldContainInStderr("CLAUDE.md: it was edited after Loadout generated it")
                    }

                    then("it creates no backup") {
                        execution.scenario.shouldHaveNoBackups()
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                action("loadout sync is run with --adopt CLAUDE.md") {
                    val execution by memoizedCapturedExecution(
                        seed = claudeFileWasEdited,
                        capture = { requireWorkspaceFile(claudeFilePath) },
                    ) { _ ->
                        runCommand("sync", "--adopt", claudeFilePath)
                    }

                    then("it saves the edited content to a backup") {
                        execution.scenario.requireBackupContent(claudeFilePath) shouldBe execution.captured
                    }

                    then("it restores the composed body in CLAUDE.md") {
                        execution.scenario.shouldHaveBodyAfterGuidance(DEFAULT_LOADOUT_BODY)
                    }

                    then("it reports the backup path and the reason on stderr") {
                        execution.result.shouldContainInStderr(
                            "Warning: Backed up CLAUDE.md to " +
                                "${execution.scenario.requireBackupPath(claudeFilePath)}; " +
                                "it was edited after Loadout generated it."
                        )
                    }

                    then("it suggests no fragment move") {
                        execution.result.stderr shouldNotContain "loadout fragment link"
                    }
                }
            }

            given("AGENTS.md is a fragment of another loadout") {
                val agentsFileIsFragment: ScenarioSeed =
                    initializedRepository.andThen {
                        givenHandWrittenAgentFileExists(agentsFilePath)
                        givenAnotherLoadoutLinksFragment(agentsFilePath)
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = agentsFileIsFragment)

                    then("it reports the conflict with the fragment") {
                        execution.result.shouldContainInStderr(
                            "No output files were changed. Resolve these conflicts first:\n" +
                                "  • AGENTS.md: it is a fragment of loadout 'team'\n"
                        )
                    }

                    then("it leaves the fragment unchanged") {
                        execution.scenario.readWorkspaceFile(agentsFilePath) shouldBe handWrittenAgentGuidance
                    }

                    then("it creates no backup") {
                        execution.scenario.shouldHaveNoBackups()
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                action("loadout config is run with --output-files CLAUDE.md,AGENTS.md") {
                    val execution by memoizedCapturedExecution(
                        seed = agentsFileIsFragment,
                        capture = { requireRepositorySettings() },
                    ) { _ ->
                        runCommand("config", "--output-files", "CLAUDE.md,AGENTS.md")
                    }

                    then("it outputs a validation error naming the loadout") {
                        execution.result.shouldContainInStderr(
                            "$OUTPUT_FILES_VALIDATION_ERROR: 'AGENTS.md' is a fragment of loadout 'team'"
                        )
                    }

                    then("it leaves the repository settings unchanged") {
                        execution.scenario.requireRepositorySettings() shouldBe execution.captured
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                given("AGENTS.md was committed to the repository") {
                    val fragmentWasCommitted: ScenarioSeed =
                        agentsFileIsFragment.andThen {
                            givenOutputFilesWereCommitted(agentsFilePath)
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = fragmentWasCommitted)

                        then("it reports the conflict with the fragment") {
                            execution.result.shouldContainInStderr("AGENTS.md: it is a fragment of loadout 'team'")
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }
                    }
                }

                given("the repository output files are set to CLAUDE.md") {
                    val fragmentWasDropped: ScenarioSeed =
                        agentsFileIsFragment.andThen {
                            givenRepositoryOutputFilesAreSet(claudeFilePath)
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = fragmentWasDropped)

                        then("it leaves the fragment unchanged") {
                            execution.scenario.readWorkspaceFile(agentsFilePath) shouldBe handWrittenAgentGuidance
                        }

                        then("it reports that it no longer manages AGENTS.md") {
                            execution.result.shouldContainInStderr(
                                "Kept AGENTS.md, which Loadout no longer manages: it is a fragment of loadout 'team'."
                            )
                        }

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }
                    }
                }
            }

            given("another loadout links AGENTS.md through a symbolic link") {
                val fragmentIsLinkToAgentsFile: ScenarioSeed =
                    initializedRepository.andThen {
                        givenHandWrittenAgentFileExists(agentsFilePath)
                        givenSymbolicLinkExists(FRAGMENT_LINK_PATH, workspacePath(agentsFilePath))
                        givenAnotherLoadoutLinksFragment(FRAGMENT_LINK_PATH)
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = fragmentIsLinkToAgentsFile)

                    then("it reports the conflict with the fragment") {
                        execution.result.shouldContainInStderr("AGENTS.md: it is a fragment of loadout 'team'")
                    }

                    then("it leaves the fragment unchanged") {
                        execution.scenario.readWorkspaceFile(agentsFilePath) shouldBe handWrittenAgentGuidance
                    }
                }
            }

            given("another loadout links AGENTS.md by its absolute path") {
                val fragmentIsAbsolutePath: ScenarioSeed =
                    initializedRepository.andThen {
                        givenHandWrittenAgentFileExists(agentsFilePath)
                        givenAnotherLoadoutLinksFragment(workspacePath(agentsFilePath))
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = fragmentIsAbsolutePath)

                    then("it reports the conflict with the fragment") {
                        execution.result.shouldContainInStderr("AGENTS.md: it is a fragment of loadout 'team'")
                    }

                    then("it leaves the fragment unchanged") {
                        execution.scenario.readWorkspaceFile(agentsFilePath) shouldBe handWrittenAgentGuidance
                    }
                }
            }

            given("another loadout links the missing AGENTS.md as docs/../AGENTS.md") {
                val fragmentIsMissing: ScenarioSeed =
                    initializedRepository.andThen {
                        deleteWorkspaceFile(agentsFilePath)
                        givenAnotherLoadoutLinksFragment("docs/../$agentsFilePath")
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = fragmentIsMissing)

                    then("it reports the conflict with the fragment") {
                        execution.result.shouldContainInStderr("AGENTS.md: it is a fragment of loadout 'team'")
                    }

                    then("it does not create AGENTS.md") {
                        execution.scenario.readWorkspaceFile(agentsFilePath).shouldBeNull()
                    }
                }
            }

            given("the repository output files include docs/CLAUDE.md") {
                val outputFilesIncludeNestedFile: ScenarioSeed =
                    initializedRepository.andThen {
                        givenRepositoryOutputFilesAreSet(claudeFilePath, NESTED_CLAUDE_FILE_PATH)
                    }

                given("docs is a symbolic link to a directory outside the repository") {
                    val parentIsSymbolicLink: ScenarioSeed =
                        outputFilesIncludeNestedFile.andThen {
                            givenSymbolicLinkExists("docs", givenDirectoryExistsOutsideWorkspace(OUTSIDE_DOCS_PATH))
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = parentIsSymbolicLink)

                        then("it reports the conflict with the link") {
                            execution.result.shouldContainInStderr("docs/CLAUDE.md: docs is a symbolic link")
                        }

                        then("it writes nothing outside the repository") {
                            execution.scenario.listHomeFiles(OUTSIDE_DOCS_PATH).shouldBeEmpty()
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }
                    }
                }

                given("docs is a regular file") {
                    val parentIsRegularFile: ScenarioSeed =
                        outputFilesIncludeNestedFile.andThen {
                            writeWorkspaceFile("docs", handWrittenAgentGuidance)
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = parentIsRegularFile)

                        then("it reports the conflict with the file") {
                            execution.result.shouldContainInStderr("docs/CLAUDE.md: docs is not a directory")
                        }

                        then("it leaves the file unchanged") {
                            execution.scenario.readWorkspaceFile("docs") shouldBe handWrittenAgentGuidance
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }
                    }
                }

                given("docs was replaced with a symbolic link after Loadout generated docs/CLAUDE.md") {
                    val generatedFileIsBeneathLink: ScenarioSeed =
                        outputFilesIncludeNestedFile.andThen {
                            givenCurrentLoadoutWasSynced()
                            givenDirectoryWasReplacedWithLink("docs", OUTSIDE_DOCS_PATH)
                        }

                    given("CLAUDE.md was edited, and the repository output files are set to AGENTS.md") {
                        val editedFileWasAlsoDropped: ScenarioSeed =
                            generatedFileIsBeneathLink.andThen {
                                givenOutputFileWasEdited(claudeFilePath)
                                givenRepositoryOutputFilesAreSet(agentsFilePath)
                            }

                        action("loadout sync is run") {
                            val execution by memoizedAction("sync", seed = editedFileWasAlsoDropped)

                            then("it still reports that git now shows CLAUDE.md") {
                                execution.result.shouldContainInStderr(
                                    "Kept CLAUDE.md, which Loadout no longer manages: it was edited. Git now shows it.\n"
                                )
                            }
                        }
                    }

                    given("the repository output files are set to CLAUDE.md") {
                        val fileBeneathLinkWasDropped: ScenarioSeed =
                            generatedFileIsBeneathLink.andThen {
                                givenRepositoryOutputFilesAreSet(claudeFilePath)
                            }

                        action("loadout sync is run") {
                            val execution by memoizedAction("sync", seed = fileBeneathLinkWasDropped)

                            then("it keeps the file outside the repository") {
                                execution.scenario.readHomeFile("$OUTSIDE_DOCS_PATH/CLAUDE.md").shouldNotBeNull()
                            }

                            then("it reports that it no longer manages docs/CLAUDE.md") {
                                execution.result.shouldContainInStderr(
                                    "Kept docs/CLAUDE.md, which Loadout no longer manages: docs is a symbolic link.\n"
                                )
                            }

                            then("it exits with result 0") {
                                execution.result.shouldHaveExitCode(0)
                            }
                        }
                    }
                }
            }

            given("the repository output files spell AGENTS.md as agents.md") {
                val outputFileCaseChanged: ScenarioSeed =
                    initializedRepository.andThen {
                        givenRepositoryOutputFilesAreSet(LOWERCASE_AGENTS_FILE_PATH)
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = outputFileCaseChanged)

                    then("it keeps a generated file at agents.md") {
                        execution.scenario.requireWorkspaceFile(LOWERCASE_AGENTS_FILE_PATH) shouldStartWith
                            GENERATED_OUTPUT_HEADER
                    }

                    then("it records only agents.md") {
                        execution.scenario.readManagedPaths().shouldContainExactly(LOWERCASE_AGENTS_FILE_PATH)
                    }

                    then("it creates no backup") {
                        execution.scenario.shouldHaveNoBackups()
                    }
                }
            }

            given("AGENTS.md was committed after Loadout generated it") {
                val agentsFileWasCommitted: ScenarioSeed =
                    initializedRepository.andThen {
                        givenOutputFilesWereCommitted(agentsFilePath)
                    }

                action("loadout sync is run") {
                    val execution by memoizedCapturedExecution(
                        seed = agentsFileWasCommitted,
                        capture = { requireWorkspaceFile(agentsFilePath) },
                    ) { _ ->
                        runCommand("sync")
                    }

                    then("it reports that it skipped AGENTS.md") {
                        execution.result.shouldContainInStdout("Skipped AGENTS.md because Git tracks it.")
                    }

                    then("it reports that it no longer manages AGENTS.md") {
                        execution.result.shouldContainInStderr(
                            "Kept AGENTS.md, which Loadout no longer manages: Git tracks it."
                        )
                    }

                    then("it leaves AGENTS.md unchanged") {
                        execution.scenario.readWorkspaceFile(agentsFilePath) shouldBe execution.captured
                    }

                    then("it records the other output files") {
                        execution.scenario.readManagedPaths().shouldContainExactly(claudeFilePath, geminiFilePath)
                    }
                }

                given("the current loadout was then synced") {
                    val trackedFileWasReleased: ScenarioSeed =
                        agentsFileWasCommitted.andThen {
                            givenCurrentLoadoutWasSynced()
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = trackedFileWasReleased)

                        then("it reports that it skipped AGENTS.md") {
                            execution.result.shouldContainInStdout("Skipped AGENTS.md because Git tracks it.")
                        }

                        then("it prints nothing to stderr") {
                            execution.result.shouldHaveNoUnexpectedStderr()
                        }
                    }
                }

                given("the working copy of AGENTS.md was deleted") {
                    val trackedFileIsMissing: ScenarioSeed =
                        agentsFileWasCommitted.andThen {
                            deleteWorkspaceFile(agentsFilePath)
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = trackedFileIsMissing)

                        then("it does not write AGENTS.md") {
                            execution.scenario.readWorkspaceFile(agentsFilePath).shouldBeNull()
                        }
                    }
                }

                given("the git index uses version 4") {
                    val indexUsesVersion4: ScenarioSeed =
                        agentsFileWasCommitted.andThen {
                            givenGitIndexUsesVersion4()
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = indexUsesVersion4)

                        then("it reports that it skipped AGENTS.md") {
                            execution.result.shouldContainInStdout("Skipped AGENTS.md because Git tracks it.")
                        }
                    }
                }

                given("a linked worktree was added") {
                    val linkedWorktreeWasAdded: ScenarioSeed =
                        agentsFileWasCommitted.andThen {
                            givenLinkedWorktreeWasAdded()
                        }

                    action("loadout use is run with default in the linked worktree") {
                        val execution by memoizedExecution(seed = linkedWorktreeWasAdded) {
                            runCommand("use", "default", workingDirectory = linkedWorktreePath())
                        }

                        then("it reports that it skipped AGENTS.md") {
                            execution.result.shouldContainInStdout("Skipped AGENTS.md because Git tracks it.")
                        }

                        then("it writes CLAUDE.md in the linked worktree") {
                            execution.scenario
                                .readGeneratedFileFromDirectory(execution.scenario.linkedWorktreePath(), claudeFilePath)
                                .shouldNotBeNull()
                        }
                    }
                }
            }

            given("every output file was committed to the repository") {
                val everyOutputFileWasCommitted: ScenarioSeed =
                    initializedRepository.andThen {
                        givenOutputFilesWereCommitted(claudeFilePath, agentsFilePath, geminiFilePath)
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = everyOutputFileWasCommitted)

                    then("it reports that no local output files were generated") {
                        execution.result.shouldContainInStdout("No local output files were generated.")
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }
            }

            given("the git index tracks AGENTS.md as Agents.md") {
                val indexUsesAnotherCase: ScenarioSeed =
                    initializedRepository.andThen {
                        givenGitIndexContains("Agents.md")
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = indexUsesAnotherCase)

                    then("it reports the spelling that Git tracks") {
                        execution.result.shouldContainInStdout(
                            "Skipped AGENTS.md because Git tracks it as Agents.md."
                        )
                    }
                }
            }

            given("the repository output files include a file inside a submodule") {
                val outputFileIsInSubmodule: ScenarioSeed =
                    initializedRepository.andThen {
                        givenRepositoryOutputFilesAreSet(claudeFilePath, NESTED_REPOSITORY_CLAUDE_FILE_PATH)
                        givenSubmoduleExists(NESTED_REPOSITORY_PATH)
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = outputFileIsInSubmodule)

                    then("it reports the conflict with the submodule") {
                        execution.result.shouldContainInStderr(
                            "$NESTED_REPOSITORY_CLAUDE_FILE_PATH: $NESTED_REPOSITORY_PATH is a separate Git repository"
                        )
                    }

                    then("it writes nothing inside the submodule") {
                        execution.scenario.readWorkspaceFile(NESTED_REPOSITORY_CLAUDE_FILE_PATH).shouldBeNull()
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("Loadout generated a file in a directory that became a separate repository") {
                val generatedFileIsInNestedRepository: ScenarioSeed =
                    initializedRepository.andThen {
                        givenRepositoryOutputFilesAreSet(claudeFilePath, NESTED_REPOSITORY_CLAUDE_FILE_PATH)
                        givenCurrentLoadoutWasSynced()
                        initializeGitRepository(workingDirectory = workspacePath(NESTED_REPOSITORY_PATH))
                    }

                given("the repository output files are set to CLAUDE.md") {
                    val nestedFileWasDropped: ScenarioSeed =
                        generatedFileIsInNestedRepository.andThen {
                            givenRepositoryOutputFilesAreSet(claudeFilePath)
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = nestedFileWasDropped)

                        then("it keeps the file in the separate repository") {
                            execution.scenario.readWorkspaceFile(NESTED_REPOSITORY_CLAUDE_FILE_PATH).shouldNotBeNull()
                        }

                        then("it reports that it no longer manages the file") {
                            execution.result.shouldContainInStderr(
                                "Kept $NESTED_REPOSITORY_CLAUDE_FILE_PATH, which Loadout no longer manages: " +
                                    "$NESTED_REPOSITORY_PATH is a separate Git repository."
                            )
                        }
                    }
                }
            }

            given("the repository settings list an output file outside the repository") {
                val outputFileOutsideRepository: ScenarioSeed =
                    initializedRepository.andThen {
                        givenRepositorySettingsListOutputFiles("../outside.md", NESTED_CLAUDE_FILE_PATH)
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = outputFileOutsideRepository)

                    then("it warns that the invalid output file was ignored") {
                        execution.result.shouldContainInStderr(INVALID_OUTSIDE_OUTPUT_FILE_WARNING)
                    }

                    then("it keeps managing the same output files") {
                        execution.scenario.readManagedPaths().shouldContainExactly(defaultOutputFilePaths)
                    }

                    then("it writes nothing outside the repository") {
                        execution.scenario.pathExists("../outside.md") shouldBe false
                    }
                }

                action("loadout sync is run with --adopt ../outside.md") {
                    val execution by memoizedAction(
                        "sync",
                        "--adopt",
                        "../outside.md",
                        seed = outputFileOutsideRepository,
                    )

                    then("it warns that the invalid output file was ignored") {
                        execution.result.shouldContainInStderr(INVALID_OUTSIDE_OUTPUT_FILE_WARNING)
                    }

                    then("it rejects ../outside.md because it is not an output file") {
                        execution.result.shouldContainInStderr(
                            "Cannot adopt ../outside.md because it is not an output file\n"
                        )
                    }
                }

                action("loadout init is run again") {
                    val execution by memoizedAction("init", seed = outputFileOutsideRepository)

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }

                    then("it warns that the invalid output file was ignored") {
                        execution.result.shouldContainInStderr(INVALID_OUTSIDE_OUTPUT_FILE_WARNING)
                    }
                }

                action("loadout config is run with --trust-fragment-host raw.githubusercontent.com") {
                    val execution by memoizedAction(
                        "config",
                        "--trust-fragment-host",
                        "raw.githubusercontent.com",
                        seed = outputFileOutsideRepository,
                    )

                    then("it warns that it removed the invalid output file") {
                        execution.result.shouldContainInStderr(
                            "Warning: Invalid output file '../outside.md' in .loadout.json was removed: "
                        )
                    }

                    then("it removes the invalid output file from the repository settings") {
                        execution.scenario.requireRepositorySettings().outputFiles.shouldNotBeNull()
                            .shouldContainExactly(NESTED_CLAUDE_FILE_PATH)
                    }
                }
            }

            given("the repository output files are set to CLAUDE.md and docs/CLAUDE.md") {
                val outputFilesIncludeDocs: ScenarioSeed =
                    initializedRepository.andThen {
                        givenRepositoryOutputFilesAreSet(claudeFilePath, NESTED_CLAUDE_FILE_PATH)
                    }

                action("loadout config is run with --fragments-home docs") {
                    val execution by memoizedCapturedExecution(
                        seed = outputFilesIncludeDocs,
                        capture = { requireRepositorySettings() },
                    ) { _ ->
                        runCommand("config", "--fragments-home", "docs")
                    }

                    then("it outputs a validation error naming docs/CLAUDE.md") {
                        execution.result.shouldContainInStderr(
                            "$OUTPUT_FILES_VALIDATION_ERROR: '$NESTED_CLAUDE_FILE_PATH' is inside docs/"
                        )
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }

                    then("it leaves the repository settings unchanged") {
                        execution.scenario.requireRepositorySettings() shouldBe execution.captured
                    }
                }
            }
        }
    }
})
