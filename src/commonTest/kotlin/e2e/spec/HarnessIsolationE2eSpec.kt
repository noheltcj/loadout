@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import cli.di.provideFileRepositories
import data.git.GitCommandResult
import e2e.platform.currentWorkingDirectory
import e2e.platform.environmentOverlay
import e2e.platform.readEnvironmentVariable
import e2e.platform.withWorkingDirectoryAndEnvironment
import e2e.support.CommandResult
import e2e.support.E2eBehaviorSuite
import e2e.support.E2eScenario
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.givenDirectoryIsReadOnly
import e2e.support.givenGitCannotRun
import e2e.support.givenGitCommandFails
import e2e.support.givenGitDoesNotSupportNamedHooks
import e2e.support.givenGitRepositoryExists
import e2e.support.givenGlobalGitConfig
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveExitCode
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.maps.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import io.kotest.matchers.types.shouldBeInstanceOf

class HarnessIsolationE2eSpec : E2eBehaviorSuite({
    context("e2e harness isolation spec") {
        given("an isolated temp workspace") {
            action("the dedicated loadout helper executable is invoked directly") {
                val execution by memoizedExecution {
                    runExternalCommand(loadoutHelperExecutablePath(), "--help")
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }

                then("it behaves like the loadout cli entrypoint") {
                    execution.result.shouldContainInStdout("Composable, shareable .md system prompts")
                }
            }

            action("the helper executable path is resolved without an explicit override") {
                val execution by memoizedExecution {
                    val resolvedHelperPath =
                        withWorkingDirectoryAndEnvironment(
                            workingDirectory = workspaceRoot,
                            environment =
                            environmentOverlay {
                                unset(LOADOUT_E2E_HELPER_PATH_ENVIRONMENT_VARIABLE)
                            },
                        ) {
                            loadoutHelperExecutablePath()
                        }

                    CommandResult(
                        stdout = resolvedHelperPath,
                        stderr = "",
                        output = resolvedHelperPath,
                        exitCode = 0,
                    )
                }

                then("it falls back to the checked-in helper script for the current host") {
                    execution.result.stdout.normalizeTempPath() shouldBe
                        "${currentWorkingDirectory()}/scripts/e2e/${defaultHelperFileName()}".normalizeTempPath()
                }
            }

            action("an external process inherits conflicting host XDG variables") {
                val execution by memoizedExecution {
                    val poisonedEnvironment =
                        environmentOverlay {
                            "HOME" setTo "/host/home"
                            "XDG_CONFIG_HOME" setTo "/host/config"
                            "XDG_DATA_HOME" setTo "/host/data"
                            "XDG_STATE_HOME" setTo "/host/state"
                            "XDG_CACHE_HOME" setTo "/host/cache"
                        }
                    val visibleEnvironment =
                        inspectExternalEnvironment(
                            "HOME",
                            "XDG_CONFIG_HOME",
                            "XDG_DATA_HOME",
                            "XDG_STATE_HOME",
                            "XDG_CACHE_HOME",
                            environment = poisonedEnvironment
                        )

                    CommandResult(
                        stdout = visibleEnvironment.entries.joinToString("\n") { (key, value) -> "$key=$value" },
                        stderr = "",
                        output = visibleEnvironment.entries.joinToString("\n") { (key, value) -> "$key=$value" },
                        exitCode = 0,
                    )
                }

                then("it exposes only temp-rooted XDG directories to the child process") {
                    val expectedEnvironment =
                        mapOf(
                            "HOME" to execution.scenario.homeRoot,
                            "XDG_CONFIG_HOME" to execution.scenario.xdgConfigRoot,
                            "XDG_DATA_HOME" to execution.scenario.homePath(".local/share"),
                            "XDG_STATE_HOME" to execution.scenario.homePath(".local/state"),
                            "XDG_CACHE_HOME" to execution.scenario.homePath(".cache"),
                        )
                    execution.result.stdout
                        .lineSequence()
                        .filter { it.isNotBlank() }
                        .associate { line ->
                            val delimiterIndex = line.indexOf('=')
                            line.substring(0, delimiterIndex) to line.substring(delimiterIndex + 1)
                        } shouldContainExactly expectedEnvironment
                }
            }

            action("an external process inherits a LOADOUT_BIN that names an installed loadout") {
                val execution by memoizedExecution {
                    withWorkingDirectoryAndEnvironment(
                        workingDirectory = workspaceRoot,
                        environment = environmentOverlay { "LOADOUT_BIN" setTo "/host/loadout" },
                    ) {
                        runExternalCommand("sh", "-c", "printf %s \"\$LOADOUT_BIN\"")
                    }
                }

                then("it exposes the helper executable instead") {
                    execution.result.stdout shouldBe execution.scenario.loadoutHelperExecutablePath()
                }
            }

            action("an external process inherits a PATH with relative and workspace-local entries") {
                val execution by memoizedExecution {
                    val safePath = homePath("tool-bin")
                    val pathSeparator = hostPathListSeparator()
                    val poisonedPath =
                        listOf(
                            "./bin",
                            workspacePath("tool-bin"),
                            "${currentWorkingDirectory()}/tool-bin",
                            safePath,
                        ).joinToString(pathSeparator)

                    val visibleEnvironment =
                        withWorkingDirectoryAndEnvironment(
                            workingDirectory = workspaceRoot,
                            environment =
                            environmentOverlay {
                                "PATH" setTo poisonedPath
                            },
                        ) {
                            inspectExternalEnvironment("PATH")
                        }

                    CommandResult(
                        stdout = visibleEnvironment.entries.joinToString("\n") { (key, value) -> "$key=$value" },
                        stderr = "",
                        output = visibleEnvironment.entries.joinToString("\n") { (key, value) -> "$key=$value" },
                        exitCode = 0,
                    )
                }

                then("it removes relative and workspace-local PATH entries before launching the child process") {
                    execution.result.stdout.trim() shouldBe "PATH=${execution.scenario.homePath("tool-bin")}"
                }
            }

            action("an external process inherits only unsafe PATH entries") {
                val scenario by memoizedScenario()
                val failure by lazy {
                    val pathSeparator = hostPathListSeparator()
                    val poisonedPath =
                        listOf(
                            "./bin",
                            scenario.workspacePath("tool-bin"),
                            "${currentWorkingDirectory()}/tool-bin",
                        ).joinToString(pathSeparator)

                    shouldThrow<IllegalStateException> {
                        withWorkingDirectoryAndEnvironment(
                            workingDirectory = scenario.workspaceRoot,
                            environment =
                            environmentOverlay {
                                "PATH" setTo poisonedPath
                            },
                        ) {
                            scenario.inspectExternalEnvironment("PATH")
                        }
                    }
                }

                then("it fails fast instead of inheriting the host PATH") {
                    failure.message.shouldContain("PATH sanitization removed all safe entries")
                }
            }
        }

        given("an isolated git repository exists") {
            val isolatedGitRepository: ScenarioSeed = {
                givenGitRepositoryExists()
            }

            action("git repository discovery is run from a nested directory") {
                val execution by memoizedExecution(seed = isolatedGitRepository) {
                    writeWorkspaceFile("nested/.keep", "keep\n")
                    runGit("rev-parse", "--show-toplevel", workingDirectory = workspacePath("nested"))
                }

                then("it resolves the temp repo as the top-level directory") {
                    execution.result.stdout.trim().normalizeTempPath() shouldBe
                        execution.scenario.workspaceRoot.normalizeTempPath()
                }
            }

            action("git repository discovery is run with inherited git directory variables") {
                val execution by memoizedExecution(seed = isolatedGitRepository) {
                    writeWorkspaceFile("nested/.keep", "keep\n")
                    writeWorkspaceFile("foreign-repo/.keep", "keep\n")
                    initializeGitRepository(workingDirectory = workspacePath("foreign-repo"))
                    runGit(
                        "rev-parse",
                        "--show-toplevel",
                        workingDirectory = workspacePath("nested"),
                        environment =
                        environmentOverlay {
                            "GIT_DIR" setTo workspacePath("foreign-repo/.git")
                            "GIT_WORK_TREE" setTo workspacePath("foreign-repo")
                        }
                    )
                }

                then("it ignores the inherited git directory variables and stays inside the temp repo") {
                    execution.result.stdout.trim().normalizeTempPath() shouldBe
                        execution.scenario.workspaceRoot.normalizeTempPath()
                }
            }

            action("git worktree metadata is inspected from a temp worktree") {
                val execution by memoizedExecution(seed = isolatedGitRepository) {
                    writeWorkspaceFile("README.md", "temp repo\n")
                    commitAllFiles("initial commit")
                    runGit("worktree", "add", "-b", "feature", workspacePath("worktrees/feature"))
                        .shouldHaveExitCode(0)
                    runGit("rev-parse", "--git-common-dir", workingDirectory = workspacePath("worktrees/feature"))
                }

                then("it resolves the git common dir inside the temp repository") {
                    execution.result.stdout.trim().normalizeTempPath() shouldStartWith
                        execution.scenario.workspaceRoot.normalizeTempPath()
                }
            }

            given("an untracked file") {
                val untrackedFile = isolatedGitRepository.andThen { writeWorkspaceFile("README.md", "temp repo\n") }

                action("the scenario stages the file while the host environment selects another git index") {
                    val execution by memoizedExecution(seed = untrackedFile) {
                        withWorkingDirectoryAndEnvironment(
                            workingDirectory = workspaceRoot,
                            environment = environmentOverlay { "GIT_INDEX_FILE" setTo homePath("host.index") },
                        ) {
                            runGit("add", "-A")
                        }
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }

                    then("it leaves the index of the host alone") {
                        execution.scenario.pathExists(execution.scenario.homePath("host.index")) shouldBe false
                    }
                }
            }

            action("loadout reads a setting that the host environment injects") {
                val scenario by memoizedScenario(seed = isolatedGitRepository)
                val result by lazy {
                    withWorkingDirectoryAndEnvironment(
                        workingDirectory = scenario.workspaceRoot,
                        environment =
                        environmentOverlay {
                            "GIT_CONFIG_COUNT" setTo "1"
                            "GIT_CONFIG_KEY_0" setTo "core.hooksPath"
                            "GIT_CONFIG_VALUE_0" setTo "host-hooks"
                        },
                    ) {
                        scenario.runGitAsLoadout("config", "--get", "core.hooksPath")
                    }
                }

                then("it finds no value") {
                    result shouldBe GitCommandResult.Exited(status = 1, standardOutput = "", standardError = "")
                }
            }

            given("git cannot run") {
                val gitCannotRun = isolatedGitRepository.andThen { givenGitCannotRun() }

                action("loadout starts git") {
                    val scenario by memoizedScenario(seed = gitCannotRun)
                    val result by lazy { scenario.runGitAsLoadout("--version") }

                    then("git does not start") {
                        result.shouldBeInstanceOf<GitCommandResult.NotStarted>()
                    }
                }

                action("the scenario itself runs git") {
                    val execution by memoizedExecution(seed = gitCannotRun) { runGit("status") }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }
            }

            given("git ls-files fails") {
                val gitListFilesFails = isolatedGitRepository.andThen { givenGitCommandFails("ls-files") }

                action("loadout runs git ls-files") {
                    val scenario by memoizedScenario(seed = gitListFilesFails)
                    val result by lazy { scenario.runGitAsLoadout("ls-files", "--cached") }

                    then("it fails with the status and message of a fatal git error") {
                        result shouldBe
                            GitCommandResult.Exited(
                                status = 128,
                                standardOutput = "",
                                standardError = "fatal: ls-files failed\n",
                            )
                    }
                }

                action("loadout runs another git command") {
                    val scenario by memoizedScenario(seed = gitListFilesFails)
                    val result by lazy { scenario.runGitAsLoadout("rev-parse", "--git-dir") }

                    then("the real git answers") {
                        result shouldBe
                            GitCommandResult.Exited(status = 0, standardOutput = ".git\n", standardError = "")
                    }
                }

                given("git check-ignore fails too") {
                    val gitCheckIgnoreFailsToo = gitListFilesFails.andThen { givenGitCommandFails("check-ignore") }

                    action("loadout runs git ls-files") {
                        val scenario by memoizedScenario(seed = gitCheckIgnoreFailsToo)
                        val result by lazy { scenario.runGitAsLoadout("ls-files", "--cached") }

                        then("it still fails with the status and message of a fatal git error") {
                            result shouldBe
                                GitCommandResult.Exited(
                                    status = 128,
                                    standardOutput = "",
                                    standardError = "fatal: ls-files failed\n",
                                )
                        }
                    }

                    action("loadout runs git check-ignore") {
                        val scenario by memoizedScenario(seed = gitCheckIgnoreFailsToo)
                        val result by lazy { scenario.runGitAsLoadout("check-ignore", "AGENTS.md") }

                        then("it fails with the status and message of a fatal git error") {
                            result shouldBe
                                GitCommandResult.Exited(
                                    status = 128,
                                    standardOutput = "",
                                    standardError = "fatal: check-ignore failed\n",
                                )
                        }
                    }
                }
            }

            given("git does not support named hooks") {
                val gitWithoutNamedHooks = isolatedGitRepository.andThen { givenGitDoesNotSupportNamedHooks() }

                action("loadout lists the hooks of an event") {
                    val scenario by memoizedScenario(seed = gitWithoutNamedHooks)
                    val result by lazy { scenario.runGitAsLoadout("hook", "list", "post-checkout") }

                    then("it fails the way an older git does") {
                        result shouldBe
                            GitCommandResult.Exited(
                                status = 129,
                                standardOutput = "",
                                standardError = "error: unknown subcommand: `list'\n",
                            )
                    }
                }
            }

            given("a global git config") {
                val globalGitConfig =
                    isolatedGitRepository.andThen { givenGlobalGitConfig("[core]\n\thooksPath = shared-hooks\n") }

                action("loadout reads a setting from it") {
                    val scenario by memoizedScenario(seed = globalGitConfig)
                    val result by lazy { scenario.runGitAsLoadout("config", "--global", "core.hooksPath") }

                    then("it finds the configured value") {
                        result shouldBe
                            GitCommandResult.Exited(status = 0, standardOutput = "shared-hooks\n", standardError = "")
                    }
                }

                action("the scenario itself reads the setting") {
                    val execution by memoizedExecution(seed = globalGitConfig) {
                        runGit("config", "--global", "core.hooksPath")
                    }

                    then("it finds the same value") {
                        execution.result.stdout shouldBe "shared-hooks\n"
                    }
                }
            }
        }

        given("a git config file that the scenario does not use") {
            val unusedGitConfigFile: ScenarioSeed = {
                writeHomeFile("host.gitconfig", "[core]\n\thooksPath = host-hooks\n")
            }

            action("loadout reads a setting from it while the host environment selects it as the global git config") {
                val scenario by memoizedScenario(seed = unusedGitConfigFile)
                val result by lazy {
                    withWorkingDirectoryAndEnvironment(
                        workingDirectory = scenario.workspaceRoot,
                        environment =
                        environmentOverlay {
                            "GIT_CONFIG_GLOBAL" setTo scenario.homePath("host.gitconfig")
                        },
                    ) {
                        scenario.runGitAsLoadout("config", "--get", "core.hooksPath")
                    }
                }

                then("it finds no value") {
                    result shouldBe GitCommandResult.Exited(status = 1, standardOutput = "", standardError = "")
                }
            }
        }

        given("a read-only directory that contains a file") {
            val readOnlyDirectory: ScenarioSeed = {
                writeWorkspaceFile("docs/AGENTS.md", "guidance\n")
                givenDirectoryIsReadOnly("docs")
            }

            action("the file is deleted") {
                val execution by memoizedExecution(seed = readOnlyDirectory) {
                    runExternalCommand("rm", "-f", "docs/AGENTS.md")
                }

                then("the file is still there") {
                    execution.scenario.readWorkspaceFile("docs/AGENTS.md") shouldBe "guidance\n"
                }
            }

            action("the scenario is closed") {
                val workspaceStillExists by lazy {
                    val scenario = E2eScenario.create().apply(readOnlyDirectory)
                    scenario.close()
                    provideFileRepositories().query.fileExists(scenario.workspaceRoot)
                }

                then("its workspace is deleted") {
                    workspaceStillExists shouldBe false
                }
            }
        }
    }
})

private const val LOADOUT_E2E_HELPER_PATH_ENVIRONMENT_VARIABLE = "LOADOUT_E2E_HELPER_PATH"

private fun hostPathListSeparator(): String = if ((readEnvironmentVariable("PATH") ?: "").contains(';')) ";" else ":"

private fun defaultHelperFileName(): String =
    if (hostPathListSeparator() == ";") "loadout-e2e-helper.cmd" else "loadout-e2e-helper.sh"

private fun String.normalizeTempPath(): String = removePrefix("/private")
