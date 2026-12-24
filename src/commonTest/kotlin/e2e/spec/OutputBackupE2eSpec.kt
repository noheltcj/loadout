@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import cli.Constants
import domain.policy.GENERATED_OUTPUT_HEADER
import e2e.support.CommandResult
import e2e.support.E2eBehaviorSuite
import e2e.support.E2eScenario
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.agentsFilePath
import e2e.support.andThen
import e2e.support.claudeFilePath
import e2e.support.firstFragmentContent
import e2e.support.geminiFilePath
import e2e.support.givenBackupFoldersAlreadyExistForTheCurrentTime
import e2e.support.givenDirectoryExistsOutsideWorkspace
import e2e.support.givenFileExistsOutsideWorkspace
import e2e.support.givenFragmentsHomeIsConfigured
import e2e.support.givenHandWrittenAgentFileExists
import e2e.support.givenInitAdoptedOutputFiles
import e2e.support.givenInitializedGitRepository
import e2e.support.givenLoadoutWasSelected
import e2e.support.givenLocalStateIsMissing
import e2e.support.givenLocalStateIsUnreadable
import e2e.support.givenOutputFileMatchesLoadout
import e2e.support.givenOutputFileWasEdited
import e2e.support.givenRepositoryOutputFilesAreSet
import e2e.support.givenSymbolicLinkExists
import e2e.support.givenTwoLoadoutsExistAndAlphaIsCurrent
import e2e.support.givenUninitializedGitRepository
import e2e.support.handWrittenAgentGuidance
import e2e.support.readManagedPaths
import e2e.support.requireBackupContent
import e2e.support.requireBackupPath
import e2e.support.requireBodyAfterGuidance
import e2e.support.requireWorkspaceFile
import e2e.support.secondFragmentContent
import e2e.support.shouldContainInStderr
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveActiveLoadoutName
import e2e.support.shouldHaveBodyAfterGuidance
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveNoBackups
import e2e.support.shouldHideDirectoryFromGitStatus
import e2e.support.unreadableLocalState
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldMatch
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith

private const val HAND_WRITTEN_AGENTS_GUIDANCE = "# Agent guidance\n\nRun the tests before committing.\n"
private const val OUTSIDE_BACKUPS_PATH = "outside-backups"
private const val OUTSIDE_TARGET_PATH = "outside/notes.md"
private const val OUTSIDE_TARGET_CONTENT = "## Notes kept outside the repository\n\nShared across projects.\n"
private const val MISSING_TARGET_PATH = "outside/missing.md"
private const val NOTES_FILE_PATH = "NOTES.md"
private const val FILE_BENEATH_NOTES_BACKUP_PATH = "NOTES.md.backup/AGENTS.md"

private fun E2eScenario.runSuggestedCommands(): CommandResult =
    commandsSuggestedAfterAdoption
        .map { command ->
            if (command.startsWith("loadout ")) {
                runCommand(*command.removePrefix("loadout ").split(' ').toTypedArray())
            } else {
                runExternalCommand("sh", "-c", command)
            }.also { result ->
                check(result.exitCode == 0) { "Suggested command '$command' failed:\n${result.output}" }
            }
        }
        .last()

class OutputBackupE2eSpec : E2eBehaviorSuite({
    context("output backup spec") {
        given("an uninitialized git repository with a hand-written CLAUDE.md") {
            val handWrittenClaudeFile: ScenarioSeed = {
                givenUninitializedGitRepository()
                givenHandWrittenAgentFileExists()
            }

            action("loadout init is run") {
                val execution by memoizedAction("init", seed = handWrittenClaudeFile)

                then("it leaves CLAUDE.md unchanged") {
                    execution.scenario.readWorkspaceFile(claudeFilePath) shouldBe handWrittenAgentGuidance
                }

                then("it creates no backup") {
                    execution.scenario.shouldHaveNoBackups()
                }
            }

            action("loadout init is run with --adopt CLAUDE.md") {
                val execution by memoizedAction("init", "--adopt", claudeFilePath, seed = handWrittenClaudeFile)

                then("it saves the hand-written content to a backup under .loadout-backups") {
                    execution.scenario.requireBackupContent(claudeFilePath) shouldBe handWrittenAgentGuidance
                }

                then("it writes the generated CLAUDE.md") {
                    execution.scenario.requireWorkspaceFile(claudeFilePath) shouldStartWith GENERATED_OUTPUT_HEADER
                }

                then("it reports the backup path and the reason on stderr") {
                    execution.result.shouldContainInStderr(
                        "Warning: Backed up CLAUDE.md to ${execution.scenario.requireBackupPath(claudeFilePath)}; " +
                            "Loadout did not generate it."
                    )
                }

                then("it suggests moving the backup into a fragment") {
                    execution.result.shouldContainInStderr(
                        "  mv ${execution.scenario.requireBackupPath(claudeFilePath)} fragments/claude.md"
                    )
                }

                then("it suggests linking that fragment to the default loadout") {
                    execution.result.shouldContainInStderr("loadout fragment link fragments/claude.md --to default")
                }

                then("it leaves the backup out of git status") {
                    execution.scenario.shouldHideDirectoryFromGitStatus(Constants.BACKUPS_DIR)
                }
            }

            given("loadout init then adopted CLAUDE.md") {
                val claudeFileWasAdopted: ScenarioSeed =
                    handWrittenClaudeFile.andThen {
                        givenInitAdoptedOutputFiles(claudeFilePath)
                    }

                action("the commands that init suggested are run verbatim") {
                    val execution by memoizedExecution(seed = claudeFileWasAdopted) {
                        runSuggestedCommands()
                    }

                    then("it composes the hand-written guidance into CLAUDE.md") {
                        execution.scenario.requireBodyAfterGuidance() shouldContain "Prefer small pull requests."
                    }
                }
            }

            given("the fragments home starts with a dash") {
                val dashedFragmentsHome = handWrittenClaudeFile.andThen { givenFragmentsHomeIsConfigured("-guides") }

                action("loadout init is run with --adopt CLAUDE.md") {
                    val execution by memoizedAction("init", "--adopt", claudeFilePath, seed = dashedFragmentsHome)

                    then("it suggests a first fragment link that ends the options before the path") {
                        execution.result.shouldContainInStdout(
                            "  loadout fragment link --to default -- -guides/conventions.md\n"
                        )
                    }
                }

                given("loadout init then adopted CLAUDE.md") {
                    val claudeFileWasAdopted = dashedFragmentsHome.andThen {
                        givenInitAdoptedOutputFiles(claudeFilePath)
                    }

                    action("the commands that init suggested are run verbatim") {
                        val execution by memoizedExecution(seed = claudeFileWasAdopted) { runSuggestedCommands() }

                        then("it composes the hand-written guidance into CLAUDE.md") {
                            execution.scenario.requireBodyAfterGuidance() shouldContain "Prefer small pull requests."
                        }
                    }
                }
            }

            given("a hand-written AGENTS.md also exists") {
                val handWrittenAgentFiles: ScenarioSeed =
                    handWrittenClaudeFile.andThen {
                        givenHandWrittenAgentFileExists(agentsFilePath, HAND_WRITTEN_AGENTS_GUIDANCE)
                    }

                action("loadout init is run with --adopt CLAUDE.md and --adopt AGENTS.md") {
                    val execution by memoizedAction(
                        "init",
                        "--adopt",
                        claudeFilePath,
                        "--adopt",
                        agentsFilePath,
                        seed = handWrittenAgentFiles,
                    )

                    then("it reports the backup of AGENTS.md") {
                        execution.result.shouldContainInStderr(execution.scenario.requireBackupPath(agentsFilePath))
                    }

                    then("it suggests creating the fragments directory once") {
                        execution.result.stderr.lines().count { line -> line.startsWith("  mkdir -p ") } shouldBe 1
                    }

                    then("it suggests running loadout sync once") {
                        execution.result.stderr.lines().count { line -> line == "  loadout sync" } shouldBe 1
                    }
                }

                given("loadout init then adopted both files") {
                    val bothFilesWereAdopted: ScenarioSeed =
                        handWrittenAgentFiles.andThen {
                            givenInitAdoptedOutputFiles(claudeFilePath, agentsFilePath)
                        }

                    action("the commands that init suggested are run verbatim") {
                        val execution by memoizedExecution(seed = bothFilesWereAdopted) {
                            runSuggestedCommands()
                        }

                        then("it composes the hand-written CLAUDE.md guidance into CLAUDE.md") {
                            execution.scenario.requireBodyAfterGuidance() shouldContain "Prefer small pull requests."
                        }

                        then("it composes the hand-written AGENTS.md guidance into CLAUDE.md") {
                            execution.scenario.requireBodyAfterGuidance() shouldContain
                                "Run the tests before committing."
                        }
                    }
                }
            }

            given("fragments/claude.md already exists") {
                val fragmentNameIsTaken: ScenarioSeed =
                    handWrittenClaudeFile.andThen {
                        seedFragment("fragments/claude.md", "## Existing\n\nExisting fragment")
                    }

                action("loadout init is run with --adopt CLAUDE.md") {
                    val execution by memoizedAction("init", "--adopt", claudeFilePath, seed = fragmentNameIsTaken)

                    then("it suggests a fragment path that does not replace the existing fragment") {
                        execution.result.shouldContainInStderr(
                            "mv ${execution.scenario.requireBackupPath(claudeFilePath)} fragments/claude-2.md"
                        )
                    }
                }
            }
        }

        given("the output files NOTES.md and NOTES.md.backup/AGENTS.md are hand-written") {
            val secondBackupCannotBeSaved: ScenarioSeed = {
                givenInitializedGitRepository()
                givenRepositoryOutputFilesAreSet(NOTES_FILE_PATH, FILE_BENEATH_NOTES_BACKUP_PATH)
                givenHandWrittenAgentFileExists(NOTES_FILE_PATH)
                givenHandWrittenAgentFileExists(FILE_BENEATH_NOTES_BACKUP_PATH)
            }

            action("loadout sync is run with --adopt for both files") {
                val execution by memoizedAction(
                    "sync",
                    "--adopt",
                    NOTES_FILE_PATH,
                    "--adopt",
                    FILE_BENEATH_NOTES_BACKUP_PATH,
                    seed = secondBackupCannotBeSaved,
                )

                then("it reports the completed backup") {
                    execution.result.shouldContainInStderr(
                        "Warning: Backed up NOTES.md to ${execution.scenario.requireBackupPath(NOTES_FILE_PATH)}; " +
                            "Loadout did not generate it."
                    )
                }

                then("it reports the failed backup") {
                    execution.result.shouldContainInStderr(
                        "Could not back up NOTES.md.backup/AGENTS.md, so no output files were changed: "
                    )
                }

                then("it suggests no fragment move") {
                    execution.result.stderr shouldNotContain "loadout fragment link"
                }

                then("it suggests the same command to try again") {
                    execution.result.shouldContainInStderr(
                        "To try again, run:\n" +
                            "  loadout sync --adopt NOTES.md --adopt NOTES.md.backup/AGENTS.md\n"
                    )
                }

                then("it leaves the first file unchanged") {
                    execution.scenario.readWorkspaceFile(NOTES_FILE_PATH) shouldBe handWrittenAgentGuidance
                }

                then("it leaves the backup out of git status") {
                    execution.scenario.shouldHideDirectoryFromGitStatus(Constants.BACKUPS_DIR)
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }
        }

        given("two loadouts exist and alpha is current") {
            val alphaIsCurrent: ScenarioSeed = {
                givenTwoLoadoutsExistAndAlphaIsCurrent()
            }

            action("loadout use is run with beta") {
                val execution by memoizedAction("use", "beta", seed = alphaIsCurrent)

                then("it creates no backup") {
                    execution.scenario.shouldHaveNoBackups()
                }
            }

            given("CLAUDE.md was replaced with hand-written content") {
                val claudeFileWasReplaced: ScenarioSeed =
                    alphaIsCurrent.andThen {
                        givenHandWrittenAgentFileExists()
                    }

                action("loadout use is run with beta") {
                    val execution by memoizedAction("use", "beta", seed = claudeFileWasReplaced)

                    then("it leaves CLAUDE.md unchanged") {
                        execution.scenario.readWorkspaceFile(claudeFilePath) shouldBe handWrittenAgentGuidance
                    }

                    then("it leaves the other output files unchanged") {
                        execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent, agentsFilePath)
                    }

                    then("it keeps alpha as current") {
                        execution.scenario.shouldHaveActiveLoadoutName("alpha")
                    }

                    then("it creates no backup") {
                        execution.scenario.shouldHaveNoBackups()
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                action("loadout use is run with beta and --adopt CLAUDE.md") {
                    val execution by memoizedAction(
                        "use",
                        "beta",
                        "--adopt",
                        claudeFilePath,
                        seed = claudeFileWasReplaced,
                    )

                    then("it saves the hand-written content to a backup") {
                        execution.scenario.requireBackupContent(claudeFilePath) shouldBe handWrittenAgentGuidance
                    }

                    then("it writes beta's composed body to CLAUDE.md") {
                        execution.scenario.shouldHaveBodyAfterGuidance(secondFragmentContent)
                    }

                    then("it marks beta as current") {
                        execution.scenario.shouldHaveActiveLoadoutName("beta")
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = claudeFileWasReplaced)

                    then("it leaves CLAUDE.md unchanged") {
                        execution.scenario.readWorkspaceFile(claudeFilePath) shouldBe handWrittenAgentGuidance
                    }

                    then("it creates no backup") {
                        execution.scenario.shouldHaveNoBackups()
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                action("loadout sync is run with --adopt CLAUDE.md") {
                    val execution by memoizedAction("sync", "--adopt", claudeFilePath, seed = claudeFileWasReplaced)

                    then("it saves the hand-written content to a backup") {
                        execution.scenario.requireBackupContent(claudeFilePath) shouldBe handWrittenAgentGuidance
                    }

                    then("it restores alpha's composed body in CLAUDE.md") {
                        execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                    }
                }

                given("a backup folder already exists for the current time") {
                    val backupFolderIsTaken: ScenarioSeed =
                        claudeFileWasReplaced.andThen {
                            givenBackupFoldersAlreadyExistForTheCurrentTime()
                        }

                    action("loadout use is run with beta and --adopt CLAUDE.md") {
                        val execution by memoizedAction(
                            "use",
                            "beta",
                            "--adopt",
                            claudeFilePath,
                            seed = backupFolderIsTaken,
                        )

                        then("it saves the backup in a folder with a numeric suffix") {
                            execution.scenario.requireBackupPath(claudeFilePath) shouldMatch
                                Regex("""\.loadout-backups/\d{8}T\d{6}Z-2/CLAUDE\.md\.backup""")
                        }
                    }
                }

                given(".loadout-backups is a symbolic link to a directory outside the repository") {
                    val backupsDirectoryIsSymbolicLink: ScenarioSeed =
                        claudeFileWasReplaced.andThen {
                            val target = givenDirectoryExistsOutsideWorkspace(OUTSIDE_BACKUPS_PATH)
                            givenSymbolicLinkExists(Constants.BACKUPS_DIR, target)
                        }

                    action("loadout use is run with beta and --adopt CLAUDE.md") {
                        val execution by memoizedAction(
                            "use",
                            "beta",
                            "--adopt",
                            claudeFilePath,
                            seed = backupsDirectoryIsSymbolicLink,
                        )

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }

                        then("it reports that it never writes through the symbolic link") {
                            execution.result.shouldContainInStderr(
                                "${Constants.BACKUPS_DIR} is a symbolic link, and Loadout never writes through one"
                            )
                        }

                        then("it writes nothing into the link's target") {
                            execution.scenario.listHomeFiles(OUTSIDE_BACKUPS_PATH).shouldBeEmpty()
                        }

                        then("it leaves CLAUDE.md unchanged") {
                            execution.scenario.readWorkspaceFile(claudeFilePath) shouldBe handWrittenAgentGuidance
                        }
                    }
                }

                given("a file occupies the .loadout-backups path") {
                    val backupsPathIsAFile: ScenarioSeed =
                        claudeFileWasReplaced.andThen {
                            writeWorkspaceFile(Constants.BACKUPS_DIR, "not a directory\n")
                        }

                    action("loadout use is run with beta and --adopt CLAUDE.md") {
                        val execution by memoizedAction(
                            "use",
                            "beta",
                            "--adopt",
                            claudeFilePath,
                            seed = backupsPathIsAFile,
                        )

                        then("it reports that it could not back up CLAUDE.md") {
                            execution.result.shouldContainInStderr(
                                "Could not back up CLAUDE.md, so no output files were changed: "
                            )
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }

                        then("it leaves CLAUDE.md unchanged") {
                            execution.scenario.readWorkspaceFile(claudeFilePath) shouldBe handWrittenAgentGuidance
                        }

                        then("it leaves the other output files unchanged") {
                            execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent, agentsFilePath)
                        }
                    }
                }
            }

            given("CLAUDE.md was edited to match beta") {
                val claudeFileMatchesBeta: ScenarioSeed =
                    alphaIsCurrent.andThen {
                        givenOutputFileMatchesLoadout(claudeFilePath, "beta")
                    }

                action("loadout use is run with beta") {
                    val execution by memoizedAction("use", "beta", seed = claudeFileMatchesBeta)

                    then("it reports that it no longer manages CLAUDE.md and how to manage it again") {
                        execution.result.shouldContainInStderr(
                            "Kept CLAUDE.md, which Loadout no longer manages: it was edited.\n" +
                                "It already matches the loadout. To manage it again, run: " +
                                "loadout sync --adopt CLAUDE.md\n"
                        )
                    }

                    then("it records the other output files") {
                        execution.scenario.readManagedPaths().shouldContainExactly(agentsFilePath, geminiFilePath)
                    }
                }

                action("loadout use is run with beta and --adopt CLAUDE.md") {
                    val execution by memoizedAction(
                        "use",
                        "beta",
                        "--adopt",
                        claudeFilePath,
                        seed = claudeFileMatchesBeta,
                    )

                    then("it reports the backup path and the reason on stderr") {
                        execution.result.shouldContainInStderr(
                            "Warning: Backed up CLAUDE.md to " +
                                "${execution.scenario.requireBackupPath(claudeFilePath)}; " +
                                "it was edited after Loadout generated it."
                        )
                    }

                    then("it reports that it now manages CLAUDE.md") {
                        execution.result.shouldContainInStdout("Loadout now manages CLAUDE.md.")
                    }
                }
            }

            given("the local state is missing") {
                val localStateIsMissing: ScenarioSeed =
                    alphaIsCurrent.andThen {
                        givenLocalStateIsMissing()
                    }

                action("loadout use is run with alpha") {
                    val execution by memoizedAction("use", "alpha", seed = localStateIsMissing)

                    then("it reports how to manage the matching CLAUDE.md") {
                        execution.result.shouldContainInStdout(
                            "CLAUDE.md already matches, but Loadout does not manage it. " +
                                "To manage it, run: loadout sync --adopt CLAUDE.md\n"
                        )
                    }

                    then("it records no output files") {
                        execution.scenario.readManagedPaths().shouldBeEmpty()
                    }

                    then("it creates no backup") {
                        execution.scenario.shouldHaveNoBackups()
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }

                given("alpha was then selected again") {
                    val matchingFilesAreUnmanaged: ScenarioSeed =
                        localStateIsMissing.andThen {
                            givenLoadoutWasSelected("alpha")
                        }

                    action("loadout sync is run with --adopt CLAUDE.md") {
                        val execution by memoizedCapturedExecution(
                            seed = matchingFilesAreUnmanaged,
                            capture = { requireWorkspaceFile(claudeFilePath) },
                        ) { _ ->
                            runCommand("sync", "--adopt", claudeFilePath)
                        }

                        then("it saves the matching content to a backup") {
                            execution.scenario.requireBackupContent(claudeFilePath) shouldBe execution.captured
                        }

                        then("it reports that it now manages CLAUDE.md") {
                            execution.result.shouldContainInStdout("Loadout now manages CLAUDE.md.")
                        }

                        then("it suggests no fragment move") {
                            execution.result.stderr shouldNotContain "loadout fragment link"
                        }

                        then("it records only CLAUDE.md") {
                            execution.scenario.readManagedPaths().shouldContainExactly(claudeFilePath)
                        }
                    }
                }

                given("CLAUDE.md was edited") {
                    val editedFileHasNoRecord: ScenarioSeed =
                        localStateIsMissing.andThen {
                            givenOutputFileWasEdited(claudeFilePath)
                        }

                    action("loadout use is run with alpha") {
                        val execution by memoizedCapturedExecution(
                            seed = editedFileHasNoRecord,
                            capture = { requireWorkspaceFile(claudeFilePath) },
                        ) { _ ->
                            runCommand("use", "alpha")
                        }

                        then("it leaves CLAUDE.md unchanged") {
                            execution.scenario.readWorkspaceFile(claudeFilePath) shouldBe execution.captured
                        }

                        then("it reports that Loadout has no record of writing CLAUDE.md") {
                            execution.result.shouldContainInStderr("CLAUDE.md: Loadout has no record of writing it")
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }
                    }
                }
            }

            given("the local state cannot be read") {
                val localStateIsUnreadable: ScenarioSeed =
                    alphaIsCurrent.andThen {
                        givenLocalStateIsUnreadable()
                    }

                given("CLAUDE.md was edited") {
                    val editedFileHasUnreadableRecord: ScenarioSeed =
                        localStateIsUnreadable.andThen {
                            givenOutputFileWasEdited(claudeFilePath)
                        }

                    action("loadout use is run with alpha") {
                        val execution by memoizedCapturedExecution(
                            seed = editedFileHasUnreadableRecord,
                            capture = { requireWorkspaceFile(claudeFilePath) },
                        ) { _ ->
                            runCommand("use", "alpha")
                        }

                        then("it leaves CLAUDE.md unchanged") {
                            execution.scenario.readWorkspaceFile(claudeFilePath) shouldBe execution.captured
                        }

                        then("it warns that Loadout has no record of the files it wrote") {
                            execution.result.shouldContainInStderr("so Loadout has no record of the files it wrote.")
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }
                    }
                }

                action("loadout use is run with beta") {
                    val execution by memoizedAction("use", "beta", seed = localStateIsUnreadable)

                    then("it leaves the previous CLAUDE.md in place") {
                        execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                    }

                    then("it suggests adopting every output file") {
                        execution.result.shouldContainInStderr(
                            "  loadout use beta --adopt CLAUDE.md --adopt AGENTS.md --adopt GEMINI.md\n"
                        )
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                action("loadout use is run with beta, --adopt CLAUDE.md, --adopt AGENTS.md, and --adopt GEMINI.md") {
                    val execution by memoizedCapturedExecution(
                        seed = localStateIsUnreadable,
                        capture = { requireWorkspaceFile(claudeFilePath) },
                    ) { _ ->
                        runCommand(
                            "use",
                            "beta",
                            "--adopt",
                            claudeFilePath,
                            "--adopt",
                            agentsFilePath,
                            "--adopt",
                            geminiFilePath,
                        )
                    }

                    then("it backs up the previous CLAUDE.md") {
                        execution.scenario.requireBackupContent(claudeFilePath) shouldBe execution.captured
                    }

                    then("it backs up the unreadable local state") {
                        execution.scenario.requireBackupContent(Constants.LOCAL_LOADOUT_STATE_FILE) shouldBe
                            unreadableLocalState
                    }

                    then("it warns that Loadout has no record of the files it wrote") {
                        execution.result.shouldContainInStderr("so Loadout has no record of the files it wrote.\n")
                    }

                    then("it reports where it saved the copy of the local state") {
                        execution.result.shouldContainInStderr(
                            "Saved a copy of .loadout.local.json to " +
                                "${execution.scenario.requireBackupPath(Constants.LOCAL_LOADOUT_STATE_FILE)}. " +
                                "Files that Loadout wrote earlier may need --adopt.\n"
                        )
                    }

                    then("it reports that Loadout had no record of writing CLAUDE.md") {
                        execution.result.shouldContainInStderr(
                            "Warning: Backed up CLAUDE.md to " +
                                "${execution.scenario.requireBackupPath(claudeFilePath)}; " +
                                "Loadout had no record of writing it."
                        )
                    }

                    then("it writes beta's composed body to CLAUDE.md") {
                        execution.scenario.shouldHaveBodyAfterGuidance(secondFragmentContent)
                    }

                    then("it marks beta as current") {
                        execution.scenario.shouldHaveActiveLoadoutName("beta")
                    }
                }
            }

            given("CLAUDE.md was replaced with a symbolic link to a file outside the repository") {
                val claudeFileIsSymbolicLink: ScenarioSeed =
                    alphaIsCurrent.andThen {
                        val target = givenFileExistsOutsideWorkspace(OUTSIDE_TARGET_PATH, OUTSIDE_TARGET_CONTENT)
                        deleteWorkspaceFile(claudeFilePath)
                        givenSymbolicLinkExists(claudeFilePath, target)
                    }

                action("loadout use is run with beta") {
                    val execution by memoizedAction("use", "beta", seed = claudeFileIsSymbolicLink)

                    then("it leaves the link's target unchanged") {
                        execution.scenario.readHomeFile(OUTSIDE_TARGET_PATH) shouldBe OUTSIDE_TARGET_CONTENT
                    }

                    then("it keeps the link") {
                        execution.scenario.workspacePathIsSymbolicLink(claudeFilePath) shouldBe true
                    }

                    then("it reports the conflict with the link") {
                        execution.result.shouldContainInStderr("CLAUDE.md: it is a symbolic link")
                    }

                    then("it leaves the other output files unchanged") {
                        execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent, agentsFilePath)
                    }

                    then("it keeps alpha as current") {
                        execution.scenario.shouldHaveActiveLoadoutName("alpha")
                    }

                    then("it creates no backup") {
                        execution.scenario.shouldHaveNoBackups()
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("CLAUDE.md was replaced with a symbolic link to a missing file") {
                val claudeFileIsDanglingLink: ScenarioSeed =
                    alphaIsCurrent.andThen {
                        deleteWorkspaceFile(claudeFilePath)
                        givenDirectoryExistsOutsideWorkspace(MISSING_TARGET_PATH.substringBeforeLast('/'))
                        givenSymbolicLinkExists(claudeFilePath, homePath(MISSING_TARGET_PATH))
                    }

                action("loadout use is run with beta") {
                    val execution by memoizedAction("use", "beta", seed = claudeFileIsDanglingLink)

                    then("it reports the conflict with the link") {
                        execution.result.shouldContainInStderr("CLAUDE.md: it is a symbolic link")
                    }

                    then("it does not create the link's target") {
                        execution.scenario.readHomeFile(MISSING_TARGET_PATH).shouldBeNull()
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }
        }
    }
})
