@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import domain.entity.RepositorySettings
import e2e.support.E2eBehaviorSuite
import e2e.support.E2eScenario
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.agentsFilePath
import e2e.support.andThen
import e2e.support.claudeFilePath
import e2e.support.firstFragmentContent
import e2e.support.generatedFile
import e2e.support.givenActivationCouldNotWrite
import e2e.support.givenConflictBlocked
import e2e.support.givenCurrentLoadoutWasSynced
import e2e.support.givenDirectoryIsReadOnly
import e2e.support.givenDirectoryIsWritableAgain
import e2e.support.givenDirectoryReplacedTheRepositorySettings
import e2e.support.givenFragmentsHomeIsConfigured
import e2e.support.givenGitRepositoryInitializedInLocalMode
import e2e.support.givenHandWrittenAgentFileExists
import e2e.support.givenInitializedGitRepository
import e2e.support.givenOutputFileWasEdited
import e2e.support.givenRepositoryOutputFilesAreSet
import e2e.support.givenRepositorySettingsAreUnreadable
import e2e.support.givenRepositorySettingsLinkTo
import e2e.support.givenRepositorySettingsListOutputFiles
import e2e.support.givenRepositorySettingsNameFragmentsHome
import e2e.support.givenSyncCouldNotRemove
import e2e.support.givenTwoValidLoadoutsExist
import e2e.support.givenUninitializedGitRepository
import e2e.support.givenUserOutputFilesAreSet
import e2e.support.givenUserSettingsDirectoryIsInaccessible
import e2e.support.givenUserSettingsDirectoryLinksTo
import e2e.support.givenUserSettingsFileIsUnreadable
import e2e.support.givenUserSettingsFileLinksTo
import e2e.support.givenValidLoadout
import e2e.support.readManagedPaths
import e2e.support.repositorySettingsPath
import e2e.support.requireRepositorySettings
import e2e.support.requireWorkspaceFile
import e2e.support.shouldBeHiddenFromGitStatus
import e2e.support.shouldContainInStderr
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveBodyAfterGuidance
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveGeneratedFiles
import e2e.support.shouldHaveNoUnexpectedStderr
import e2e.support.shouldNotHaveGeneratedFiles
import e2e.support.shouldNotHaveStaleWarning
import e2e.support.staleWarningLine
import e2e.support.unreadableRepositorySettings
import e2e.support.usageGuidance
import io.kotest.core.spec.style.scopes.BehaviorSpecGivenContainerScope
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldEndWith
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith

private const val NOTES_FILE_PATH = "NOTES.md"
private const val GUIDE_FILE_PATH = "docs/guide.md"
private const val FILE_IN_DEFAULT_FRAGMENTS_HOME = "fragments/notes.md"
private const val INVALID_OUTPUT_FILE = "NOTES.txt"
private const val MISSING_FILE_PATH = "missing.json"
private const val CLOSING_ADVICE_WITHOUT_CONFIG =
    "  loadout sync --adopt NOTES.md\nPut lasting guidance in a fragment.\n"
private const val INVALID_OUTPUT_FILE_WARNING =
    "Warning: Invalid output file '$INVALID_OUTPUT_FILE' in .loadout.json was ignored: "
private const val OUTPUT_FILES_CHANGE_WARNING = "Your output files are out of date"
private const val UNREADABLE_SETTINGS_WARNING =
    "Warning: Could not read .loadout.json, so Loadout ignored it. "
private const val KEEPS_FILES_UNTIL_REPOSITORY_REPAIR =
    "Until .loadout.json is fixed, Loadout will keep managing the same output files.\n"
private const val KEEPS_FILES_UNTIL_USER_REPAIR =
    "Until your user settings are fixed, Loadout will keep managing the same output files.\n"
private const val OMITS_GUIDANCE_UNTIL_REPOSITORY_REPAIR =
    "Until .loadout.json is fixed, Loadout will keep managing the same output files and " +
        "leave the injected guidance out of generated files.\n"
private const val OMITS_GUIDANCE_UNTIL_USER_REPAIR =
    "Until your user settings are fixed, Loadout will keep managing the same output files and " +
        "leave the injected guidance out of generated files.\n"
private const val ADOPT_AFTER_REPOSITORY_REPAIR =
    "Fix .loadout.json so Loadout can check which files you can adopt.\n"
private const val ADOPT_AFTER_USER_REPAIR =
    "Fix your user settings so Loadout can check which files you can adopt.\n"

private data class RepositoryModeCase(
    val description: String,
    val seed: ScenarioSeed,
    val initCommand: List<String>,
)

private data class UnknownListCase(
    val description: String,
    val seed: ScenarioSeed,
)

private data class UnknownUserListCase(
    val description: String,
    val seed: ScenarioSeed,
    val reportedOutputFiles: String,
)

private data class ManagedOutputsSnapshot(
    val notes: String?,
    val guide: String?,
    val localState: String?,
    val excludeFile: String?,
)

private fun E2eScenario.readManagedOutputsSnapshot() =
    ManagedOutputsSnapshot(
        notes = readWorkspaceFile(NOTES_FILE_PATH),
        guide = readWorkspaceFile(GUIDE_FILE_PATH),
        localState = readWorkspaceFile(".loadout.local.json"),
        excludeFile = readGitExcludeFile(),
    )

private fun E2eScenario.shouldHaveWrittenBothFiles(content: String) {
    listOf(NOTES_FILE_PATH, GUIDE_FILE_PATH).associateWith(::readWorkspaceFile) shouldBe
        mapOf(NOTES_FILE_PATH to content, GUIDE_FILE_PATH to content)
}

private fun E2eScenario.shouldHaveRecordedBothFiles() {
    readLocalLoadoutState().managedOutputs.mapKeys { (path, _) -> path.value } shouldBe
        listOf(NOTES_FILE_PATH, GUIDE_FILE_PATH).associateWith(::digestWorkspaceFile)
}

private fun E2eScenario.givenRepositorySettingsWereRepaired(vararg outputFiles: String) {
    writeRepositorySettings(RepositorySettings(defaultLoadoutName = "default", outputFiles = outputFiles.toList()))
}

private val repositoryModes =
    listOf(
        RepositoryModeCase(
            description = "shared mode",
            seed = { givenInitializedGitRepository() },
            initCommand = listOf("init"),
        ),
        RepositoryModeCase(
            description = "local mode",
            seed = { givenGitRepositoryInitializedInLocalMode() },
            initCommand = listOf("init", "--mode", "local"),
        ),
    )

private val fileWithGuidance = generatedFile(usageGuidance(), fragmentCount = 0)
private val fileWithoutGuidance = generatedFile(fragmentCount = 0)

private val listWithInvalidEntry =
    UnknownListCase("the repository settings then listed NOTES.txt instead of NOTES.md") {
        givenRepositorySettingsListOutputFiles(INVALID_OUTPUT_FILE, GUIDE_FILE_PATH)
    }

private val unreadableLists =
    listOf(
        UnknownListCase("the repository settings became unreadable") { givenRepositorySettingsAreUnreadable() },
        UnknownListCase("the repository settings became a link to a missing file") {
            givenRepositorySettingsLinkTo(MISSING_FILE_PATH)
        },
    )

private val invalidUserLists =
    listOf(
        UnknownUserListCase(
            description = "the user settings then listed NOTES.txt instead of NOTES.md",
            seed = { writeUserSettingsFile("""{"outputFiles":["$INVALID_OUTPUT_FILE","$GUIDE_FILE_PATH"]}""") },
            reportedOutputFiles = GUIDE_FILE_PATH,
        ),
        UnknownUserListCase(
            description = "the user settings then listed no output files",
            seed = { writeUserSettingsFile("""{"outputFiles":[]}""") },
            reportedOutputFiles = "unknown",
        ),
    )

private val unreadableUserLists =
    listOf<Pair<String, ScenarioSeed>>(
        "the user settings became unreadable" to { givenUserSettingsFileIsUnreadable() },
        "the user settings became a link to a missing file" to { givenUserSettingsFileLinksTo(MISSING_FILE_PATH) },
        "the user settings became a link to themselves" to { givenUserSettingsFileLinksTo(userSettingsPath) },
        "the directory of the user settings became a link to a missing directory" to {
            givenUserSettingsDirectoryLinksTo("missing")
        },
        "the directory of the user settings became inaccessible" to { givenUserSettingsDirectoryIsInaccessible() },
    ).map { (description, seed) -> UnknownUserListCase(description, seed, reportedOutputFiles = "unknown") }

private data class InvalidListCase(
    val description: String,
    val seed: ScenarioSeed,
    val repair: ScenarioSeed,
    val settingsToFix: String,
)

private val repairedOutputFiles = listOf(claudeFilePath, GUIDE_FILE_PATH, NOTES_FILE_PATH)

private val invalidListCases =
    listOf(
        InvalidListCase(
            description = "the repository settings also list NOTES.txt",
            seed = {
                givenRepositorySettingsListOutputFiles(*repairedOutputFiles.toTypedArray(), INVALID_OUTPUT_FILE)
            },
            repair = { givenRepositorySettingsListOutputFiles(*repairedOutputFiles.toTypedArray()) },
            settingsToFix = ".loadout.json",
        ),
        InvalidListCase(
            description = "the user settings also list NOTES.txt",
            seed = {
                writeUserSettingsFile(
                    """{"outputFiles":["CLAUDE.md","$GUIDE_FILE_PATH","$NOTES_FILE_PATH","$INVALID_OUTPUT_FILE"]}"""
                )
            },
            repair = { givenUserOutputFilesAreSet(*repairedOutputFiles.toTypedArray()) },
            settingsToFix = "your user settings",
        ),
    )

private val customOutputFilesWereGenerated: ScenarioSeed = {
    givenRepositoryOutputFilesAreSet(NOTES_FILE_PATH, GUIDE_FILE_PATH)
    givenCurrentLoadoutWasSynced()
}

class UnknownOutputFilesE2eSpec : E2eBehaviorSuite({
    context("unknown output files spec") {
        repositoryModes.forEach { mode ->
            given("a repository in ${mode.description} whose settings list NOTES.md and docs/guide.md") {
                val customOutputFiles: ScenarioSeed = mode.seed.andThen(customOutputFilesWereGenerated)

                val activatingCommands =
                    listOf(listOf("sync"), listOf("use", "default"), listOf("sync", "--auto"), mode.initCommand)

                given(listWithInvalidEntry.description) {
                    val listIsInvalid: ScenarioSeed = customOutputFiles.andThen(listWithInvalidEntry.seed)

                    activatingCommands.forEach { command ->
                        action("loadout ${command.joinToString(" ")} is run") {
                            val execution by memoizedCapturedExecution(
                                seed = listIsInvalid,
                                capture = { readManagedOutputsSnapshot() },
                            ) { _ -> runCommand(*command.toTypedArray()) }

                            then("it changes neither the files, their record nor the ignore rules") {
                                execution.scenario.readManagedOutputsSnapshot() shouldBe execution.captured
                            }

                            then("it generates no built-in output file") {
                                execution.scenario.shouldNotHaveGeneratedFiles()
                            }

                            then("it says that it keeps the files it manages until the file is fixed") {
                                execution.result.shouldContainInStderr(KEEPS_FILES_UNTIL_REPOSITORY_REPAIR)
                            }

                            then("it exits with result 0") {
                                execution.result.shouldHaveExitCode(0)
                            }
                        }
                    }

                    action("loadout is run without a subcommand") {
                        val execution by memoizedAction(seed = listIsInvalid)

                        then("it reports no added or removed output files") {
                            execution.result.stderr shouldNotContain OUTPUT_FILES_CHANGE_WARNING
                        }

                        then("it prints no stale output warning") {
                            execution.result.shouldNotHaveStaleWarning()
                        }
                    }

                    given("loadout sync ran and then the settings were repaired") {
                        val settingsWereRepaired: ScenarioSeed =
                            listIsInvalid.andThen {
                                givenCurrentLoadoutWasSynced()
                                givenRepositorySettingsWereRepaired(NOTES_FILE_PATH, GUIDE_FILE_PATH)
                            }

                        action("loadout sync is run") {
                            val execution by memoizedAction("sync", seed = settingsWereRepaired)

                            then("it has nothing to do and nothing to adopt") {
                                execution.result.output shouldBe
                                    "Loadout `default` is active and up to date. Nothing to do.\n"
                            }

                            then("it manages the listed output files") {
                                execution.scenario.readManagedPaths()
                                    .shouldContainExactly(NOTES_FILE_PATH, GUIDE_FILE_PATH)
                            }

                            then("it exits with result 0") {
                                execution.result.shouldHaveExitCode(0)
                            }
                        }
                    }
                }

                unreadableLists.forEach { unreadableList ->
                    given(unreadableList.description) {
                        val settingsAreUnreadable: ScenarioSeed = customOutputFiles.andThen(unreadableList.seed)

                        activatingCommands.forEach { command ->
                            action("loadout ${command.joinToString(" ")} is run") {
                                val execution by memoizedCapturedExecution(
                                    seed = settingsAreUnreadable,
                                    capture = { readGitExcludeFile() },
                                ) { _ -> runCommand(*command.toTypedArray()) }

                                then("it leaves only the injected guidance out of the managed files") {
                                    execution.scenario.shouldHaveWrittenBothFiles(fileWithoutGuidance)
                                }

                                then("it records the new content of the same managed files") {
                                    execution.scenario.shouldHaveRecordedBothFiles()
                                }

                                then("it leaves the ignore rules unchanged") {
                                    execution.scenario.readGitExcludeFile() shouldBe execution.captured
                                }

                                then("it generates no built-in output file") {
                                    execution.scenario.shouldNotHaveGeneratedFiles()
                                }

                                then("it says what it keeps and leaves out until the file is fixed") {
                                    execution.result.shouldContainInStderr(OMITS_GUIDANCE_UNTIL_REPOSITORY_REPAIR)
                                }

                                then("it exits with result 0") {
                                    execution.result.shouldHaveExitCode(0)
                                }
                            }
                        }

                        action("loadout is run without a subcommand") {
                            val execution by memoizedAction(seed = settingsAreUnreadable)

                            then("it reports no added or removed output files") {
                                execution.result.stderr shouldNotContain OUTPUT_FILES_CHANGE_WARNING
                            }

                            then("it warns that the active loadout's output has changed") {
                                execution.result.shouldContainInStderr("$staleWarningLine\n")
                            }

                            then("it says to fix .loadout.json before the sync") {
                                execution.result.stderr shouldEndWith
                                    "Fix .loadout.json, then run 'loadout sync' and restart your agent.\n"
                            }
                        }

                        given("loadout sync ran and then the settings were repaired") {
                            val settingsWereRepaired: ScenarioSeed =
                                settingsAreUnreadable.andThen {
                                    givenCurrentLoadoutWasSynced()
                                    givenRepositorySettingsWereRepaired(NOTES_FILE_PATH, GUIDE_FILE_PATH)
                                }

                            action("loadout sync is run") {
                                val execution by memoizedAction("sync", seed = settingsWereRepaired)

                                then("it writes the injected guidance again") {
                                    execution.scenario.shouldHaveWrittenBothFiles(fileWithGuidance)
                                }

                                then("it manages the listed output files") {
                                    execution.scenario.readManagedPaths()
                                        .shouldContainExactly(NOTES_FILE_PATH, GUIDE_FILE_PATH)
                                }

                                then("it exits with result 0") {
                                    execution.result.shouldHaveExitCode(0)
                                }
                            }
                        }
                    }
                }

                given("NOTES.md was edited") {
                    val notesWereEdited: ScenarioSeed =
                        customOutputFiles.andThen {
                            givenOutputFileWasEdited(NOTES_FILE_PATH)
                        }

                    (unreadableLists + listWithInvalidEntry).forEach { unknownList ->
                        given(unknownList.description) {
                            val outputFilesAreUnknown: ScenarioSeed = notesWereEdited.andThen(unknownList.seed)

                            activatingCommands.forEach { command ->
                                action("loadout ${command.joinToString(" ")} is run") {
                                    val execution by memoizedCapturedExecution(
                                        seed = outputFilesAreUnknown,
                                        capture = { readManagedOutputsSnapshot() },
                                    ) { _ -> runCommand(*command.toTypedArray()) }

                                    then("it changes neither the files, their record nor the ignore rules") {
                                        execution.scenario.readManagedOutputsSnapshot() shouldBe execution.captured
                                    }

                                    then("it leaves NOTES.md hidden from git status") {
                                        execution.scenario.shouldBeHiddenFromGitStatus(NOTES_FILE_PATH)
                                    }

                                    then("it generates no built-in output file") {
                                        execution.scenario.shouldNotHaveGeneratedFiles()
                                    }

                                    then("it reports the edit as a conflict") {
                                        execution.result.shouldContainInStderr(
                                            "  • NOTES.md: it was edited after Loadout generated it\n"
                                        )
                                    }

                                    then("it exits with result 1") {
                                        execution.result.shouldHaveExitCode(1)
                                    }
                                }
                            }

                            given("loadout sync was blocked, then the edit was undone and the settings repaired") {
                                val editWasUndoneAndSettingsRepaired: ScenarioSeed =
                                    outputFilesAreUnknown.andThen {
                                        givenConflictBlocked("sync")
                                        // All outputs are identical. Use the guide to restore NOTES.md.
                                        writeWorkspaceFile(NOTES_FILE_PATH, requireWorkspaceFile(GUIDE_FILE_PATH))
                                        givenRepositorySettingsWereRepaired(NOTES_FILE_PATH, GUIDE_FILE_PATH)
                                    }

                                action("loadout sync is run") {
                                    val execution by memoizedAction("sync", seed = editWasUndoneAndSettingsRepaired)

                                    then("it has nothing to do and nothing to adopt") {
                                        execution.result.output shouldBe
                                            "Loadout `default` is active and up to date. Nothing to do.\n"
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        given("an initialized repository whose settings list NOTES.md and docs/guide.md") {
            val customOutputFiles: ScenarioSeed = {
                givenInitializedGitRepository()
                customOutputFilesWereGenerated()
            }

            given("the repository settings became unreadable") {
                val settingsAreUnreadable: ScenarioSeed =
                    customOutputFiles.andThen {
                        givenRepositorySettingsAreUnreadable()
                    }

                action("loadout config is run") {
                    val execution by memoizedAction("config", seed = settingsAreUnreadable)

                    then("it names the managed files as the output files") {
                        execution.result.shouldContainInStdout(
                            "Output files: NOTES.md, docs/guide.md (already managed by Loadout)\n"
                        )
                    }

                    then("it warns that it could not read the repository settings") {
                        execution.result.stderr shouldStartWith UNREADABLE_SETTINGS_WARNING
                    }

                    then("it says what it keeps and leaves out until the file is fixed") {
                        execution.result.shouldContainInStderr(OMITS_GUIDANCE_UNTIL_REPOSITORY_REPAIR)
                    }

                    then("it warns that the active loadout's output has changed") {
                        execution.result.shouldContainInStderr("$staleWarningLine\n")
                    }

                    then("it reports the injected guidance as unknown") {
                        execution.result.shouldContainInStdout(
                            "Injected guidance: unknown (could not read .loadout.json)\n"
                        )
                    }

                    then("it reports every other setting as unknown") {
                        execution.result.stdout shouldStartWith
                            "Default loadout: unknown\n" +
                            "Fragments home: unknown\n" +
                            "Trusted fragment source hosts: unknown\n" +
                            "Maximum fragment copy size: unknown\n"
                    }
                }

                action("loadout config is run with --maximum-fragment-bytes 1024") {
                    val execution by memoizedAction(
                        "config",
                        "--maximum-fragment-bytes",
                        "1024",
                        seed = settingsAreUnreadable,
                    )

                    then("it warns that it replaced the file") {
                        execution.result.stderr shouldStartWith
                            "Warning: Could not read .loadout.json, so Loadout replaced it. Its other settings are lost. "
                    }

                    then("it reports the output files of the new settings") {
                        execution.result.shouldContainInStdout(
                            "Output files: CLAUDE.md, AGENTS.md, GEMINI.md (built-in default)\n"
                        )
                    }

                    then("it warns which files the next sync removes") {
                        execution.result.shouldContainInStderr("removes NOTES.md, docs/guide.md).\n")
                    }
                }

                action("loadout sync is run with --adopt CLAUDE.md") {
                    val execution by memoizedAction("sync", "--adopt", claudeFilePath, seed = settingsAreUnreadable)

                    then("it rejects CLAUDE.md and says to fix the file first") {
                        execution.result.stderr shouldEndWith
                            "Cannot adopt CLAUDE.md because it is not an output file\n$ADOPT_AFTER_REPOSITORY_REPAIR"
                    }
                }

                given("NOTES.md was edited") {
                    val notesWereEdited: ScenarioSeed =
                        settingsAreUnreadable.andThen {
                            givenOutputFileWasEdited(NOTES_FILE_PATH)
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = notesWereEdited)

                        then("it reports the repair and the conflict without naming the default output files") {
                            execution.result.stderr shouldEndWith
                                OMITS_GUIDANCE_UNTIL_REPOSITORY_REPAIR +
                                "Fix .loadout.json and run 'loadout sync'.\n" +
                                "No output files were changed. Resolve these conflicts first:\n" +
                                "  • NOTES.md: it was edited after Loadout generated it\n" +
                                "To back it up and let Loadout replace it, run:\n" +
                                "  loadout sync --adopt NOTES.md\n" +
                                "Put lasting guidance in a fragment.\n"
                        }
                    }
                }

                given("the user settings list CLAUDE.md") {
                    val userListsClaudeFile: ScenarioSeed =
                        settingsAreUnreadable.andThen {
                            givenUserOutputFilesAreSet(claudeFilePath)
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = userListsClaudeFile)

                        then("it manages only the user's file") {
                            execution.scenario.readManagedPaths().shouldContainExactly(claudeFilePath)
                        }

                        then("it does not claim to keep the files it managed") {
                            execution.result.stderr shouldNotContain "keep managing the same output files"
                        }
                    }

                    action("loadout sync is run with --adopt AGENTS.md") {
                        val execution by memoizedAction("sync", "--adopt", agentsFilePath, seed = userListsClaudeFile)

                        then("it does not ask for a repository settings fix before adoption") {
                            execution.result.stderr shouldNotContain ADOPT_AFTER_REPOSITORY_REPAIR
                        }
                    }
                }
            }

            given("the repository settings became a link to a missing file") {
                val settingsAreDanglingLink: ScenarioSeed =
                    customOutputFiles.andThen {
                        givenRepositorySettingsLinkTo(MISSING_FILE_PATH)
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = settingsAreDanglingLink)

                    then("it warns that it could not read the settings and keeps the files it manages") {
                        execution.result.stderr shouldBe
                            "${UNREADABLE_SETTINGS_WARNING}Cannot open file: .loadout.json\n" +
                            OMITS_GUIDANCE_UNTIL_REPOSITORY_REPAIR
                    }
                }

                action("loadout config is run with --maximum-fragment-bytes 1024") {
                    val execution by memoizedAction(
                        "config",
                        "--maximum-fragment-bytes",
                        "1024",
                        seed = settingsAreDanglingLink,
                    )

                    then("it does not create the missing file") {
                        execution.scenario.pathExists(MISSING_FILE_PATH) shouldBe false
                    }

                    then("it says that it cannot follow the link") {
                        execution.result.stderr shouldStartWith
                            "Failed to write repository settings file: " +
                            ".loadout.json is a symbolic link that Loadout cannot follow\n"
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                action("loadout fragment copy is run") {
                    val execution by memoizedAction(
                        "fragment",
                        "copy",
                        GUIDE_FILE_PATH,
                        seed = settingsAreDanglingLink,
                    )

                    then("it says to fix the settings instead of copying into the default fragments home") {
                        execution.result.stderr shouldStartWith
                            "Cannot open file: .loadout.json\nFix .loadout.json and run the command again.\n"
                    }
                }
            }

            listOf(
                UnknownListCase("the repository settings became a link to themselves") {
                    givenRepositorySettingsLinkTo(repositorySettingsPath)
                },
                UnknownListCase("a directory replaced the repository settings") {
                    givenDirectoryReplacedTheRepositorySettings()
                },
            ).forEach { unknownList ->
                given(unknownList.description) {
                    val settingsCannotBeOpened: ScenarioSeed = customOutputFiles.andThen(unknownList.seed)

                    action("loadout sync is run") {
                        val execution by memoizedCapturedExecution(
                            seed = settingsCannotBeOpened,
                            capture = { readGitExcludeFile() },
                        ) { _ -> runCommand("sync") }

                        then("it leaves only the injected guidance out of the managed files") {
                            execution.scenario.shouldHaveWrittenBothFiles(fileWithoutGuidance)
                        }

                        then("it records the new content of the same managed files") {
                            execution.scenario.shouldHaveRecordedBothFiles()
                        }

                        then("it leaves the ignore rules unchanged") {
                            execution.scenario.readGitExcludeFile() shouldBe execution.captured
                        }

                        then("it warns that it could not read the repository settings") {
                            execution.result.stderr shouldStartWith UNREADABLE_SETTINGS_WARNING
                        }

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }
                    }
                }
            }

            given("the repository settings then listed NOTES.txt instead of NOTES.md") {
                val listIsInvalid: ScenarioSeed =
                    customOutputFiles.andThen {
                        givenRepositorySettingsListOutputFiles(INVALID_OUTPUT_FILE, GUIDE_FILE_PATH)
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = listIsInvalid)

                    then("it warns that the invalid entry was ignored") {
                        execution.result.shouldContainInStderr(INVALID_OUTPUT_FILE_WARNING)
                    }
                }

                given("NOTES.md was edited") {
                    val notesWereEdited: ScenarioSeed =
                        listIsInvalid.andThen {
                            givenOutputFileWasEdited(NOTES_FILE_PATH)
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = notesWereEdited)

                        then("it does not suggest changing the output files with loadout config") {
                            execution.result.stderr shouldEndWith CLOSING_ADVICE_WITHOUT_CONFIG
                        }
                    }
                }

                given("the settings name no default loadout") {
                    val noDefaultLoadout: ScenarioSeed =
                        listIsInvalid.andThen {
                            writeRepositorySettings(requireRepositorySettings().copy(defaultLoadoutName = null))
                        }

                    action("loadout init is run") {
                        val execution by memoizedCapturedExecution(
                            seed = noDefaultLoadout,
                            capture = { requireWorkspaceFile(repositorySettingsPath) },
                        ) { _ -> runCommand("init") }

                        then("it leaves the invalid list in the settings file") {
                            execution.scenario.readWorkspaceFile(repositorySettingsPath) shouldBe execution.captured
                        }

                        then("it says that it set no default and how to continue") {
                            execution.result.shouldContainInStderr(
                                "Left .loadout.json unchanged and set no repository default loadout. " +
                                    "Fix the file and run 'loadout init' again.\n"
                            )
                        }
                    }
                }
            }

            given("the repository settings then listed no output files") {
                val listIsEmpty: ScenarioSeed =
                    customOutputFiles.andThen {
                        givenRepositorySettingsListOutputFiles()
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = listIsEmpty)

                    then("it keeps the files it manages") {
                        execution.scenario.readManagedPaths().shouldContainExactly(NOTES_FILE_PATH, GUIDE_FILE_PATH)
                    }

                    then("it warns about the empty list and says what it keeps") {
                        execution.result.stderr shouldBe
                            "Warning: The empty output file list in .loadout.json was ignored.\n" +
                            KEEPS_FILES_UNTIL_REPOSITORY_REPAIR
                    }
                }

                action("loadout config is run with --maximum-fragment-bytes 1024") {
                    val execution by memoizedAction("config", "--maximum-fragment-bytes", "1024", seed = listIsEmpty)

                    then("it warns that it removed the empty list") {
                        execution.result.stderr shouldStartWith
                            "Warning: The empty output file list in .loadout.json was removed.\n"
                    }
                }
            }

            given("docs/guide.md was dropped from the settings and could not be removed") {
                val cleanupIsPending: ScenarioSeed =
                    customOutputFiles.andThen {
                        givenRepositoryOutputFilesAreSet(NOTES_FILE_PATH)
                        givenDirectoryIsReadOnly("docs")
                        givenSyncCouldNotRemove(GUIDE_FILE_PATH)
                        givenDirectoryIsWritableAgain("docs")
                    }

                given("the repository settings became unreadable") {
                    val settingsAreUnreadable: ScenarioSeed =
                        cleanupIsPending.andThen {
                            givenRepositorySettingsAreUnreadable()
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = settingsAreUnreadable)

                        then("it keeps managing the file that still waits for its removal") {
                            execution.scenario.readManagedPaths().shouldContainExactly(NOTES_FILE_PATH, GUIDE_FILE_PATH)
                        }
                    }

                    given("loadout sync ran and then the settings were repaired") {
                        val settingsWereRepaired: ScenarioSeed =
                            settingsAreUnreadable.andThen {
                                givenCurrentLoadoutWasSynced()
                                givenRepositorySettingsWereRepaired(NOTES_FILE_PATH)
                            }

                        action("loadout sync is run") {
                            val execution by memoizedAction("sync", seed = settingsWereRepaired)

                            then("it removes the file that the settings dropped") {
                                execution.scenario.readWorkspaceFile(GUIDE_FILE_PATH).shouldBeNull()
                            }
                        }
                    }
                }
            }
        }

        given("an initialized repository whose user settings list NOTES.md and docs/guide.md") {
            val userOutputFiles: ScenarioSeed = {
                givenInitializedGitRepository()
                givenUserOutputFilesAreSet(NOTES_FILE_PATH, GUIDE_FILE_PATH)
                givenCurrentLoadoutWasSynced()
            }

            suspend fun BehaviorSpecGivenContainerScope.unknownUserListPaths(
                unknownList: UnknownUserListCase,
                userListIsUnknown: ScenarioSeed,
            ) {
                action("loadout config is run with --user") {
                    val execution by memoizedAction("config", "--user", seed = userListIsUnknown)

                    then("it reports the user's output files as ${unknownList.reportedOutputFiles}") {
                        execution.result.shouldContainInStdout("Output files: ${unknownList.reportedOutputFiles}\n")
                    }
                }

                action("loadout sync is run with --adopt CLAUDE.md") {
                    val execution by memoizedAction("sync", "--adopt", claudeFilePath, seed = userListIsUnknown)

                    then("it rejects CLAUDE.md and says to fix the user settings first") {
                        execution.result.stderr shouldEndWith
                            "Cannot adopt CLAUDE.md because it is not an output file\n$ADOPT_AFTER_USER_REPAIR"
                    }
                }

                given("NOTES.md was edited") {
                    val notesWereEdited: ScenarioSeed =
                        userListIsUnknown.andThen {
                            givenOutputFileWasEdited(NOTES_FILE_PATH)
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = notesWereEdited)

                        then("it does not suggest changing the output files with loadout config") {
                            execution.result.stderr shouldEndWith CLOSING_ADVICE_WITHOUT_CONFIG
                        }
                    }
                }
            }

            invalidUserLists.forEach { invalidList ->
                given(invalidList.description) {
                    val userListIsInvalid: ScenarioSeed = userOutputFiles.andThen(invalidList.seed)

                    action("loadout sync is run") {
                        val execution by memoizedCapturedExecution(
                            seed = userListIsInvalid,
                            capture = { readManagedOutputsSnapshot() },
                        ) { _ -> runCommand("sync") }

                        then("it changes neither the files, their record nor the ignore rules") {
                            execution.scenario.readManagedOutputsSnapshot() shouldBe execution.captured
                        }

                        then("it says that it keeps the files it manages until the user settings are fixed") {
                            execution.result.stderr shouldEndWith KEEPS_FILES_UNTIL_USER_REPAIR
                        }
                    }

                    unknownUserListPaths(invalidList, userListIsInvalid)
                }
            }

            unreadableUserLists.forEach { unreadableList ->
                given(unreadableList.description) {
                    val userSettingsAreUnreadable: ScenarioSeed = userOutputFiles.andThen(unreadableList.seed)

                    action("loadout sync is run") {
                        val execution by memoizedCapturedExecution(
                            seed = userSettingsAreUnreadable,
                            capture = { readGitExcludeFile() },
                        ) { _ -> runCommand("sync") }

                        then("it leaves only the injected guidance out of the managed files") {
                            execution.scenario.shouldHaveWrittenBothFiles(fileWithoutGuidance)
                        }

                        then("it records the new content of the same managed files") {
                            execution.scenario.shouldHaveRecordedBothFiles()
                        }

                        then("it leaves the ignore rules unchanged") {
                            execution.scenario.readGitExcludeFile() shouldBe execution.captured
                        }

                        then("it says what it keeps and leaves out until the user settings are fixed") {
                            execution.result.stderr shouldEndWith OMITS_GUIDANCE_UNTIL_USER_REPAIR
                        }
                    }

                    unknownUserListPaths(unreadableList, userSettingsAreUnreadable)
                }
            }

            given("the user settings became a link to a file that was moved away") {
                val userSettingsAreDanglingLink: ScenarioSeed =
                    userOutputFiles.andThen {
                        givenUserSettingsFileLinksTo(MISSING_FILE_PATH)
                    }

                action("loadout config is run with --user --output-files CLAUDE.md") {
                    val execution by memoizedAction(
                        "config",
                        "--user",
                        "--output-files",
                        claudeFilePath,
                        seed = userSettingsAreDanglingLink,
                    )

                    then("it does not create the missing file") {
                        execution.scenario.pathExists("${execution.scenario.xdgConfigRoot}/loadout/$MISSING_FILE_PATH")
                            .shouldBe(false)
                    }

                    then("it says that it cannot follow the link") {
                        execution.result.stderr shouldStartWith
                            "Failed to write user settings file: ${execution.scenario.userSettingsPath} " +
                            "is a symbolic link that Loadout cannot follow\n"
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }
        }

        given("the fragments home is guides and the user settings list fragments/notes.md") {
            val userFileIsInDefaultFragmentsHome: ScenarioSeed = {
                givenInitializedGitRepository()
                givenFragmentsHomeIsConfigured("guides")
                givenUserOutputFilesAreSet(claudeFilePath, "fragments/notes.md")
                givenCurrentLoadoutWasSynced()
            }

            given("the repository settings became unreadable") {
                val settingsAreUnreadable: ScenarioSeed =
                    userFileIsInDefaultFragmentsHome.andThen {
                        givenRepositorySettingsAreUnreadable()
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = settingsAreUnreadable)

                    then("it keeps managing fragments/notes.md") {
                        execution.scenario.readManagedPaths()
                            .shouldContainExactly(claudeFilePath, "fragments/notes.md")
                    }

                    then("it says to fix .loadout.json") {
                        execution.result.shouldContainInStderr(OMITS_GUIDANCE_UNTIL_REPOSITORY_REPAIR)
                    }

                    then("it does not say that it ignored an entry of the user settings") {
                        execution.result.stderr shouldNotContain "in your user settings"
                    }
                }

                action("loadout sync is run with --adopt AGENTS.md") {
                    val execution by memoizedAction("sync", "--adopt", agentsFilePath, seed = settingsAreUnreadable)

                    then("it rejects AGENTS.md and says to fix .loadout.json first") {
                        execution.result.stderr shouldEndWith
                            "Cannot adopt AGENTS.md because it is not an output file\n$ADOPT_AFTER_REPOSITORY_REPAIR"
                    }
                }
            }
        }

        given("the fragments home is guides and the user settings list only guides/notes.md") {
            val userFileIsInFragmentsHome: ScenarioSeed = {
                givenInitializedGitRepository()
                givenFragmentsHomeIsConfigured("guides")
                givenUserOutputFilesAreSet("guides/notes.md")
                givenCurrentLoadoutWasSynced()
            }

            given("the repository settings list NOTES.txt") {
                val repositoryListIsInvalid: ScenarioSeed =
                    userFileIsInFragmentsHome.andThen {
                        givenRepositorySettingsListOutputFiles(INVALID_OUTPUT_FILE)
                    }

                action("loadout config is run") {
                    val execution by memoizedAction("config", seed = repositoryListIsInvalid)

                    then("it also warns that the user's entry was ignored") {
                        execution.result.shouldContainInStderr(
                            "Warning: Invalid output file 'guides/notes.md' in your user settings was ignored: "
                        )
                    }
                }
            }
        }

        given("the fragments home is guides and the repository settings list NOTES.md and fragments/notes.md") {
            val outputFileIsInDefaultFragmentsHome: ScenarioSeed = {
                givenInitializedGitRepository()
                givenFragmentsHomeIsConfigured("guides")
                givenRepositoryOutputFilesAreSet(NOTES_FILE_PATH, FILE_IN_DEFAULT_FRAGMENTS_HOME)
                givenCurrentLoadoutWasSynced()
            }

            given("the settings file then named the invalid fragments home guides/") {
                val fragmentsHomeIsInvalid: ScenarioSeed =
                    outputFileIsInDefaultFragmentsHome.andThen {
                        givenRepositorySettingsNameFragmentsHome("guides/")
                    }

                action("loadout config is run with --fragments-home guides") {
                    val execution by memoizedAction(
                        "config",
                        "--fragments-home",
                        "guides",
                        seed = fragmentsHomeIsInvalid,
                    )

                    then("it keeps both output files in the repository settings") {
                        execution.scenario.requireRepositorySettings().outputFiles shouldBe
                            listOf(NOTES_FILE_PATH, FILE_IN_DEFAULT_FRAGMENTS_HOME)
                    }

                    then("it prints no warning") {
                        execution.result.shouldHaveNoUnexpectedStderr()
                    }
                }

                given("the fragments home was repaired with loadout config") {
                    val fragmentsHomeWasRepaired: ScenarioSeed =
                        fragmentsHomeIsInvalid.andThen {
                            givenFragmentsHomeIsConfigured("guides")
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = fragmentsHomeWasRepaired)

                        then("it keeps managing both output files") {
                            execution.scenario.readManagedPaths()
                                .shouldContainExactly(NOTES_FILE_PATH, FILE_IN_DEFAULT_FRAGMENTS_HOME)
                        }
                    }
                }
            }
        }

        given("the settings file names the invalid fragments home guides/ and lists guides/notes.md") {
            val outputFileIsInNamedDirectory: ScenarioSeed = {
                givenInitializedGitRepository()
                givenRepositorySettingsListOutputFiles("guides/notes.md")
                givenRepositorySettingsNameFragmentsHome("guides/")
            }

            action("loadout config is run with --fragments-home guides") {
                val execution by memoizedCapturedExecution(
                    seed = outputFileIsInNamedDirectory,
                    capture = { requireWorkspaceFile(repositorySettingsPath) },
                ) { _ -> runCommand("config", "--fragments-home", "guides") }

                then("it rejects the fragments home that would hold an output file") {
                    execution.result.stderr shouldStartWith
                        "Validation error in 'output-files': 'guides/notes.md' is inside guides/"
                }

                then("it leaves the settings file unchanged") {
                    execution.scenario.requireWorkspaceFile(repositorySettingsPath) shouldBe execution.captured
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }
        }

        given("a fresh clone in which Loadout has generated nothing") {
            val freshClone: ScenarioSeed = {
                givenUninitializedGitRepository()
                givenValidLoadout()
            }

            given("the repository settings are unreadable") {
                val settingsAreUnreadable: ScenarioSeed =
                    freshClone.andThen {
                        givenRepositorySettingsAreUnreadable()
                    }

                action("loadout use is run with alpha") {
                    val execution by memoizedAction("use", "alpha", seed = settingsAreUnreadable)

                    then("it generates the built-in output files") {
                        execution.scenario.shouldHaveGeneratedFiles()
                    }

                    then("it does not claim to keep files it manages") {
                        execution.result.stderr shouldNotContain "keep managing the same output files"
                    }
                }

                given("the user settings list CLAUDE.md and fragments/notes.md") {
                    val userFileIsInDefaultFragmentsHome: ScenarioSeed =
                        settingsAreUnreadable.andThen {
                            givenUserOutputFilesAreSet(claudeFilePath, "fragments/notes.md")
                        }

                    action("loadout config is run") {
                        val execution by memoizedAction("config", seed = userFileIsInDefaultFragmentsHome)

                        then("it reports the remaining entry as part of the user's list") {
                            execution.result.shouldContainInStdout(
                                "Output files: CLAUDE.md (valid entries in your user settings)\n"
                            )
                        }
                    }
                }
            }

            invalidListCases.forEach { invalidList ->
                given("${invalidList.description}, NOTES.md is hand-written and docs is read-only") {
                    val secondFileCannotBeWritten: ScenarioSeed =
                        freshClone.andThen {
                            givenHandWrittenAgentFileExists(NOTES_FILE_PATH)
                            createWorkspaceDirectory("docs")
                            givenDirectoryIsReadOnly("docs")
                        }.andThen(invalidList.seed)

                    listOf(listOf("use", "alpha"), listOf("init")).forEach { command ->
                        val adoptingCommand = command + listOf("--adopt", NOTES_FILE_PATH)
                        val commandLine = "loadout ${adoptingCommand.joinToString(" ")}"

                        action("$commandLine is run") {
                            val execution by memoizedAction(
                                *adoptingCommand.toTypedArray(),
                                seed = secondFileCannotBeWritten,
                            )

                            then("it says to repair the settings before the retry") {
                                execution.result.stderr shouldEndWith
                                    "Files already written: CLAUDE.md\n" +
                                    "Fix ${invalidList.settingsToFix} first. Otherwise, the retry will " +
                                    "only update files Loadout already manages. Then run:\n" +
                                    "  $commandLine\n"
                            }

                            then("it exits with result 1") {
                                execution.result.shouldHaveExitCode(1)
                            }
                        }

                        given("$commandLine stopped, then the settings and docs were repaired") {
                            val settingsWereRepaired: ScenarioSeed =
                                secondFileCannotBeWritten.andThen {
                                    givenActivationCouldNotWrite(GUIDE_FILE_PATH, *adoptingCommand.toTypedArray())
                                    givenDirectoryIsWritableAgain("docs")
                                }.andThen(invalidList.repair)

                            action("$commandLine is run") {
                                val execution by memoizedAction(
                                    *adoptingCommand.toTypedArray(),
                                    seed = settingsWereRepaired,
                                )

                                then("it manages every listed output file") {
                                    execution.scenario.readManagedPaths()
                                        .shouldContainExactlyInAnyOrder(*repairedOutputFiles.toTypedArray())
                                }

                                then("it generates the file that it could not write before") {
                                    execution.scenario.shouldHaveBodyAfterGuidance(
                                        firstFragmentContent,
                                        GUIDE_FILE_PATH
                                    )
                                }

                                then("it exits with result 0") {
                                    execution.result.shouldHaveExitCode(0)
                                }
                            }
                        }
                    }
                }
            }

            given("the repository settings list NOTES.md") {
                val repositoryListsNotes: ScenarioSeed =
                    freshClone.andThen {
                        givenRepositorySettingsListOutputFiles(NOTES_FILE_PATH)
                    }

                given("the user settings are unreadable") {
                    val userSettingsAreUnreadable: ScenarioSeed =
                        repositoryListsNotes.andThen {
                            givenUserSettingsFileIsUnreadable()
                        }

                    action("loadout use is run with alpha") {
                        val execution by memoizedAction("use", "alpha", seed = userSettingsAreUnreadable)

                        then("it generates only the repository's file") {
                            execution.scenario.readManagedPaths().shouldContainExactly(NOTES_FILE_PATH)
                        }
                    }
                }

                given("the user settings list NOTES.txt and docs/guide.md") {
                    val userListIsInvalid: ScenarioSeed =
                        repositoryListsNotes.andThen {
                            writeUserSettingsFile("""{"outputFiles":["$INVALID_OUTPUT_FILE","$GUIDE_FILE_PATH"]}""")
                        }

                    action("loadout use is run with alpha") {
                        val execution by memoizedAction("use", "alpha", seed = userListIsInvalid)

                        then("it generates only the valid entry of the user's list") {
                            execution.scenario.readManagedPaths().shouldContainExactly(GUIDE_FILE_PATH)
                        }
                    }

                    action("loadout config is run") {
                        val execution by memoizedAction("config", seed = userListIsInvalid)

                        then("it reports the valid entry as part of the user's list") {
                            execution.result.shouldContainInStdout(
                                "Output files: docs/guide.md (valid entries in your user settings)\n"
                            )
                        }
                    }
                }
            }

            given("the repository settings list NOTES.txt and docs/guide.md") {
                val listIsInvalid: ScenarioSeed =
                    freshClone.andThen {
                        givenRepositorySettingsListOutputFiles(INVALID_OUTPUT_FILE, GUIDE_FILE_PATH)
                    }

                action("loadout use is run with alpha") {
                    val execution by memoizedAction("use", "alpha", seed = listIsInvalid)

                    then("it generates only the valid entry") {
                        execution.scenario.readManagedPaths().shouldContainExactly(GUIDE_FILE_PATH)
                    }
                }

                action("loadout config is run") {
                    val execution by memoizedAction("config", seed = listIsInvalid)

                    then("it reports the valid entry as part of an invalid list") {
                        execution.result.shouldContainInStdout(
                            "Output files: docs/guide.md (valid entries in the repository settings)\n"
                        )
                    }
                }
            }
        }

        given("two loadouts exist and neither is active") {
            val noActiveLoadout: ScenarioSeed = {
                givenTwoValidLoadoutsExist()
            }

            action("loadout sync is run with --auto") {
                val execution by memoizedAction("sync", "--auto", seed = noActiveLoadout)

                then("it prints nothing") {
                    execution.result.output shouldBe ""
                }
            }

            given("the repository settings are unreadable") {
                val settingsAreUnreadable: ScenarioSeed =
                    noActiveLoadout.andThen {
                        givenRepositorySettingsAreUnreadable()
                    }

                action("loadout sync is run with --auto") {
                    val execution by memoizedAction("sync", "--auto", seed = settingsAreUnreadable)

                    then("it warns that the repository settings could not be read") {
                        execution.result.stderr shouldStartWith UNREADABLE_SETTINGS_WARNING
                    }

                    then("it prints nothing on standard output") {
                        execution.result.stdout shouldBe ""
                    }

                    then("it leaves the repository settings unchanged") {
                        execution.scenario.readWorkspaceFile(repositorySettingsPath) shouldBe
                            unreadableRepositorySettings
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }
            }

            given("the repository settings list NOTES.txt") {
                val listIsInvalid: ScenarioSeed =
                    noActiveLoadout.andThen {
                        givenRepositorySettingsListOutputFiles(INVALID_OUTPUT_FILE)
                    }

                action("loadout init is run") {
                    val execution by memoizedAction("init", seed = listIsInvalid)

                    then("it does not suggest a command that would drop the invalid entry") {
                        execution.result.output shouldNotContain "loadout config --default-loadout"
                    }
                }
            }
        }
    }
})
