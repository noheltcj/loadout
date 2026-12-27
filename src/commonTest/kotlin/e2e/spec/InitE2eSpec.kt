@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import cli.Constants
import domain.entity.RepositorySettings
import e2e.support.COMMITTED_BARE_REPOSITORY_PATH
import e2e.support.E2eBehaviorSuite
import e2e.support.POST_CHECKOUT_REGISTRATION_NAME
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.agentsFilePath
import e2e.support.andThen
import e2e.support.bodyAfterGuidance
import e2e.support.claudeFilePath
import e2e.support.firstFragmentContent
import e2e.support.freshClonePath
import e2e.support.givenCommittedBareRepositoryClaimsTheFilesystem
import e2e.support.givenConflictBlocked
import e2e.support.givenExistingLoadoutsAlreadyExistBeforeInit
import e2e.support.givenFileExistsOutsideWorkspace
import e2e.support.givenGitRepositoryExists
import e2e.support.givenHandWrittenAgentFileExists
import e2e.support.givenInitCouldNotBackUp
import e2e.support.givenLoadoutWasSelected
import e2e.support.givenLocalStateIsUnreadable
import e2e.support.givenOutputFilesWereCommitted
import e2e.support.givenRepoInitializedInSharedMode
import e2e.support.givenRepositoryDefaultLoadoutIsSet
import e2e.support.givenRepositorySettingsAreReadOnly
import e2e.support.givenRepositorySettingsAreUnreadable
import e2e.support.givenRepositoryWasCloned
import e2e.support.givenSymbolicLinkExists
import e2e.support.givenTwoValidLoadoutsExist
import e2e.support.givenUninitializedGitRepository
import e2e.support.givenValidLoadout
import e2e.support.handWrittenAgentGuidance
import e2e.support.nestedAgentFilePath
import e2e.support.postCheckoutHookPath
import e2e.support.postMergeHookPath
import e2e.support.repositorySettingsPath
import e2e.support.requireBackupPath
import e2e.support.requireWorkspaceFile
import e2e.support.shouldBeVisibleToGitStatus
import e2e.support.shouldContainInStderr
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveActiveLoadoutName
import e2e.support.shouldHaveBodyAfterGuidance
import e2e.support.shouldHaveExecutableWorkspaceFile
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveGeneratedFiles
import e2e.support.shouldHaveGitLocalConfig
import e2e.support.shouldHaveNoHookLaunchers
import e2e.support.shouldHaveNoUnexpectedStderr
import e2e.support.shouldHaveNoUntrackedFilesInGitStatus
import e2e.support.shouldHaveRecordedCurrentContentOf
import e2e.support.shouldHaveRepositoryDefaultLoadoutName
import e2e.support.shouldListLocalGitHook
import e2e.support.shouldListNoLoadoutGitHook
import e2e.support.shouldNotHaveGeneratedFiles
import e2e.support.unreadableLocalState
import e2e.support.unreadableRepositorySettings
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldContainInOrder
import io.kotest.matchers.string.shouldNotContain

private const val NESTED_WORKSPACE_PATH = "packages/api"

private data class HookFileContentsCapture(
    val postCheckoutHookContent: String,
    val postMergeHookContent: String,
)

class InitE2eSpec : E2eBehaviorSuite({
    context("loadout init spec") {
        given("the workspace has no loadouts and no repository settings") {
            action("loadout init is run in shared mode") {
                val execution by memoizedAction("init")

                then("it prints no warnings or errors") {
                    execution.result.shouldHaveNoUnexpectedStderr()
                }

                then("it does not generate an initial fragment") {
                    execution.scenario
                        .readWorkspaceFile("${RepositorySettings.DEFAULT_FRAGMENTS_HOME}/loadout-architect.md")
                        .shouldBeNull()
                }

                then("it creates the default loadout") {
                    execution.scenario.readLoadout("default").shouldNotBeNull()
                }

                then("the default loadout starts without fragments") {
                    execution.scenario.readLoadout("default")?.fragments shouldBe emptyList()
                }

                then("it activates the default loadout") {
                    execution.scenario.shouldHaveActiveLoadoutName("default")
                }

                then("it writes CLAUDE.md, AGENTS.md, and GEMINI.md") {
                    execution.scenario.shouldHaveGeneratedFiles()
                }

                then("it prints the shared-mode completion note") {
                    execution.result.stdout.shouldContain(
                        "Note: In shared mode, commit your loadout definitions to share them with your team."
                    )
                }
            }

            action("loadout init is run in local mode") {
                val execution by memoizedAction("init", "--mode", "local")

                then("it creates the default loadout") {
                    execution.scenario.readLoadout("default").shouldNotBeNull()
                }

                then("it activates the default loadout") {
                    execution.scenario.shouldHaveActiveLoadoutName("default")
                }

                then("it writes CLAUDE.md, AGENTS.md, and GEMINI.md") {
                    execution.scenario.shouldHaveGeneratedFiles()
                }

                then("it says to repeat init if the directory becomes a git repository") {
                    execution.result.shouldContainInStdout(
                        "  If you run 'git init' here, run 'loadout init --mode local' again " +
                            "to hide the Loadout files.\n"
                    )
                }

                then("it prints the local-mode completion note") {
                    execution.result.stdout.shouldContain(
                        "Note: In local mode, keep your loadout definitions out of version control."
                    )
                }
            }
        }

        given("existing loadouts already exist before init") {
            val existingLoadoutsAlreadyExistBeforeInit: ScenarioSeed = {
                givenExistingLoadoutsAlreadyExistBeforeInit()
            }

            action("loadout init is run in shared mode") {
                val execution by memoizedAction(
                    "init",
                    seed = existingLoadoutsAlreadyExistBeforeInit
                )

                then("it does not create a second default loadout") {
                    execution.scenario.readLoadout("default").shouldBeNull()
                    execution.scenario.listLoadoutNames().shouldContainExactly(listOf("existing"))
                }

                then("it sets the only existing loadout as the repository default") {
                    execution.scenario.shouldHaveRepositoryDefaultLoadoutName("existing")
                }

                then("it activates the existing loadout") {
                    execution.scenario.shouldHaveActiveLoadoutName("existing")
                }

                then("it generates the output files from the existing loadout") {
                    execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                }

                then("it names the loadout it used") {
                    execution.result.shouldContainInStdout("  Using loadout 'existing'\n")
                }
            }

            action("loadout init is run in local mode") {
                val execution by memoizedAction(
                    "init",
                    "--mode",
                    "local",
                    seed = existingLoadoutsAlreadyExistBeforeInit,
                )

                then("it activates the existing loadout") {
                    execution.scenario.shouldHaveActiveLoadoutName("existing")
                }

                then("it creates no repository settings") {
                    execution.scenario.readRepositorySettings().shouldBeNull()
                }
            }

            given("the repository settings are unreadable") {
                val repositorySettingsAreUnreadable: ScenarioSeed =
                    existingLoadoutsAlreadyExistBeforeInit.andThen {
                        givenRepositorySettingsAreUnreadable()
                    }

                action("loadout init is run in local mode") {
                    val execution by memoizedAction("init", "--mode", "local", seed = repositorySettingsAreUnreadable)

                    then("it says to fix the file and repeat init in local mode") {
                        execution.result.shouldContainInStderr(
                            "Fix .loadout.json and run 'loadout init --mode local' again. Until then, " +
                                "Git may list your fragments as untracked files.\n"
                        )
                    }

                    then("it does not report success") {
                        execution.result.stdout shouldNotContain "Loadout initialized successfully!"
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
                        repositorySettingsAreUnreadable.andThen {
                            givenHandWrittenAgentFileExists()
                        }

                    action("loadout init is run in shared mode") {
                        val execution by memoizedAction("init", seed = handWrittenClaudeFile)

                        then("it says to fix .loadout.json and repeat the command") {
                            execution.result.shouldContainInStderr(
                                "Fix .loadout.json and run 'loadout init'. Until then, Loadout uses its default output files.\n"
                            )
                        }

                        then("it does not suggest changing the output files with loadout config") {
                            execution.result.stderr shouldNotContain "loadout config"
                        }
                    }

                    action("loadout init is run in shared mode with --adopt CLAUDE.md") {
                        val execution by memoizedAction(
                            "init",
                            "--adopt",
                            claudeFilePath,
                            seed = handWrittenClaudeFile,
                        )

                        then("it says to fix the file before moving the backup into a fragment") {
                            execution.result.shouldContainInStderr(
                                "To keep the guidance in CLAUDE.md, fix .loadout.json, move its backup into your " +
                                    "fragments directory, and link it with 'loadout fragment link'.\n"
                            )
                        }

                        then("it does not suggest the default fragments directory") {
                            execution.result.stderr shouldNotContain "fragments/claude.md"
                        }
                    }

                    given("a hand-written AGENTS.md also exists") {
                        val handWrittenAgentFiles: ScenarioSeed =
                            handWrittenClaudeFile.andThen {
                                givenHandWrittenAgentFileExists(agentsFilePath)
                            }

                        action("loadout init is run in shared mode with --adopt for both files") {
                            val execution by memoizedAction(
                                "init",
                                "--adopt",
                                claudeFilePath,
                                "--adopt",
                                agentsFilePath,
                                seed = handWrittenAgentFiles,
                            )

                            then("it says to fix the file before moving both backups into fragments") {
                                execution.result.shouldContainInStderr(
                                    "To keep the guidance in CLAUDE.md, AGENTS.md, fix .loadout.json, move their " +
                                        "backups into your fragments directory, and link them with " +
                                        "'loadout fragment link'.\n"
                                )
                            }
                        }
                    }
                }

                action("loadout init is run in shared mode") {
                    val execution by memoizedAction("init", seed = repositorySettingsAreUnreadable)

                    then("it leaves the repository settings unchanged") {
                        execution.scenario.readWorkspaceFile(repositorySettingsPath) shouldBe
                            unreadableRepositorySettings
                    }

                    then("it does not suggest user settings that could override the unreadable ones") {
                        execution.result.stdout shouldNotContain "loadout config --user"
                    }

                    then("it says that it set no default and how to continue") {
                        execution.result.shouldContainInStderr(
                            "Left .loadout.json unchanged and set no repository default loadout. " +
                                "Fix the file and run 'loadout init' again.\n"
                        )
                    }

                    then("it activates the existing loadout") {
                        execution.scenario.shouldHaveActiveLoadoutName("existing")
                    }

                    then("it does not report success") {
                        execution.result.stdout.shouldNotContain("Loadout initialized successfully!")
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }
            }

            given("a hand-written CLAUDE.md exists") {
                val handWrittenClaudeFile: ScenarioSeed =
                    existingLoadoutsAlreadyExistBeforeInit.andThen {
                        givenHandWrittenAgentFileExists()
                    }

                action("loadout init is run in shared mode") {
                    val execution by memoizedAction("init", seed = handWrittenClaudeFile)

                    then("it suggests repeating init with --adopt CLAUDE.md") {
                        execution.result.shouldContainInStderr("  loadout init --adopt CLAUDE.md\n")
                    }

                    then("it does not set a repository default loadout") {
                        execution.scenario.shouldHaveRepositoryDefaultLoadoutName(null)
                    }

                    then("it activates no loadout") {
                        execution.scenario.shouldHaveActiveLoadoutName(null)
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                given("the conflict then blocked loadout init in shared mode") {
                    val initWasBlocked: ScenarioSeed =
                        handWrittenClaudeFile.andThen {
                            givenConflictBlocked("init")
                        }

                    action("loadout init is run with --adopt CLAUDE.md") {
                        val execution by memoizedAction("init", "--adopt", claudeFilePath, seed = initWasBlocked)

                        then("it replaces CLAUDE.md with the guidance of the existing loadout") {
                            execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                        }

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }
                    }
                }
            }
        }

        given("two loadouts exist and one is already the repository default") {
            val repositoryDefaultAlreadySelected: ScenarioSeed = {
                givenTwoValidLoadoutsExist()
                givenRepositoryDefaultLoadoutIsSet("beta")
            }

            action("loadout init is run in shared mode") {
                val execution by memoizedAction("init", seed = repositoryDefaultAlreadySelected)

                then("it preserves the configured repository default loadout") {
                    execution.scenario.shouldHaveRepositoryDefaultLoadoutName("beta")
                }

                then("it reports that the existing selection was kept") {
                    execution.result.shouldContainInStdout("Kept the repository default loadout 'beta'")
                }

                then("it does not print guidance for choosing a default loadout") {
                    execution.result.stdout.shouldNotContain("loadout config --default-loadout <name>")
                }

                then("it activates the repository default loadout") {
                    execution.scenario.shouldHaveActiveLoadoutName("beta")
                }
            }

            given("it was activated and the local state then became unreadable") {
                val localStateIsUnreadable: ScenarioSeed =
                    repositoryDefaultAlreadySelected.andThen {
                        givenLoadoutWasSelected("beta")
                        givenLocalStateIsUnreadable()
                    }

                action("loadout init is run in shared mode") {
                    val execution by memoizedAction("init", seed = localStateIsUnreadable)

                    then("it activates the repository default loadout") {
                        execution.scenario.shouldHaveActiveLoadoutName("beta")
                    }

                    then("it says how to manage the matching CLAUDE.md again") {
                        execution.result.shouldContainInStdout(
                            "CLAUDE.md already matches, but Loadout does not manage it. " +
                                "To manage it, run: loadout sync --adopt CLAUDE.md\n"
                        )
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }
            }

            given("the other loadout is active") {
                val otherLoadoutIsActive: ScenarioSeed =
                    repositoryDefaultAlreadySelected.andThen {
                        givenLoadoutWasSelected("alpha")
                    }

                action("loadout init is run in shared mode") {
                    val execution by memoizedAction("init", seed = otherLoadoutIsActive)

                    then("it keeps the active loadout") {
                        execution.scenario.shouldHaveActiveLoadoutName("alpha")
                    }

                    then("it keeps the guidance of the active loadout in the output files") {
                        execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                    }
                }

                given("the active loadout was deleted by hand") {
                    val activeLoadoutWasDeleted: ScenarioSeed =
                        otherLoadoutIsActive.andThen {
                            deleteWorkspaceFile("${Constants.LOADOUTS_DIR}/alpha.json")
                        }

                    action("loadout init is run in shared mode") {
                        val execution by memoizedAction("init", seed = activeLoadoutWasDeleted)

                        then("it activates the repository default loadout") {
                            execution.scenario.shouldHaveActiveLoadoutName("beta")
                        }
                    }
                }
            }
        }

        given("two loadouts exist and none is selected") {
            val noLoadoutIsSelected: ScenarioSeed = {
                givenTwoValidLoadoutsExist()
            }

            action("loadout init is run in shared mode") {
                val execution by memoizedAction("init", seed = noLoadoutIsSelected)

                then("it says how to activate a loadout") {
                    execution.result.shouldContainInStdout(
                        "No loadout is active, so no output files were generated. " +
                            "To choose a loadout, run:\n  loadout list\n  loadout use <name>\n"
                    )
                }

                then("it generates no output files") {
                    execution.scenario.shouldNotHaveGeneratedFiles()
                }

                then("it does not report success") {
                    execution.result.stdout.shouldNotContain("Loadout initialized successfully!")
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }
            }

            given("a hand-written CLAUDE.md exists") {
                val handWrittenClaudeFile: ScenarioSeed =
                    noLoadoutIsSelected.andThen {
                        givenHandWrittenAgentFileExists()
                    }

                action("loadout init is run with --adopt CLAUDE.md") {
                    val execution by memoizedAction(
                        "init",
                        "--adopt",
                        claudeFilePath,
                        seed = handWrittenClaudeFile,
                    )

                    then("it rejects the adoption and prints the commands to run instead") {
                        execution.result.stderr shouldBe
                            "Cannot adopt CLAUDE.md because no loadout is active\n" +
                            "To choose a loadout first, run:\n" +
                            "  loadout init\n  loadout use <name> --adopt CLAUDE.md\n"
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                action("loadout init is run in local mode with --adopt CLAUDE.md") {
                    val execution by memoizedAction(
                        "init",
                        "--mode",
                        "local",
                        "--adopt",
                        claudeFilePath,
                        seed = handWrittenClaudeFile,
                    )

                    then("it prints the command that records local mode before the one that adopts") {
                        execution.result.shouldContainInStderr(
                            "  loadout init --mode local\n  loadout use <name> --adopt CLAUDE.md\n"
                        )
                    }
                }
            }

            given("the repository settings are unreadable") {
                val repositorySettingsAreUnreadable: ScenarioSeed =
                    noLoadoutIsSelected.andThen {
                        givenRepositorySettingsAreUnreadable()
                    }

                action("loadout init is run in shared mode") {
                    val execution by memoizedAction("init", seed = repositorySettingsAreUnreadable)

                    then("it does not suggest a command that replaces the settings") {
                        execution.result.stdout.shouldNotContain("loadout config --default-loadout <name>")
                    }
                }

                action("loadout init is run with --adopt CLAUDE.md") {
                    val execution by memoizedAction(
                        "init",
                        "--adopt",
                        claudeFilePath,
                        seed = repositorySettingsAreUnreadable,
                    )

                    then("it warns about the settings before it rejects the adoption") {
                        execution.result.stderr.shouldContainInOrder(
                            "Warning: Could not read .loadout.json, so Loadout ignored it. ",
                            "Cannot adopt CLAUDE.md",
                        )
                    }

                    then("it says to fix the file before adopting") {
                        execution.result.shouldContainInStderr(
                            "Fix .loadout.json so Loadout can check which files you can adopt.\n"
                        )
                    }
                }
            }

            given("the local state is unreadable") {
                val localStateIsUnreadable: ScenarioSeed =
                    noLoadoutIsSelected.andThen {
                        givenLocalStateIsUnreadable()
                    }

                action("loadout init is run in shared mode") {
                    val execution by memoizedAction("init", seed = localStateIsUnreadable)

                    then("it warns that it could not read the local state") {
                        execution.result.shouldContainInStderr(
                            "Warning: Could not read the local state in ${Constants.LOCAL_LOADOUT_STATE_FILE}"
                        )
                    }

                    then("it leaves the local state file unchanged") {
                        execution.scenario.readWorkspaceFile(Constants.LOCAL_LOADOUT_STATE_FILE) shouldBe
                            unreadableLocalState
                    }
                }
            }
        }

        given("two loadouts exist and the configured default names a deleted loadout") {
            val repositoryDefaultIsStale: ScenarioSeed = {
                givenTwoValidLoadoutsExist()
                givenRepositoryDefaultLoadoutIsSet("beta")
                deleteWorkspaceFile("${Constants.LOADOUTS_DIR}/beta.json")
                seedLoadout(name = "gamma", description = "Gamma loadout")
            }

            action("loadout init is run in shared mode") {
                val execution by memoizedAction("init", seed = repositoryDefaultIsStale)

                then("it clears the dangling repository default loadout") {
                    execution.scenario.shouldHaveRepositoryDefaultLoadoutName(null)
                }

                then("it prints guidance for choosing a default loadout") {
                    execution.result.shouldContainInStdout("loadout config --default-loadout <name>")
                }
            }
        }

        given("no loadout exists and the repository settings are unreadable") {
            val repositorySettingsAreUnreadable: ScenarioSeed = {
                givenRepositorySettingsAreUnreadable()
            }

            action("loadout init is run in shared mode") {
                val execution by memoizedAction("init", seed = repositorySettingsAreUnreadable)

                then("it leaves the repository settings unchanged") {
                    execution.scenario.readWorkspaceFile(repositorySettingsPath) shouldBe unreadableRepositorySettings
                }

                then("it activates the default loadout") {
                    execution.scenario.shouldHaveActiveLoadoutName("default")
                }
            }
        }

        mapOf(
            "the invalid fragments home guides/" to RepositorySettings(fragmentsHome = "guides/"),
            "the invalid trusted host 169.254.169.254" to
                RepositorySettings(trustedFragmentSourceHosts = listOf("169.254.169.254")),
        ).forEach { (invalidValue, settings) ->
            given("one loadout exists and the repository settings contain $invalidValue and no default loadout") {
                val settingsAreInvalid: ScenarioSeed = {
                    givenValidLoadout()
                    writeRepositorySettings(settings)
                }

                action("loadout init is run in shared mode") {
                    val execution by memoizedCapturedExecution(
                        seed = settingsAreInvalid,
                        capture = { requireWorkspaceFile(repositorySettingsPath) },
                    ) { _ -> runCommand("init") }

                    then("it leaves the repository settings unchanged") {
                        execution.scenario.readWorkspaceFile(repositorySettingsPath) shouldBe execution.captured
                    }

                    then("it says that it set no default and how to continue") {
                        execution.result.shouldContainInStderr(
                            "Left .loadout.json unchanged and set no repository default loadout. " +
                                "Fix the file and run 'loadout init' again.\n"
                        )
                    }

                    then("it does not report success") {
                        execution.result.stdout.shouldNotContain("Loadout initialized successfully!")
                    }
                }
            }
        }

        given("a loadout definition is saved as default.JSON") {
            val definitionPath = "${Constants.LOADOUTS_DIR}/default.JSON"
            val definitionContent = """{"name":"default","description":"Hand-written"}"""
            val definitionHasUppercaseExtension: ScenarioSeed = {
                writeWorkspaceFile(definitionPath, definitionContent)
            }

            action("loadout init is run in shared mode") {
                val execution by memoizedAction("init", seed = definitionHasUppercaseExtension)

                then("it leaves that definition unchanged") {
                    execution.scenario.readWorkspaceFile(definitionPath) shouldBe definitionContent
                }
            }
        }

        given("the repository settings file is read-only") {
            val repositorySettingsCannotBeSaved: ScenarioSeed = {
                givenRepositorySettingsAreReadOnly()
            }

            action("loadout init is run in shared mode") {
                val execution by memoizedAction("init", seed = repositorySettingsCannotBeSaved)

                then("it reports the loadout it created") {
                    execution.result.shouldContainInStdout("Created empty 'default' loadout")
                }

                then("it reports that it could not set the repository default loadout") {
                    execution.result.shouldContainInStderr(
                        "Could not set the repository default loadout, so no output files were generated: "
                    )
                }

                then("it generates no output files") {
                    execution.scenario.shouldNotHaveGeneratedFiles()
                }

                then("it suggests repeating the command") {
                    execution.result.shouldContainInStderr("To try again, run:\n  loadout init\n")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }
        }

        given("an isolated git repository") {
            val isolatedGitRepository: ScenarioSeed = {
                givenGitRepositoryExists()
            }

            action("loadout init is run in shared mode") {
                val execution by memoizedAction("init", seed = isolatedGitRepository)

                then("it installs tracked post-checkout and post-merge hook scripts") {
                    execution.scenario.readWorkspaceFile(postCheckoutHookPath).shouldNotBeNull()
                    execution.scenario.readWorkspaceFile(postMergeHookPath).shouldNotBeNull()
                }

                then("it marks the installed hook scripts executable") {
                    execution.scenario.shouldHaveExecutableWorkspaceFile(postCheckoutHookPath)
                    execution.scenario.shouldHaveExecutableWorkspaceFile(postMergeHookPath)
                }

                then("it keeps git using its default hooks directory") {
                    execution.scenario.shouldHaveGitLocalConfig("core.hooksPath", null)
                }

                then("it seeds the repo default loadout as default") {
                    execution.scenario.shouldHaveRepositoryDefaultLoadoutName("default")
                }

                then("it leaves the tracked hooks visible to git status") {
                    execution.scenario.shouldBeVisibleToGitStatus(postCheckoutHookPath)
                }
            }

            given("a committed directory shaped like a bare repository") {
                val committedBareRepository: ScenarioSeed =
                    isolatedGitRepository.andThen { givenCommittedBareRepositoryClaimsTheFilesystem() }

                action("loadout init is run in that directory") {
                    val execution by memoizedCapturedExecution(
                        seed = committedBareRepository,
                        capture = { listWorkspaceEntries() },
                    ) { _ ->
                        runCommand("init", workingDirectory = workspacePath(COMMITTED_BARE_REPOSITORY_PATH))
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }

                    then("it writes no files") {
                        execution.scenario.listWorkspaceEntries() shouldBe execution.captured
                    }
                }
            }

            given("shared init has already installed the tracked hooks") {
                val sharedInitHasAlreadyInstalledTrackedHooks: ScenarioSeed =
                    isolatedGitRepository.andThen {
                        runCommand("init")
                    }

                action("loadout init is run in shared mode again") {
                    val execution by memoizedCapturedExecution(
                        seed = sharedInitHasAlreadyInstalledTrackedHooks,
                        capture = {
                            HookFileContentsCapture(
                                postCheckoutHookContent = requireWorkspaceFile(postCheckoutHookPath),
                                postMergeHookContent = requireWorkspaceFile(postMergeHookPath),
                            )
                        },
                    ) { _ ->
                        runCommand("init")
                    }

                    then("it keeps the post-checkout hook content stable") {
                        execution.scenario.readWorkspaceFile(postCheckoutHookPath) shouldBe
                            execution.captured.postCheckoutHookContent
                    }

                    then("it keeps the post-merge hook content stable") {
                        execution.scenario.readWorkspaceFile(postMergeHookPath) shouldBe
                            execution.captured.postMergeHookContent
                    }

                    then("it keeps git using its default hooks directory") {
                        execution.scenario.shouldHaveGitLocalConfig("core.hooksPath", null)
                    }
                }
            }

            given("a hand-written CLAUDE.md exists") {
                val handWrittenClaudeFile: ScenarioSeed =
                    isolatedGitRepository.andThen {
                        givenHandWrittenAgentFileExists()
                    }

                action("loadout init is run in shared mode") {
                    val execution by memoizedCapturedExecution(
                        seed = handWrittenClaudeFile,
                        capture = { readGitExcludeFile() },
                    ) { _ ->
                        runCommand("init")
                    }

                    then("it suggests repeating init with --adopt CLAUDE.md") {
                        execution.result.shouldContainInStderr("  loadout init --adopt CLAUDE.md\n")
                    }

                    then("it leaves only CLAUDE.md in the workspace") {
                        execution.scenario.listWorkspaceEntries().shouldContainExactly("./$claudeFilePath")
                    }

                    then("it leaves the git exclude file unchanged") {
                        execution.scenario.readGitExcludeFile() shouldBe execution.captured
                    }

                    then("it does not report a created loadout") {
                        execution.result.stdout shouldBe ""
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                given("the conflict then blocked loadout init in shared mode") {
                    val sharedInitWasBlocked: ScenarioSeed =
                        handWrittenClaudeFile.andThen {
                            givenConflictBlocked("init")
                        }

                    action("loadout init is run with --adopt CLAUDE.md") {
                        val execution by memoizedAction("init", "--adopt", claudeFilePath, seed = sharedInitWasBlocked)

                        then("it creates the default loadout") {
                            execution.scenario.readLoadout("default").shouldNotBeNull()
                        }

                        then("it sets the repository default loadout") {
                            execution.scenario.shouldHaveRepositoryDefaultLoadoutName("default")
                        }

                        then("it activates the default loadout") {
                            execution.scenario.shouldHaveActiveLoadoutName("default")
                        }

                        then("it records the content it wrote to CLAUDE.md") {
                            execution.scenario.shouldHaveRecordedCurrentContentOf(claudeFilePath)
                        }

                        then("it installs the hook scripts") {
                            execution.scenario.readWorkspaceFile(postCheckoutHookPath).shouldNotBeNull()
                        }

                        then("it exits with result 0") {
                            execution.result.shouldHaveExitCode(0)
                        }
                    }
                }

                action("loadout init is run in local mode") {
                    val execution by memoizedAction("init", "--mode", "local", seed = handWrittenClaudeFile)

                    then("it suggests repeating init in local mode with --adopt CLAUDE.md") {
                        execution.result.shouldContainInStderr("  loadout init --mode local --adopt CLAUDE.md\n")
                    }
                }

                given("the conflict then blocked loadout init in local mode") {
                    val localInitWasBlocked: ScenarioSeed =
                        handWrittenClaudeFile.andThen {
                            givenConflictBlocked("init", "--mode", "local")
                        }

                    action("loadout init is run in local mode with --adopt CLAUDE.md") {
                        val execution by memoizedAction(
                            "init",
                            "--mode",
                            "local",
                            "--adopt",
                            claudeFilePath,
                            seed = localInitWasBlocked,
                        )

                        then("it activates the default loadout") {
                            execution.scenario.shouldHaveActiveLoadoutName("default")
                        }

                        then("it creates no repository settings") {
                            execution.scenario.readRepositorySettings().shouldBeNull()
                        }
                    }
                }

                given("a file occupies the .githooks path") {
                    val hooksPathIsAFile: ScenarioSeed =
                        handWrittenClaudeFile.andThen {
                            writeWorkspaceFile(Constants.HOOKS_DIR, "not a directory\n")
                        }

                    action("loadout init is run with --adopt CLAUDE.md") {
                        val execution by memoizedAction("init", "--adopt", claudeFilePath, seed = hooksPathIsAFile)

                        then("it reports where it backed up CLAUDE.md") {
                            execution.result.shouldContainInStderr(
                                "Warning: Backed up CLAUDE.md to " +
                                    "${execution.scenario.requireBackupPath(claudeFilePath)}; "
                            )
                        }

                        then("it lists CLAUDE.md as generated") {
                            execution.result.shouldContainInStdout("  • CLAUDE.md\n")
                        }

                        then("it reports the hook failure") {
                            execution.result.shouldContainInStderr(
                                "Could not set up the Git hooks: Failed to create directory: .githooks\n"
                            )
                        }

                        then("it does not report success") {
                            execution.result.stdout.shouldNotContain("Loadout initialized successfully!")
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }
                    }
                }

                given("a file occupies the .loadout-backups path") {
                    val backupsPathIsAFile: ScenarioSeed =
                        handWrittenClaudeFile.andThen {
                            writeWorkspaceFile(Constants.BACKUPS_DIR, "not a directory\n")
                        }

                    action("loadout init is run with --adopt CLAUDE.md") {
                        val execution by memoizedAction("init", "--adopt", claudeFilePath, seed = backupsPathIsAFile)

                        then("it reports the loadout it created") {
                            execution.result.shouldContainInStdout("Created empty 'default' loadout")
                        }

                        then("it reports the repository default loadout it set") {
                            execution.result.shouldContainInStdout("Set the repository default loadout to 'default'")
                        }

                        then("it reports that it could not back up CLAUDE.md") {
                            execution.result.shouldContainInStderr(
                                "Could not back up CLAUDE.md, so no output files were changed: "
                            )
                        }

                        then("it suggests repeating the command") {
                            execution.result.shouldContainInStderr(
                                "To try again, run:\n  loadout init --adopt CLAUDE.md\n"
                            )
                        }

                        then("it registers no hooks") {
                            execution.scenario.shouldListNoLoadoutGitHook("post-checkout")
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }
                    }

                    given("that command failed and then the .loadout-backups path was freed") {
                        val backupsPathIsFree: ScenarioSeed =
                            backupsPathIsAFile.andThen {
                                givenInitCouldNotBackUp(claudeFilePath, "init", "--adopt", claudeFilePath)
                                deleteWorkspaceFile(Constants.BACKUPS_DIR)
                            }

                        action("loadout init is run with --adopt CLAUDE.md again") {
                            val execution by memoizedAction("init", "--adopt", claudeFilePath, seed = backupsPathIsFree)

                            then("it activates the default loadout") {
                                execution.scenario.shouldHaveActiveLoadoutName("default")
                            }

                            then("git lists the post-checkout hook as registered in this clone") {
                                execution.scenario.shouldListLocalGitHook(
                                    "post-checkout",
                                    POST_CHECKOUT_REGISTRATION_NAME
                                )
                            }

                            then("it exits with result 0") {
                                execution.result.shouldHaveExitCode(0)
                            }
                        }
                    }

                    action("loadout init is run in local mode with --adopt CLAUDE.md") {
                        val execution by memoizedAction(
                            "init",
                            "--mode",
                            "local",
                            "--adopt",
                            claudeFilePath,
                            seed = backupsPathIsAFile,
                        )

                        then("it suggests repeating the command in local mode") {
                            execution.result.shouldContainInStderr(
                                "To try again, run:\n  loadout init --mode local --adopt CLAUDE.md\n"
                            )
                        }
                    }
                }
            }

            given("CLAUDE.md is a symbolic link") {
                val claudeFileIsSymbolicLink: ScenarioSeed =
                    isolatedGitRepository.andThen {
                        val target = givenFileExistsOutsideWorkspace("outside/notes.md", handWrittenAgentGuidance)
                        givenSymbolicLinkExists(claudeFilePath, target)
                    }

                action("loadout init is run in shared mode") {
                    val execution by memoizedAction("init", seed = claudeFileIsSymbolicLink)

                    then("it reports the conflict with the link") {
                        execution.result.shouldContainInStderr("CLAUDE.md: it is a symbolic link")
                    }

                    then("it creates no loadout") {
                        execution.scenario.pathExists(Constants.LOADOUTS_DIR) shouldBe false
                    }

                    then("it does not set a repository default loadout") {
                        execution.scenario.shouldHaveRepositoryDefaultLoadoutName(null)
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("one existing loadout already exists before init") {
                val oneExistingLoadoutAlreadyExistsBeforeInit: ScenarioSeed =
                    isolatedGitRepository.andThen {
                        givenExistingLoadoutsAlreadyExistBeforeInit()
                    }

                action("loadout init is run in shared mode") {
                    val execution by memoizedAction(
                        "init",
                        seed = oneExistingLoadoutAlreadyExistsBeforeInit
                    )

                    then("it uses the existing loadout as the repo default") {
                        execution.scenario.shouldHaveRepositoryDefaultLoadoutName("existing")
                    }
                }

                given("a file occupies the .githooks path") {
                    val hooksPathIsAFile: ScenarioSeed =
                        oneExistingLoadoutAlreadyExistsBeforeInit.andThen {
                            writeWorkspaceFile(Constants.HOOKS_DIR, "not a directory\n")
                        }

                    action("loadout init is run in shared mode") {
                        val execution by memoizedAction("init", seed = hooksPathIsAFile)

                        then("it reports the repository default loadout it set") {
                            execution.result.shouldContainInStdout("Set the repository default loadout to 'existing'")
                        }

                        then("it reports the hook failure") {
                            execution.result.shouldContainInStderr(
                                "Could not set up the Git hooks: Failed to create directory: .githooks\n"
                            )
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }
                    }
                }
            }

            given("multiple existing loadouts already exist before init") {
                val multipleExistingLoadoutsAlreadyExistBeforeInit: ScenarioSeed =
                    isolatedGitRepository.andThen {
                        givenTwoValidLoadoutsExist()
                    }

                given("a hand-written CLAUDE.md exists") {
                    val handWrittenClaudeFile: ScenarioSeed =
                        multipleExistingLoadoutsAlreadyExistBeforeInit.andThen {
                            givenHandWrittenAgentFileExists()
                        }

                    action("loadout init is run with --adopt CLAUDE.md") {
                        val execution by memoizedCapturedExecution(
                            seed = handWrittenClaudeFile,
                            capture = { readGitExcludeFile() },
                        ) { _ ->
                            runCommand("init", "--adopt", claudeFilePath)
                        }

                        then("it leaves the git exclude file unchanged") {
                            execution.scenario.readGitExcludeFile() shouldBe execution.captured
                        }

                        then("it writes no hook launchers") {
                            execution.scenario.shouldHaveNoHookLaunchers()
                        }

                        then("it registers no post-checkout hook") {
                            execution.scenario.shouldListNoLoadoutGitHook("post-checkout")
                        }

                        then("it leaves CLAUDE.md unchanged") {
                            execution.scenario.readWorkspaceFile(claudeFilePath) shouldBe handWrittenAgentGuidance
                        }
                    }
                }

                action("loadout init is run in shared mode") {
                    val execution by memoizedAction(
                        "init",
                        seed = multipleExistingLoadoutsAlreadyExistBeforeInit
                    )

                    then("it leaves the repo default unset") {
                        execution.scenario.shouldHaveRepositoryDefaultLoadoutName(null)
                    }

                    then("it prints follow-up guidance for choosing a repo default loadout") {
                        execution.result.stdout.shouldContain("loadout config --default-loadout <name>")
                    }
                }

                given("a file occupies the .githooks path") {
                    val hooksPathIsAFile: ScenarioSeed =
                        multipleExistingLoadoutsAlreadyExistBeforeInit.andThen {
                            writeWorkspaceFile(Constants.HOOKS_DIR, "not a directory\n")
                        }

                    action("loadout init is run in shared mode") {
                        val execution by memoizedAction("init", seed = hooksPathIsAFile)

                        then("it reports the hook failure") {
                            execution.result.shouldContainInStderr(
                                "Could not set up the Git hooks: Failed to create directory: .githooks\n"
                            )
                        }

                        then("it still says that no loadout is active") {
                            execution.result.shouldContainInStdout(
                                "No loadout is active, so no output files were generated."
                            )
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }
                    }
                }
            }
        }

        given("a fresh clone of an initialized repository whose default loadout has a fragment") {
            val freshClone: ScenarioSeed = {
                givenUninitializedGitRepository()
                givenValidLoadout(name = "team")
                givenRepositoryDefaultLoadoutIsSet("team")
                givenRepoInitializedInSharedMode(expectedLoadoutName = "team")
                commitAllFiles("initialize loadout")
                givenRepositoryWasCloned()
            }

            action("loadout init is run in the clone") {
                val execution by memoizedExecution(seed = freshClone) {
                    runCommand("init", workingDirectory = freshClonePath())
                }

                then("it generates the output files from the repository default loadout") {
                    bodyAfterGuidance(
                        execution.scenario
                            .readGeneratedFileFromDirectory(execution.scenario.freshClonePath(), claudeFilePath)
                            .orEmpty()
                    ) shouldBe firstFragmentContent
                }

                then("it activates the repository default loadout") {
                    val localState = execution.scenario.readLocalLoadoutState(execution.scenario.freshClonePath())
                    localState.activeLoadoutName shouldBe "team"
                }

                then("git lists the post-checkout hook as registered in the clone") {
                    execution.scenario.shouldListLocalGitHook(
                        event = "post-checkout",
                        registrationName = POST_CHECKOUT_REGISTRATION_NAME,
                        workingDirectory = execution.scenario.freshClonePath(),
                    )
                }

                then("it leaves no file untracked in the clone") {
                    execution.scenario.shouldHaveNoUntrackedFilesInGitStatus(
                        workingDirectory = execution.scenario.freshClonePath()
                    )
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }
            }
        }

        given("a directory below the root of a git repository") {
            val nestedWorkspace: ScenarioSeed = {
                givenUninitializedGitRepository()
                createWorkspaceDirectory(NESTED_WORKSPACE_PATH)
            }

            action("loadout init is run in the nested directory") {
                val execution by memoizedExecution(seed = nestedWorkspace) {
                    runCommand("init", workingDirectory = workspacePath(NESTED_WORKSPACE_PATH))
                }

                then("it reports that it skipped the git ignore rules") {
                    execution.result.shouldContainInStdout(
                        "Skipped Git ignore rules: $NESTED_WORKSPACE_PATH is not the root of its Git repository"
                    )
                }

                then("it installs no hook scripts") {
                    execution.scenario.readWorkspaceFile("$NESTED_WORKSPACE_PATH/$postCheckoutHookPath").shouldBeNull()
                }

                then("it registers no hook in the parent repository") {
                    execution.scenario.shouldListNoLoadoutGitHook("post-checkout")
                }

                then("it reports that it skipped the git hooks") {
                    execution.result.shouldContainInStdout(
                        "Skipped Git hooks: $NESTED_WORKSPACE_PATH is not the root of its Git repository"
                    )
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }
            }

            action("loadout init is run in local mode in the nested directory") {
                val execution by memoizedExecution(seed = nestedWorkspace) {
                    runCommand("init", "--mode", "local", workingDirectory = workspacePath(NESTED_WORKSPACE_PATH))
                }

                then("it says that git shows the Loadout files") {
                    execution.result.shouldContainInStdout(
                        "  Git shows the Loadout files in this directory unless you add your own ignore rules.\n"
                    )
                }

                then("it does not claim that the loadout configuration is hidden from the team") {
                    execution.result.stdout.shouldNotContain("Note: In local mode")
                }
            }

            given("CLAUDE.md was committed in the nested directory") {
                val nestedClaudeFileWasCommitted: ScenarioSeed =
                    nestedWorkspace.andThen {
                        givenHandWrittenAgentFileExists(nestedAgentFilePath)
                        givenOutputFilesWereCommitted(nestedAgentFilePath)
                    }

                action("loadout init is run in the nested directory") {
                    val execution by memoizedExecution(seed = nestedClaudeFileWasCommitted) {
                        runCommand("init", workingDirectory = workspacePath(NESTED_WORKSPACE_PATH))
                    }

                    then("it leaves the committed CLAUDE.md unchanged") {
                        execution.scenario.readWorkspaceFile(nestedAgentFilePath) shouldBe handWrittenAgentGuidance
                    }
                }
            }
        }
    }
})
