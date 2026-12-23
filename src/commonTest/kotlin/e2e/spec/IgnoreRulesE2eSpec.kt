@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import cli.Constants
import domain.entity.RepositorySettings
import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.agentsFilePath
import e2e.support.andThen
import e2e.support.claudeFilePath
import e2e.support.defaultOutputFilePaths
import e2e.support.gitExcludeFilePath
import e2e.support.gitExcludeLockPath
import e2e.support.gitIgnoreRulesWarning
import e2e.support.gitInfoDirectoryPath
import e2e.support.gitignorePath
import e2e.support.givenAdoptionWasRejected
import e2e.support.givenAnotherProcessLocks
import e2e.support.givenCurrentLoadoutWasSynced
import e2e.support.givenDirectoryIsReadOnly
import e2e.support.givenDirectoryIsWritableAgain
import e2e.support.givenFileExistsOutsideWorkspace
import e2e.support.givenFragmentWasLinked
import e2e.support.givenFragmentsHomeIsConfigured
import e2e.support.givenGitExcludeFileContains
import e2e.support.givenGitExcludeFileIsNotUtf8
import e2e.support.givenGitIgnoreRulesCouldNotBeUpdatedBy
import e2e.support.givenGitInfoDirectoryIsMissing
import e2e.support.givenGitRepositoryInitializedInLocalMode
import e2e.support.givenHandWrittenAgentFileExists
import e2e.support.givenInitializedGitRepository
import e2e.support.givenLinkedWorktreeIsLocked
import e2e.support.givenLinkedWorktreeIsRecordedWithRelativePath
import e2e.support.givenLinkedWorktreeOutputFilesAreSet
import e2e.support.givenLinkedWorktreeWasAdded
import e2e.support.givenLinkedWorktreeWasDeletedByHand
import e2e.support.givenLinkedWorktreeWasInitializedAndThenRemoved
import e2e.support.givenLinkedWorktreeWasInitializedInLocalMode
import e2e.support.givenLinkedWorktreeWasMovedByHand
import e2e.support.givenLoadoutWasSelected
import e2e.support.givenLocalMarkdownSourceExists
import e2e.support.givenLocalModeWasInitialized
import e2e.support.givenLocalStateIsMissing
import e2e.support.givenLocalStateIsUnreadable
import e2e.support.givenNoLoadoutCanBeSelected
import e2e.support.givenOutputFileWasEdited
import e2e.support.givenOutputFilesWereCommitted
import e2e.support.givenRepositoryOutputFilesAreSet
import e2e.support.givenRepositorySettingsAreUnreadable
import e2e.support.givenRepositorySettingsNameFragmentsHome
import e2e.support.givenSymbolicLinkExists
import e2e.support.givenTwoValidLoadoutsExist
import e2e.support.givenUninitializedGitRepository
import e2e.support.linkedWorktreeName
import e2e.support.linkedWorktreePath
import e2e.support.localSourcePath
import e2e.support.nestedAgentFilePath
import e2e.support.requireRepositorySettings
import e2e.support.requireWorkspaceFile
import e2e.support.shouldBeHiddenFromGitStatus
import e2e.support.shouldBeIgnoredByWorktreeExcludeSection
import e2e.support.shouldBeIgnoredInGitStatus
import e2e.support.shouldBeVisibleToGitStatus
import e2e.support.shouldContainInStderr
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveGeneratedFiles
import e2e.support.shouldHaveGitLocalConfig
import e2e.support.shouldHaveNoUnexpectedStderr
import e2e.support.shouldHaveNoUntrackedFilesInGitStatus
import e2e.support.shouldHaveWorktreeExcludeSection
import e2e.support.shouldHideDirectoryFromGitStatus
import e2e.support.shouldListOnlyInWorktreeExcludeSection
import e2e.support.shouldNotHaveWorktreeExcludeSection
import e2e.support.worktreeExcludeSectionStartMarker
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldContainInOrder
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith

private const val LINKED_WORKTREE_EXCLUDE_KEY = "worktrees/$linkedWorktreeName"
private const val MAIN_WORKTREE_EXCLUDE_KEY = "main"
private const val MOVED_WORKTREE_NAME = "moved-feature"
private const val OUTSIDE_EXCLUDE_PATH = "shared-git-exclude"
private const val USER_EXCLUDE_LINES = "\n# Personal files\r\n*.local\r\n\n\nscratch/  \n\n"
private const val OLD_HOME_FRAGMENT_PATH = "fragments/notes.md"
private const val NEW_HOME_FRAGMENT_PATH = "guidance/notes.md"
private const val NOTES_FRAGMENT = "## Notes\n\nLocal notes"

class IgnoreRulesE2eSpec : E2eBehaviorSuite({
    context("ignore rules spec") {
        given("an uninitialized git repository") {
            val uninitializedGitRepository: ScenarioSeed = {
                givenUninitializedGitRepository()
            }

            action("loadout init is run") {
                val execution by memoizedCapturedExecution(
                    seed = uninitializedGitRepository,
                    capture = { requireWorkspaceFile(gitignorePath) },
                ) { _ ->
                    runCommand("init")
                }

                then("it leaves .gitignore unchanged") {
                    execution.scenario.requireWorkspaceFile(gitignorePath) shouldBe execution.captured
                }

                then("it leaves no generated output untracked in git status") {
                    execution.scenario.shouldBeHiddenFromGitStatus(*defaultOutputFilePaths.toTypedArray())
                }

                then("it keeps the local runtime state out of git status") {
                    execution.scenario.shouldBeHiddenFromGitStatus(Constants.LOCAL_LOADOUT_STATE_FILE)
                }

                then("it leaves the loadout definitions visible to git status") {
                    execution.scenario.shouldBeVisibleToGitStatus("${Constants.LOADOUTS_DIR}/default.json")
                }

                then("it leaves the repository settings visible to git status") {
                    execution.scenario.shouldBeVisibleToGitStatus(Constants.REPOSITORY_SETTINGS_FILE)
                }

                then("it reports that it configured git to ignore Loadout files in .git/info/exclude") {
                    execution.result.shouldContainInStdout(
                        "Configured Git to ignore Loadout files in $gitExcludeFilePath (Shared mode)"
                    )
                }
            }

            action("loadout init is run with --mode local") {
                val execution by memoizedCapturedExecution(
                    seed = uninitializedGitRepository,
                    capture = { requireWorkspaceFile(gitignorePath) },
                ) { _ ->
                    runCommand("init", "--mode", "local")
                }

                then("it leaves .gitignore unchanged") {
                    execution.scenario.requireWorkspaceFile(gitignorePath) shouldBe execution.captured
                }

                then("it leaves no Loadout file untracked in git status") {
                    execution.scenario.shouldHaveNoUntrackedFilesInGitStatus()
                }
            }

            given("its exclude file is not valid UTF-8") {
                val excludeFileIsNotUtf8: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenGitExcludeFileIsNotUtf8()
                    }

                action("loadout init is run with --mode local") {
                    val execution by memoizedAction("init", "--mode", "local", seed = excludeFileIsNotUtf8)

                    then("it says to repeat init in local mode after the conversion") {
                        execution.result.shouldContainInStderr(
                            "$gitIgnoreRulesWarning: $gitExcludeFilePath is not valid UTF-8. " +
                                "Convert it to UTF-8 and run 'loadout init --mode local'.\n"
                        )
                    }

                    then("it does not claim that the loadout configuration is hidden from the team") {
                        execution.result.stdout shouldNotContain "Note: In local mode"
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }

                given("a hand-written CLAUDE.md exists") {
                    val handWrittenClaudeFile: ScenarioSeed =
                        excludeFileIsNotUtf8.andThen {
                            givenHandWrittenAgentFileExists()
                        }

                    action("loadout init is run with --mode local and --adopt CLAUDE.md") {
                        val execution by memoizedAction(
                            "init",
                            "--mode",
                            "local",
                            "--adopt",
                            claudeFilePath,
                            seed = handWrittenClaudeFile,
                        )

                        then("it ends the commands that link the fragment with init in local mode") {
                            execution.result.shouldContainInStderr(
                                "  loadout fragment link fragments/claude.md --to default\n" +
                                    "  loadout init --mode local\n"
                            )
                        }
                    }
                }

                given("loadout init ran with --mode local") {
                    val localModeWasNotRecorded: ScenarioSeed =
                        excludeFileIsNotUtf8.andThen {
                            givenGitIgnoreRulesCouldNotBeUpdatedBy("init", "--mode", "local")
                        }

                    action("loadout use is run with default") {
                        val execution by memoizedAction("use", "default", seed = localModeWasNotRecorded)

                        then("it says to record local mode before the next sync") {
                            execution.result.shouldContainInStderr(
                                "Convert it to UTF-8, run 'loadout init --mode local' if this repository uses " +
                                    "local mode, and then run 'loadout sync'.\n"
                            )
                        }
                    }
                }

                given("loadout init ran with --mode local and then CLAUDE.md was edited") {
                    val claudeFileWasEdited: ScenarioSeed =
                        excludeFileIsNotUtf8.andThen {
                            givenGitIgnoreRulesCouldNotBeUpdatedBy("init", "--mode", "local")
                            givenOutputFileWasEdited(claudeFilePath)
                        }

                    action("loadout use is run with default and --adopt CLAUDE.md") {
                        val execution by memoizedAction(
                            "use",
                            "default",
                            "--adopt",
                            claudeFilePath,
                            seed = claudeFileWasEdited,
                        )

                        then("it says how to record local mode before it reports the backup") {
                            execution.result.stderr.shouldContainInOrder(
                                "run 'loadout init --mode local' if this repository uses local mode",
                                "Backed up CLAUDE.md",
                            )
                        }
                    }
                }

                given("loadout init ran with --mode local and then the file was converted") {
                    val excludeFileWasConverted: ScenarioSeed =
                        excludeFileIsNotUtf8.andThen {
                            givenGitIgnoreRulesCouldNotBeUpdatedBy("init", "--mode", "local")
                            givenGitExcludeFileContains("*.local\n")
                        }

                    action("loadout init is run with --mode local again") {
                        val execution by memoizedAction("init", "--mode", "local", seed = excludeFileWasConverted)

                        then("it leaves no Loadout file untracked in git status") {
                            execution.scenario.shouldHaveNoUntrackedFilesInGitStatus()
                        }
                    }
                }
            }

            given("another process holds the exclude file's lock") {
                val excludeLockIsHeld: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenAnotherProcessLocks(gitExcludeLockPath)
                    }

                action("loadout init is run with --mode local") {
                    val execution by memoizedAction("init", "--mode", "local", seed = excludeLockIsHeld)

                    then("it says to repeat init in local mode once the lock is free") {
                        execution.result.shouldContainInStderr(
                            "$gitIgnoreRulesWarning: Another process is using $gitExcludeLockPath. " +
                                "Wait for it to finish and run 'loadout init --mode local'.\n"
                        )
                    }
                }
            }

            given("two loadouts exist, none is selected, and a hand-written CLAUDE.md exists") {
                val noLoadoutIsSelected: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenTwoValidLoadoutsExist()
                        givenHandWrittenAgentFileExists()
                    }

                given("loadout init --mode local rejected --adopt CLAUDE.md, and init was run as it suggested") {
                    val firstSuggestedCommandWasRun: ScenarioSeed =
                        noLoadoutIsSelected.andThen {
                            givenAdoptionWasRejected("init", "--mode", "local", "--adopt", claudeFilePath)
                            givenLocalModeWasInitialized()
                        }

                    action("loadout use is run with alpha and --adopt CLAUDE.md, as it suggested") {
                        val execution by memoizedAction(
                            "use",
                            "alpha",
                            "--adopt",
                            claudeFilePath,
                            seed = firstSuggestedCommandWasRun,
                        )

                        then("it leaves the loadouts hidden from git status") {
                            execution.scenario.shouldHideDirectoryFromGitStatus(Constants.LOADOUTS_DIR)
                        }
                    }
                }
            }

            action("loadout config is run with --fragments-home guidance") {
                val execution by memoizedAction(
                    "config",
                    "--fragments-home",
                    "guidance",
                    seed = uninitializedGitRepository,
                )

                then("it adds no Loadout section to the exclude file") {
                    execution.scenario.readGitExcludeFile().orEmpty() shouldNotContain "loadout"
                }
            }

            given("a hand-written packages/api/CLAUDE.md exists") {
                val handWrittenNestedAgentFile: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        writeWorkspaceFile(nestedAgentFilePath, "# API guidance\n")
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = handWrittenNestedAgentFile)

                    then("it leaves packages/api/CLAUDE.md visible to git status") {
                        execution.scenario.shouldBeVisibleToGitStatus(nestedAgentFilePath)
                    }
                }
            }

            given("a custom fragments home is configured") {
                val customFragmentsHome: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenFragmentsHomeIsConfigured("guidance/library")
                        seedFragment("guidance/library/notes.md", "## Notes\n\nLocal notes")
                        seedFragment("fragments/shared.md", "## Shared\n\nShared notes")
                    }

                action("loadout init is run with --mode local") {
                    val execution by memoizedAction("init", "--mode", "local", seed = customFragmentsHome)

                    then("it leaves no file in the configured fragments home untracked in git status") {
                        execution.scenario.shouldHideDirectoryFromGitStatus("guidance/library")
                    }

                    then("it leaves the default fragments directory visible to git status") {
                        execution.scenario.shouldBeVisibleToGitStatus("fragments/shared.md")
                    }
                }

                given("local mode was initialized and a linked worktree without an exclude section holds fragments") {
                    val linkedWorktreeHasNoSection: ScenarioSeed =
                        customFragmentsHome.andThen {
                            givenLocalModeWasInitialized()
                            givenLinkedWorktreeWasAdded()
                            listOf(OLD_HOME_FRAGMENT_PATH, NEW_HOME_FRAGMENT_PATH).forEach { fragmentPath ->
                                writeFile("${linkedWorktreePath()}/$fragmentPath", NOTES_FRAGMENT)
                            }
                        }

                    action("loadout config is run with --fragments-home guidance in the linked worktree") {
                        val execution by memoizedExecution(seed = linkedWorktreeHasNoSection) {
                            runCommand(
                                "config",
                                "--fragments-home",
                                "guidance",
                                workingDirectory = linkedWorktreePath(),
                            )
                        }

                        then("git status in the linked worktree lists the fragment in the new home as ignored") {
                            execution.scenario.shouldBeIgnoredInGitStatus(
                                NEW_HOME_FRAGMENT_PATH,
                                workingDirectory = execution.scenario.linkedWorktreePath(),
                            )
                        }

                        then("git status in the linked worktree lists the fragment in the default home as ignored") {
                            execution.scenario.shouldBeIgnoredInGitStatus(
                                OLD_HOME_FRAGMENT_PATH,
                                workingDirectory = execution.scenario.linkedWorktreePath(),
                            )
                        }
                    }
                }

                given("the repository settings became unreadable") {
                    val repositorySettingsAreUnreadable: ScenarioSeed =
                        customFragmentsHome.andThen {
                            givenRepositorySettingsAreUnreadable()
                        }

                    action("loadout init is run with --mode local") {
                        val execution by memoizedAction(
                            "init",
                            "--mode",
                            "local",
                            seed = repositorySettingsAreUnreadable,
                        )

                        then("it hides the default fragments directory from git status") {
                            execution.scenario.shouldHideDirectoryFromGitStatus("fragments")
                        }

                        then("it says that Git may show the configured fragments directory") {
                            execution.result.shouldContainInStderr(
                                "Fix .loadout.json and run 'loadout init --mode local' again. Until then, " +
                                    "Git may show the fragments directory that the file names.\n"
                            )
                        }
                    }

                    given("loadout init ran with --mode local and then the settings were repaired") {
                        val repositorySettingsWereRepaired: ScenarioSeed =
                            repositorySettingsAreUnreadable.andThen {
                                givenLocalModeWasInitialized()
                                writeRepositorySettings(RepositorySettings(fragmentsHome = "guidance/library"))
                            }

                        action("loadout init is run with --mode local again") {
                            val execution by memoizedAction(
                                "init",
                                "--mode",
                                "local",
                                seed = repositorySettingsWereRepaired,
                            )

                            then("it leaves no file in the configured fragments home untracked in git status") {
                                execution.scenario.shouldHideDirectoryFromGitStatus("guidance/library")
                            }
                        }
                    }
                }
            }

            given("its exclude file has CRLF line endings and blank lines") {
                val userLinesInExcludeFile: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenGitExcludeFileContains(USER_EXCLUDE_LINES)
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = userLinesInExcludeFile)

                    then("it leaves every byte of those lines unchanged") {
                        execution.scenario.requireWorkspaceFile(gitExcludeFilePath) shouldStartWith USER_EXCLUDE_LINES
                    }

                    then("it leaves no generated output untracked in git status") {
                        execution.scenario.shouldBeHiddenFromGitStatus(*defaultOutputFilePaths.toTypedArray())
                    }
                }
            }

            given("it has no .git/info directory") {
                val infoDirectoryIsMissing: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenGitInfoDirectoryIsMissing()
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = infoDirectoryIsMissing)

                    then("it leaves no generated output untracked in git status") {
                        execution.scenario.shouldBeHiddenFromGitStatus(*defaultOutputFilePaths.toTypedArray())
                    }
                }
            }

            given("its exclude file is a symbolic link") {
                val excludeFileIsLink: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenGitInfoDirectoryIsMissing()
                        givenSymbolicLinkExists(
                            linkPath = gitExcludeFilePath,
                            targetPath = givenFileExistsOutsideWorkspace(OUTSIDE_EXCLUDE_PATH, "*.local\n"),
                        )
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = excludeFileIsLink)

                    then("it keeps the link") {
                        execution.scenario.workspacePathIsSymbolicLink(gitExcludeFilePath) shouldBe true
                    }

                    then("it adds the exclude section to the file that the link names") {
                        execution.scenario.readHomeFile(OUTSIDE_EXCLUDE_PATH).orEmpty() shouldContain
                            worktreeExcludeSectionStartMarker(MAIN_WORKTREE_EXCLUDE_KEY)
                    }
                }
            }

            given("its exclude file is a symbolic link to a missing file") {
                val excludeFileIsDanglingLink: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenGitInfoDirectoryIsMissing()
                        givenSymbolicLinkExists(
                            linkPath = gitExcludeFilePath,
                            targetPath = homePath(OUTSIDE_EXCLUDE_PATH),
                        )
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = excludeFileIsDanglingLink)

                    then("it reports the link and how to fix it") {
                        execution.result.shouldContainInStderr(
                            "$gitIgnoreRulesWarning: " +
                                "$gitExcludeFilePath is a symbolic link that Loadout cannot follow. " +
                                "Repair or remove the link and run 'loadout init'.\n"
                        )
                    }

                    then("it keeps the link") {
                        execution.scenario.workspacePathIsSymbolicLink(gitExcludeFilePath) shouldBe true
                    }
                }

                action("loadout init is run with --mode local") {
                    val execution by memoizedAction("init", "--mode", "local", seed = excludeFileIsDanglingLink)

                    then("it says to repeat init in local mode after the repair") {
                        execution.result.shouldContainInStderr(
                            "Repair or remove the link and run 'loadout init --mode local'.\n"
                        )
                    }
                }

                given("loadout init was run") {
                    val initializedWithDanglingLink: ScenarioSeed =
                        excludeFileIsDanglingLink.andThen {
                            givenGitIgnoreRulesCouldNotBeUpdatedBy("init")
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = initializedWithDanglingLink)

                        then("it says how to restore either mode") {
                            execution.result.shouldContainInStderr(
                                "Repair or remove the link, run 'loadout init --mode local' " +
                                    "if this repository uses local mode, and then run 'loadout sync'.\n"
                            )
                        }
                    }
                }
            }

            given("its .git/info directory is read-only") {
                val infoDirectoryIsReadOnly: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenDirectoryIsReadOnly(gitInfoDirectoryPath)
                    }

                action("loadout init is run with --mode local") {
                    val execution by memoizedAction("init", "--mode", "local", seed = infoDirectoryIsReadOnly)

                    then("it says to repeat init in local mode") {
                        execution.result.shouldContainInStderr("Run 'loadout init --mode local' to try again.\n")
                    }
                }

                given("two loadouts exist and none is selected") {
                    val noLoadoutIsSelected: ScenarioSeed =
                        infoDirectoryIsReadOnly.andThen {
                            givenTwoValidLoadoutsExist()
                        }

                    action("loadout init is run with --mode local") {
                        val execution by memoizedAction("init", "--mode", "local", seed = noLoadoutIsSelected)

                        then("it says to repeat init before choosing a loadout") {
                            execution.result.shouldContainInStdout(
                                "Once the Git ignore rules can be updated, run:\n" +
                                    "  loadout init --mode local\n  loadout list\n  loadout use <name>\n"
                            )
                        }
                    }

                    given("loadout init ran with --mode local") {
                        val localModeWasNotRecorded: ScenarioSeed =
                            noLoadoutIsSelected.andThen {
                                givenGitIgnoreRulesCouldNotBeUpdatedBy("init", "--mode", "local")
                            }

                        action("loadout use is run with alpha") {
                            val execution by memoizedAction("use", "alpha", seed = localModeWasNotRecorded)

                            then("it says to record local mode before the next sync") {
                                execution.result.shouldContainInStderr(
                                    "To try again, run 'loadout init --mode local' if this repository uses local " +
                                        "mode, and then run 'loadout sync'.\n"
                                )
                            }
                        }
                    }
                }
            }

            given("its .git/info directory was read-only while loadout init ran") {
                val firstUpdateFailed: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenDirectoryIsReadOnly(gitInfoDirectoryPath)
                        givenGitIgnoreRulesCouldNotBeUpdatedBy("init")
                        givenDirectoryIsWritableAgain(gitInfoDirectoryPath)
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = firstUpdateFailed)

                    then("it leaves no generated output untracked in git status") {
                        execution.scenario.shouldBeHiddenFromGitStatus(*defaultOutputFilePaths.toTypedArray())
                    }
                }
            }

            given("its exclude file has an unterminated Loadout section") {
                val unterminatedExcludeSection: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        writeWorkspaceFile(
                            gitExcludeFilePath,
                            "# >>> loadout (worktree: main) - managed by Loadout, do not edit\n/CLAUDE.md\n*.local\n",
                        )
                    }

                action("loadout init is run") {
                    val execution by memoizedCapturedExecution(
                        seed = unterminatedExcludeSection,
                        capture = { requireWorkspaceFile(gitExcludeFilePath) },
                    ) { _ ->
                        runCommand("init")
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }

                    then("it names the malformed section and how to restore every worktree's section") {
                        execution.result.shouldContainInStderr(
                            "$gitIgnoreRulesWarning: Loadout's sections in $gitExcludeFilePath are malformed: " +
                                "section 'worktree: main' is not closed. Remove them, run 'loadout init', " +
                                "and then run 'loadout sync' in each worktree.\n"
                        )
                    }

                    then("it leaves the exclude file unchanged") {
                        execution.scenario.requireWorkspaceFile(gitExcludeFilePath) shouldBe execution.captured
                    }
                }

                given("loadout init was run") {
                    val initializedWithMalformedSection: ScenarioSeed =
                        unterminatedExcludeSection.andThen {
                            givenGitIgnoreRulesCouldNotBeUpdatedBy("init")
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = initializedWithMalformedSection)

                        then("it says how to restore the mode and every worktree's section") {
                            execution.result.shouldContainInStderr(
                                "Remove them, run 'loadout init --mode local' if this repository uses local mode, " +
                                    "and then run 'loadout sync' in each worktree.\n"
                            )
                        }
                    }
                }
            }

            given("a linked worktree was added") {
                val linkedWorktreeWasAdded: ScenarioSeed =
                    uninitializedGitRepository.andThen {
                        givenLinkedWorktreeWasAdded()
                    }

                action("loadout init is run in the linked worktree") {
                    val execution by memoizedExecution(seed = linkedWorktreeWasAdded) {
                        runCommand("init", workingDirectory = linkedWorktreePath())
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }

                    then("it keeps git using its default hooks directory in the linked worktree") {
                        execution.scenario.shouldHaveGitLocalConfig(
                            "core.hooksPath",
                            null,
                            workingDirectory = execution.scenario.linkedWorktreePath(),
                        )
                    }

                    then("it adds an exclude section for the linked worktree") {
                        execution.scenario.shouldHaveWorktreeExcludeSection(LINKED_WORKTREE_EXCLUDE_KEY)
                    }

                    then("it leaves no generated output untracked in the linked worktree's git status") {
                        execution.scenario.shouldBeHiddenFromGitStatus(
                            *defaultOutputFilePaths.toTypedArray(),
                            workingDirectory = execution.scenario.linkedWorktreePath(),
                        )
                    }
                }
            }
        }

        given("an initialized git repository") {
            val initializedGitRepository: ScenarioSeed = {
                givenInitializedGitRepository()
            }

            action("loadout init is run again") {
                val execution by memoizedCapturedExecution(
                    seed = initializedGitRepository,
                    capture = { requireWorkspaceFile(gitExcludeFilePath) },
                ) { _ ->
                    runCommand("init")
                }

                then("it reports that git already ignores Loadout files") {
                    execution.result.shouldContainInStdout(
                        "Git already ignores Loadout files in $gitExcludeFilePath (Shared mode)"
                    )
                }

                then("it leaves the exclude file unchanged") {
                    execution.scenario.requireWorkspaceFile(gitExcludeFilePath) shouldBe execution.captured
                }
            }

            action("git worktree add is run") {
                val execution by memoizedExecution(seed = initializedGitRepository) {
                    runGit("worktree", "add", "--detach", linkedWorktreePath())
                }

                then("it adds an exclude section for the new worktree") {
                    execution.scenario.shouldHaveWorktreeExcludeSection(LINKED_WORKTREE_EXCLUDE_KEY)
                }

                then("it keeps the main worktree's exclude section") {
                    execution.scenario.shouldHaveWorktreeExcludeSection(MAIN_WORKTREE_EXCLUDE_KEY)
                }
            }

            action("git worktree add is run for a directory named main") {
                val execution by memoizedExecution(seed = initializedGitRepository) {
                    runGit("worktree", "add", "--detach", linkedWorktreePath("main"))
                }

                then("it adds a separate exclude section for the new worktree") {
                    execution.scenario.shouldHaveWorktreeExcludeSection("worktrees/main")
                }

                then("it keeps the main worktree's exclude section") {
                    execution.scenario.shouldHaveWorktreeExcludeSection(MAIN_WORKTREE_EXCLUDE_KEY)
                }
            }

            given("a linked worktree was added") {
                val linkedWorktreeWasAdded: ScenarioSeed =
                    initializedGitRepository.andThen {
                        givenLinkedWorktreeWasAdded()
                    }

                action("loadout init is run in the linked worktree") {
                    val execution by memoizedExecution(seed = linkedWorktreeWasAdded) {
                        runCommand("init", workingDirectory = linkedWorktreePath())
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }

                    then("it keeps the main worktree's exclude section") {
                        execution.scenario.shouldHaveWorktreeExcludeSection(MAIN_WORKTREE_EXCLUDE_KEY)
                    }
                }

                given("the main worktree's output files are set to CLAUDE.md, and its AGENTS.md was edited") {
                    val editedFileWasDropped: ScenarioSeed =
                        linkedWorktreeWasAdded.andThen {
                            givenRepositoryOutputFilesAreSet(claudeFilePath)
                            givenOutputFileWasEdited(agentsFilePath)
                        }

                    action("loadout sync is run in the main worktree") {
                        val execution by memoizedAction("sync", seed = editedFileWasDropped)

                        then("it lists only /CLAUDE.md in the main worktree's exclude section") {
                            execution.scenario.shouldListOnlyInWorktreeExcludeSection(
                                MAIN_WORKTREE_EXCLUDE_KEY,
                                "/CLAUDE.md",
                            )
                        }

                        then("it leaves AGENTS.md ignored by the linked worktree's exclude section") {
                            execution.scenario.shouldBeIgnoredByWorktreeExcludeSection(
                                agentsFilePath,
                                LINKED_WORKTREE_EXCLUDE_KEY,
                            )
                        }

                        then("it reports that git still ignores AGENTS.md and how to find the rule") {
                            execution.result.shouldContainInStderr(
                                "Kept AGENTS.md, which Loadout no longer manages: it was edited. " +
                                    "Git still ignores it; 'git check-ignore -v AGENTS.md' names the rule.\n"
                            )
                        }
                    }

                    given("the main worktree was synced, and the linked worktree's output files are set to CLAUDE.md") {
                        val lastClaimWasDropped: ScenarioSeed =
                            editedFileWasDropped.andThen {
                                givenCurrentLoadoutWasSynced()
                                givenLinkedWorktreeOutputFilesAreSet(claudeFilePath)
                            }

                        action("loadout sync is run in the linked worktree") {
                            val execution by memoizedExecution(seed = lastClaimWasDropped) {
                                runCommand("sync", workingDirectory = linkedWorktreePath())
                            }

                            then("it leaves the main worktree's AGENTS.md visible to git status") {
                                execution.scenario.shouldBeVisibleToGitStatus(agentsFilePath)
                            }

                            then("it keeps CLAUDE.md out of git status") {
                                execution.scenario.shouldBeHiddenFromGitStatus(claudeFilePath)
                            }
                        }
                    }
                }

                action("loadout sync is run in the main worktree") {
                    val execution by memoizedAction("sync", seed = linkedWorktreeWasAdded)

                    then("it keeps the linked worktree's exclude section") {
                        execution.scenario.shouldHaveWorktreeExcludeSection(LINKED_WORKTREE_EXCLUDE_KEY)
                    }
                }

                given("git records the linked worktree with a relative path") {
                    val worktreePathIsRelative: ScenarioSeed =
                        linkedWorktreeWasAdded.andThen {
                            givenLinkedWorktreeIsRecordedWithRelativePath()
                        }

                    action("loadout sync is run in the main worktree") {
                        val execution by memoizedAction("sync", seed = worktreePathIsRelative)

                        then("it keeps the linked worktree's exclude section") {
                            execution.scenario.shouldHaveWorktreeExcludeSection(LINKED_WORKTREE_EXCLUDE_KEY)
                        }
                    }
                }

                given("the linked worktree was deleted by hand") {
                    val linkedWorktreeWasDeletedByHand: ScenarioSeed =
                        linkedWorktreeWasAdded.andThen {
                            givenLinkedWorktreeWasDeletedByHand()
                        }

                    action("loadout sync is run in the main worktree") {
                        val execution by memoizedAction("sync", seed = linkedWorktreeWasDeletedByHand)

                        then("it drops the deleted worktree's exclude section") {
                            execution.scenario.shouldNotHaveWorktreeExcludeSection(LINKED_WORKTREE_EXCLUDE_KEY)
                        }
                    }
                }

                given("the linked worktree is locked, and its directory is missing") {
                    val lockedWorktreeIsMissing: ScenarioSeed =
                        linkedWorktreeWasAdded.andThen {
                            givenLinkedWorktreeIsLocked()
                            givenLinkedWorktreeWasDeletedByHand()
                        }

                    action("loadout sync is run in the main worktree") {
                        val execution by memoizedAction("sync", seed = lockedWorktreeIsMissing)

                        then("it keeps the locked worktree's exclude section") {
                            execution.scenario.shouldHaveWorktreeExcludeSection(LINKED_WORKTREE_EXCLUDE_KEY)
                        }
                    }
                }

                given("the linked worktree was moved by hand, and nothing says which loadout it uses") {
                    val movedWorktreeHasNoSelection: ScenarioSeed =
                        linkedWorktreeWasAdded.andThen {
                            givenLinkedWorktreeWasMovedByHand(newName = MOVED_WORKTREE_NAME)
                            givenNoLoadoutCanBeSelected(directory = linkedWorktreePath(MOVED_WORKTREE_NAME))
                        }

                    action("loadout init is run in the moved worktree") {
                        val execution by memoizedExecution(seed = movedWorktreeHasNoSelection) {
                            runCommand("init", workingDirectory = linkedWorktreePath(MOVED_WORKTREE_NAME))
                        }

                        then("it keeps the moved worktree's exclude section") {
                            execution.scenario.shouldHaveWorktreeExcludeSection(LINKED_WORKTREE_EXCLUDE_KEY)
                        }
                    }
                }

                given("the linked worktree was initialized and then removed") {
                    val linkedWorktreeWasInitializedAndThenRemoved: ScenarioSeed =
                        linkedWorktreeWasAdded.andThen {
                            givenLinkedWorktreeWasInitializedAndThenRemoved()
                        }

                    action("loadout sync is run in the main worktree") {
                        val execution by memoizedAction("sync", seed = linkedWorktreeWasInitializedAndThenRemoved)

                        then("it drops the removed worktree's exclude section") {
                            execution.scenario.shouldNotHaveWorktreeExcludeSection(LINKED_WORKTREE_EXCLUDE_KEY)
                        }

                        then("it keeps the main worktree's exclude section") {
                            execution.scenario.shouldHaveWorktreeExcludeSection(MAIN_WORKTREE_EXCLUDE_KEY)
                        }
                    }
                }
            }

            given("the output files were narrowed to CLAUDE.md without a sync") {
                val outputFilesWereNarrowed: ScenarioSeed =
                    initializedGitRepository.andThen {
                        givenRepositoryOutputFilesAreSet(claudeFilePath)
                    }

                given("another process holds the exclude file's lock") {
                    val excludeLockIsHeld: ScenarioSeed =
                        outputFilesWereNarrowed.andThen {
                            givenAnotherProcessLocks(gitExcludeLockPath)
                        }

                    action("loadout sync is run") {
                        val execution by memoizedCapturedExecution(
                            seed = excludeLockIsHeld,
                            capture = { requireWorkspaceFile(gitExcludeFilePath) },
                        ) { _ ->
                            runCommand("sync")
                        }

                        then("it warns that another process is using the lock") {
                            execution.result.shouldContainInStderr(
                                "$gitIgnoreRulesWarning: Another process is using $gitExcludeLockPath. " +
                                    "Wait for it to finish, run 'loadout init --mode local' if this repository uses " +
                                    "local mode, and then run 'loadout sync'.\n"
                            )
                        }

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }

                        then("it leaves the exclude file unchanged") {
                            execution.scenario.requireWorkspaceFile(gitExcludeFilePath) shouldBe execution.captured
                        }
                    }

                    given("AGENTS.md was edited") {
                        val droppedFileWasEdited: ScenarioSeed =
                            excludeLockIsHeld.andThen {
                                givenOutputFileWasEdited(agentsFilePath)
                            }

                        action("loadout sync is run") {
                            val execution by memoizedAction("sync", seed = droppedFileWasEdited)

                            then("it reports that it no longer manages AGENTS.md and that Git still ignores it") {
                                execution.result.shouldContainInStderr(
                                    "Kept AGENTS.md, which Loadout no longer manages: it was edited. " +
                                        "Git still ignores it; 'git check-ignore -v AGENTS.md' names the rule.\n"
                                )
                            }
                        }
                    }
                }

                action("loadout init is run again") {
                    val execution by memoizedAction("init", seed = outputFilesWereNarrowed)

                    then("it keeps every managed file out of git status") {
                        execution.scenario.shouldBeHiddenFromGitStatus(*defaultOutputFilePaths.toTypedArray())
                    }
                }
            }

            given("guidance/notes.md exists") {
                val notesExistInGuidance: ScenarioSeed =
                    initializedGitRepository.andThen {
                        seedFragment(NEW_HOME_FRAGMENT_PATH, NOTES_FRAGMENT)
                    }

                action("loadout config is run with --fragments-home guidance") {
                    val execution by memoizedCapturedExecution(
                        seed = notesExistInGuidance,
                        capture = { requireWorkspaceFile(gitExcludeFilePath) },
                    ) { _ ->
                        runCommand("config", "--fragments-home", "guidance")
                    }

                    then("it leaves the exclude file unchanged") {
                        execution.scenario.requireWorkspaceFile(gitExcludeFilePath) shouldBe execution.captured
                    }

                    then("it leaves guidance/notes.md visible to git status") {
                        execution.scenario.shouldBeVisibleToGitStatus(NEW_HOME_FRAGMENT_PATH)
                    }
                }
            }

            given("AGENTS.md was committed to the repository") {
                val agentsFileWasCommitted: ScenarioSeed =
                    initializedGitRepository.andThen {
                        givenOutputFilesWereCommitted(agentsFilePath)
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = agentsFileWasCommitted)

                    then("it lists only the untracked output files in this worktree's exclude section") {
                        execution.scenario.shouldListOnlyInWorktreeExcludeSection(
                            MAIN_WORKTREE_EXCLUDE_KEY,
                            "/CLAUDE.md",
                            "/GEMINI.md",
                        )
                    }
                }
            }

            given("the local state is missing") {
                val localStateIsMissing: ScenarioSeed =
                    initializedGitRepository.andThen {
                        givenLocalStateIsMissing()
                    }

                action("loadout use is run with default") {
                    val execution by memoizedAction("use", "default", seed = localStateIsMissing)

                    then("it leaves the unmanaged output files visible to git status") {
                        execution.scenario.untrackedPathsInGitStatus() shouldContainAll defaultOutputFilePaths
                    }
                }
            }

            given("the local state is unreadable and nothing else says which loadout to activate") {
                val noLoadoutCanBeSelected: ScenarioSeed =
                    initializedGitRepository.andThen {
                        givenNoLoadoutCanBeSelected()
                    }

                action("loadout init is run again") {
                    val execution by memoizedAction("init", seed = noLoadoutCanBeSelected)

                    then("it leaves this worktree's exclude section unchanged") {
                        execution.scenario.shouldListOnlyInWorktreeExcludeSection(
                            MAIN_WORKTREE_EXCLUDE_KEY,
                            "/CLAUDE.md",
                            "/AGENTS.md",
                            "/GEMINI.md",
                        )
                    }
                }
            }

            given("the local state is unreadable") {
                val localStateIsUnreadable: ScenarioSeed =
                    initializedGitRepository.andThen {
                        givenLocalStateIsUnreadable()
                    }

                given("a file occupies the .loadout-backups path") {
                    val backupsPathIsAFile: ScenarioSeed =
                        localStateIsUnreadable.andThen {
                            writeWorkspaceFile(Constants.BACKUPS_DIR, "not a directory\n")
                        }

                    action("loadout use is run with default and every output file adopted") {
                        val execution by memoizedExecution(seed = backupsPathIsAFile) {
                            runCommand(
                                "use",
                                "default",
                                *defaultOutputFilePaths.flatMap { listOf("--adopt", it) }.toTypedArray()
                            )
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }

                        then("it leaves this worktree's exclude section unchanged") {
                            execution.scenario.shouldListOnlyInWorktreeExcludeSection(
                                MAIN_WORKTREE_EXCLUDE_KEY,
                                "/CLAUDE.md",
                                "/AGENTS.md",
                                "/GEMINI.md",
                            )
                        }
                    }
                }
            }

            given("git's exclude file cannot be written") {
                val excludeFileCannotBeWritten: ScenarioSeed =
                    initializedGitRepository.andThen {
                        givenGitInfoDirectoryIsMissing()
                        writeWorkspaceFile(gitInfoDirectoryPath, "not a directory\n")
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = excludeFileCannotBeWritten)

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }

                    then("it warns that the git ignore rules could not be updated") {
                        execution.result.shouldContainInStderr(gitIgnoreRulesWarning)
                    }
                }
            }
        }

        given("a git repository initialized in local mode") {
            val gitRepositoryInitializedInLocalMode: ScenarioSeed = {
                givenGitRepositoryInitializedInLocalMode()
            }

            action("loadout sync is run") {
                val execution by memoizedAction("sync", seed = gitRepositoryInitializedInLocalMode)

                then("it still leaves no Loadout file untracked in git status") {
                    execution.scenario.shouldHaveNoUntrackedFilesInGitStatus()
                }
            }

            action("loadout init is run in shared mode") {
                val execution by memoizedAction("init", seed = gitRepositoryInitializedInLocalMode)

                then("it leaves the loadout definitions visible to git status") {
                    execution.scenario.shouldBeVisibleToGitStatus("${Constants.LOADOUTS_DIR}/default.json")
                }
            }

            given("the active loadout was synced with a link to fragments/notes.md") {
                val linkedFragmentExists: ScenarioSeed =
                    gitRepositoryInitializedInLocalMode.andThen {
                        seedFragment(OLD_HOME_FRAGMENT_PATH, NOTES_FRAGMENT)
                        givenFragmentWasLinked(OLD_HOME_FRAGMENT_PATH, loadoutName = "default")
                        givenCurrentLoadoutWasSynced()
                    }

                action("loadout config is run with --fragments-home guidance") {
                    val execution by memoizedAction(
                        "config",
                        "--fragments-home",
                        "guidance",
                        seed = linkedFragmentExists,
                    )

                    then("it lists both fragments homes in this worktree's exclude section") {
                        execution.scenario.shouldListOnlyInWorktreeExcludeSection(
                            MAIN_WORKTREE_EXCLUDE_KEY,
                            "/CLAUDE.md",
                            "/AGENTS.md",
                            "/GEMINI.md",
                            "/fragments/",
                            "/guidance/",
                        )
                    }

                    then("it prints no warning") {
                        execution.result.shouldHaveNoUnexpectedStderr()
                    }
                }

                given("the fragments home was then changed to guidance, which holds notes.md") {
                    val fragmentsHomeIsGuidance: ScenarioSeed =
                        linkedFragmentExists.andThen {
                            givenFragmentsHomeIsConfigured("guidance")
                            seedFragment(NEW_HOME_FRAGMENT_PATH, NOTES_FRAGMENT)
                        }

                    given("source.md exists") {
                        val sourceExists: ScenarioSeed =
                            fragmentsHomeIsGuidance.andThen {
                                givenLocalMarkdownSourceExists()
                            }

                        action("loadout fragment copy is run with source.md") {
                            val execution by memoizedAction("fragment", "copy", localSourcePath, seed = sourceExists)

                            then("git status lists the copied fragment as ignored") {
                                execution.scenario.shouldBeIgnoredInGitStatus("guidance/$localSourcePath")
                            }

                            then("git status lists the linked fragment as ignored") {
                                execution.scenario.shouldBeIgnoredInGitStatus(OLD_HOME_FRAGMENT_PATH)
                            }
                        }
                    }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = fragmentsHomeIsGuidance)

                        then("git status lists the linked fragment in the previous home as ignored") {
                            execution.scenario.shouldBeIgnoredInGitStatus(OLD_HOME_FRAGMENT_PATH)
                        }

                        then("git status lists the fragment in the new home as ignored") {
                            execution.scenario.shouldBeIgnoredInGitStatus(NEW_HOME_FRAGMENT_PATH)
                        }
                    }

                    action("loadout init is run in shared mode") {
                        val execution by memoizedAction("init", seed = fragmentsHomeIsGuidance)

                        then("it leaves the fragment in the previous home visible to git status") {
                            execution.scenario.shouldBeVisibleToGitStatus(OLD_HOME_FRAGMENT_PATH)
                        }
                    }
                }

                given("another process holds the exclude file's lock") {
                    val excludeLockIsHeld: ScenarioSeed =
                        linkedFragmentExists.andThen {
                            givenAnotherProcessLocks(gitExcludeLockPath)
                        }

                    action("loadout config is run with --fragments-home guidance") {
                        val execution by memoizedAction(
                            "config",
                            "--fragments-home",
                            "guidance",
                            seed = excludeLockIsHeld,
                        )

                        then("it saves the fragments home") {
                            execution.scenario.requireRepositorySettings().fragmentsHome shouldBe "guidance"
                        }

                        then("it warns that the ignore rules were not updated and says to repeat the command") {
                            execution.result.shouldContainInStderr(
                                "$gitIgnoreRulesWarning: Another process is using $gitExcludeLockPath. " +
                                    "Wait for it to finish, run 'loadout init --mode local' if this repository uses " +
                                    "local mode, and then run 'loadout config --fragments-home guidance'.\n"
                            )
                        }

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }
                    }
                }

                given("a linked worktree was initialized in local mode") {
                    val linkedWorktreeIsInLocalMode: ScenarioSeed =
                        linkedFragmentExists.andThen {
                            givenLinkedWorktreeWasAdded()
                            givenLinkedWorktreeWasInitializedInLocalMode()
                            writeFile("${linkedWorktreePath()}/$OLD_HOME_FRAGMENT_PATH", NOTES_FRAGMENT)
                        }

                    action("loadout config is run with --fragments-home guidance in the main worktree") {
                        val execution by memoizedCapturedExecution(
                            seed = linkedWorktreeIsInLocalMode,
                            capture = { readWorktreeExcludePatterns(LINKED_WORKTREE_EXCLUDE_KEY) },
                        ) { _ ->
                            runCommand("config", "--fragments-home", "guidance")
                        }

                        then("it leaves the linked worktree's exclude section unchanged") {
                            execution.scenario.readWorktreeExcludePatterns(LINKED_WORKTREE_EXCLUDE_KEY) shouldBe
                                execution.captured
                        }

                        then("git status in the linked worktree lists its fragment as ignored") {
                            execution.scenario.shouldBeIgnoredInGitStatus(
                                OLD_HOME_FRAGMENT_PATH,
                                workingDirectory = execution.scenario.linkedWorktreePath(),
                            )
                        }
                    }
                }
            }

            given("no output file is managed") {
                val noOutputFileIsManaged: ScenarioSeed =
                    gitRepositoryInitializedInLocalMode.andThen {
                        givenLocalStateIsMissing()
                        givenLoadoutWasSelected("default")
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = noOutputFileIsManaged)

                    then("it lists only the fragments home in this worktree's exclude section") {
                        execution.scenario.shouldListOnlyInWorktreeExcludeSection(
                            MAIN_WORKTREE_EXCLUDE_KEY,
                            "/fragments/",
                        )
                    }
                }

                given("a linked worktree was added") {
                    val linkedWorktreeWasAdded: ScenarioSeed =
                        noOutputFileIsManaged.andThen {
                            givenLinkedWorktreeWasAdded()
                        }

                    action("loadout init is run in shared mode in the linked worktree") {
                        val execution by memoizedExecution(seed = linkedWorktreeWasAdded) {
                            runCommand("init", workingDirectory = linkedWorktreePath())
                        }

                        then("it drops the main worktree's exclude section") {
                            execution.scenario.shouldNotHaveWorktreeExcludeSection(MAIN_WORKTREE_EXCLUDE_KEY)
                        }
                    }
                }
            }

            given("the settings file then named guidance, which holds notes.md, as the fragments home") {
                val fragmentsHomeWasEditedByHand: ScenarioSeed =
                    gitRepositoryInitializedInLocalMode.andThen {
                        givenRepositorySettingsNameFragmentsHome("guidance")
                        seedFragment(NEW_HOME_FRAGMENT_PATH, NOTES_FRAGMENT)
                    }

                action("loadout config is run with --fragments-home notes") {
                    val execution by memoizedAction(
                        "config",
                        "--fragments-home",
                        "notes",
                        seed = fragmentsHomeWasEditedByHand,
                    )

                    then("git status lists the fragment in the replaced home as ignored") {
                        execution.scenario.shouldBeIgnoredInGitStatus(NEW_HOME_FRAGMENT_PATH)
                    }
                }
            }

            given("the fragments home was then changed") {
                val fragmentsHomeWasChanged: ScenarioSeed =
                    gitRepositoryInitializedInLocalMode.andThen {
                        givenFragmentsHomeIsConfigured("guidance")
                        seedFragment("guidance/notes.md", "## Notes\n\nLocal notes")
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = fragmentsHomeWasChanged)

                    then("it leaves no file in the new fragments home untracked in git status") {
                        execution.scenario.shouldHideDirectoryFromGitStatus("guidance")
                    }
                }

                given("loadout sync ran and then the repository settings became unreadable") {
                    val repositorySettingsAreUnreadable: ScenarioSeed =
                        fragmentsHomeWasChanged.andThen {
                            givenCurrentLoadoutWasSynced()
                            givenRepositorySettingsAreUnreadable()
                        }

                    listOf(
                        listOf("sync"),
                        listOf("sync", "--auto"),
                        listOf("use", "default"),
                        listOf("init", "--mode", "local"),
                    ).forEach { command ->
                        action("loadout ${command.joinToString(" ")} is run") {
                            val execution by memoizedAction(
                                *command.toTypedArray(),
                                seed = repositorySettingsAreUnreadable,
                            )

                            then("it keeps the recorded fragments home out of git status") {
                                execution.scenario.shouldHideDirectoryFromGitStatus("guidance")
                            }
                        }
                    }

                    given("two loadouts exist and the local state is unreadable") {
                        val noLoadoutCanBeSelected: ScenarioSeed =
                            repositorySettingsAreUnreadable.andThen {
                                seedLoadout(name = "second")
                                givenLocalStateIsUnreadable()
                            }

                        action("loadout init is run again with --mode local") {
                            val execution by memoizedAction("init", "--mode", "local", seed = noLoadoutCanBeSelected)

                            then("it keeps the recorded fragments home out of git status") {
                                execution.scenario.shouldHideDirectoryFromGitStatus("guidance")
                            }

                            then("it says to fix the file and repeat init in local mode") {
                                execution.result.shouldContainInStderr(
                                    "Fix .loadout.json and run 'loadout init --mode local' again."
                                )
                            }
                        }
                    }
                }

                given("loadout sync ran and then the settings file named an invalid fragments home") {
                    val fragmentsHomeIsInvalid: ScenarioSeed =
                        fragmentsHomeWasChanged.andThen {
                            givenCurrentLoadoutWasSynced()
                            writeRepositorySettings(RepositorySettings(fragmentsHome = "guidance/"))
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = fragmentsHomeIsInvalid)

                        then("it keeps the recorded fragments home out of git status") {
                            execution.scenario.shouldHideDirectoryFromGitStatus("guidance")
                        }
                    }

                    action("loadout init is run again with --mode local") {
                        val execution by memoizedAction("init", "--mode", "local", seed = fragmentsHomeIsInvalid)

                        then("it says to fix the file and repeat init in local mode") {
                            execution.result.shouldContainInStderr(
                                "Fix .loadout.json and run 'loadout init --mode local' again."
                            )
                        }

                        then("it does not claim that the loadout configuration is hidden from the team") {
                            execution.result.stdout shouldNotContain "Note: In local mode"
                        }
                    }
                }

                given("two loadouts exist, none is the repository default, and the local state is unreadable") {
                    val noLoadoutCanBeSelected: ScenarioSeed =
                        fragmentsHomeWasChanged.andThen {
                            seedLoadout(name = "second")
                            givenLocalStateIsUnreadable()
                        }

                    action("loadout init is run again with --mode local") {
                        val execution by memoizedAction("init", "--mode", "local", seed = noLoadoutCanBeSelected)

                        then("it lists the recorded output files and both fragments homes") {
                            execution.scenario.shouldListOnlyInWorktreeExcludeSection(
                                MAIN_WORKTREE_EXCLUDE_KEY,
                                "/CLAUDE.md",
                                "/AGENTS.md",
                                "/GEMINI.md",
                                "/fragments/",
                                "/guidance/",
                            )
                        }
                    }
                }

                given("a linked worktree was initialized in local mode with the default fragments home") {
                    val worktreesHaveDifferentFragmentsHomes: ScenarioSeed =
                        fragmentsHomeWasChanged.andThen {
                            givenCurrentLoadoutWasSynced()
                            givenLinkedWorktreeWasAdded()
                            givenLinkedWorktreeWasInitializedInLocalMode()
                            writeFile("${linkedWorktreePath()}/fragments/notes.md", "## Notes\n\nLinked notes")
                        }

                    action("loadout sync is run in the linked worktree") {
                        val execution by memoizedExecution(seed = worktreesHaveDifferentFragmentsHomes) {
                            runCommand("sync", workingDirectory = linkedWorktreePath())
                        }

                        then("it keeps the main worktree's fragments out of git status") {
                            execution.scenario.shouldHideDirectoryFromGitStatus("guidance")
                        }
                    }

                    action("loadout sync is run in the main worktree") {
                        val execution by memoizedAction("sync", seed = worktreesHaveDifferentFragmentsHomes)

                        then("it keeps the linked worktree's fragments out of git status") {
                            execution.scenario.shouldBeHiddenFromGitStatus(
                                "fragments/notes.md",
                                workingDirectory = execution.scenario.linkedWorktreePath(),
                            )
                        }
                    }

                    given("the main worktree's repository settings became unreadable") {
                        val mainSettingsAreUnreadable: ScenarioSeed =
                            worktreesHaveDifferentFragmentsHomes.andThen {
                                givenRepositorySettingsAreUnreadable()
                            }

                        action("loadout sync is run in the main worktree") {
                            val execution by memoizedAction("sync", seed = mainSettingsAreUnreadable)

                            then("it lists both recorded fragments homes in the main worktree's exclude section") {
                                execution.scenario.shouldListOnlyInWorktreeExcludeSection(
                                    MAIN_WORKTREE_EXCLUDE_KEY,
                                    "/CLAUDE.md",
                                    "/AGENTS.md",
                                    "/GEMINI.md",
                                    "/fragments/",
                                    "/guidance/",
                                )
                            }

                            then("it leaves the linked worktree's exclude section unchanged") {
                                execution.scenario.shouldListOnlyInWorktreeExcludeSection(
                                    LINKED_WORKTREE_EXCLUDE_KEY,
                                    "/CLAUDE.md",
                                    "/AGENTS.md",
                                    "/GEMINI.md",
                                    "/fragments/",
                                )
                            }
                        }
                    }

                    given("the exclude file's malformed Loadout sections were removed") {
                        val malformedSectionsWereRemoved: ScenarioSeed =
                            worktreesHaveDifferentFragmentsHomes.andThen {
                                givenGitExcludeFileContains("# <<< loadout (worktree: main)\n")
                                givenGitIgnoreRulesCouldNotBeUpdatedBy("sync")
                                givenGitExcludeFileContains("")
                            }

                        given("loadout init was run with --mode local in the main worktree") {
                            val localModeWasRestored: ScenarioSeed =
                                malformedSectionsWereRemoved.andThen {
                                    givenLocalModeWasInitialized()
                                }

                            action("loadout sync is run in the linked worktree") {
                                val execution by memoizedExecution(seed = localModeWasRestored) {
                                    runCommand("sync", workingDirectory = linkedWorktreePath())
                                }

                                then("it leaves no Loadout file untracked in the main worktree's git status") {
                                    execution.scenario.shouldHaveNoUntrackedFilesInGitStatus()
                                }

                                then("it leaves no Loadout file untracked in the linked worktree's git status") {
                                    execution.scenario.shouldHaveNoUntrackedFilesInGitStatus(
                                        workingDirectory = execution.scenario.linkedWorktreePath(),
                                    )
                                }
                            }
                        }
                    }

                    action("loadout init is run in shared mode in the linked worktree") {
                        val execution by memoizedExecution(seed = worktreesHaveDifferentFragmentsHomes) {
                            runCommand("init", workingDirectory = linkedWorktreePath())
                        }

                        then("it leaves the main worktree's fragments visible to git status") {
                            execution.scenario.shouldBeVisibleToGitStatus("guidance/notes.md")
                        }

                        then("it leaves the linked worktree's fragments visible to git status") {
                            execution.scenario.shouldBeVisibleToGitStatus(
                                "fragments/notes.md",
                                workingDirectory = execution.scenario.linkedWorktreePath(),
                            )
                        }

                        then("it keeps the main worktree's output files out of git status") {
                            execution.scenario.shouldBeHiddenFromGitStatus(*defaultOutputFilePaths.toTypedArray())
                        }
                    }
                }
            }
        }

        given("a workspace that is not a git repository") {
            action("loadout init is run") {
                val execution by memoizedAction("init")

                then("it writes the generated outputs") {
                    execution.scenario.shouldHaveGeneratedFiles()
                }

                then("it does not create a .gitignore") {
                    execution.scenario.readWorkspaceFile(gitignorePath).shouldBeNull()
                }

                then("it reports that git ignore rules were skipped") {
                    execution.result.shouldContainInStdout("Skipped Git ignore rules: not a Git repository")
                }
            }
        }
    }
})
