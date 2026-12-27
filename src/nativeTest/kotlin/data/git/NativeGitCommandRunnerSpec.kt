@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package data.git

import data.repository.NativeFileRepository
import e2e.platform.EnvironmentOverlay
import e2e.platform.createTemporaryDirectory
import e2e.platform.deleteRecursively
import e2e.platform.environmentOverlay
import e2e.platform.readEnvironmentVariable
import e2e.platform.setExecutable
import e2e.platform.withWorkingDirectoryAndEnvironment
import e2e.support.action
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotBeBlank
import io.kotest.matchers.types.shouldBeInstanceOf

private const val LARGE_OUTPUT_BYTES = 3_000_000
private const val INHERITED_VALUE = "inherited-from-parent"

private val removedVariables =
    listOf(
        "GIT_DIR",
        "GIT_WORK_TREE",
        "GIT_COMMON_DIR",
        "GIT_INDEX_FILE",
        "GIT_PREFIX",
        "GIT_NAMESPACE",
        "GIT_LITERAL_PATHSPECS",
        "GIT_GLOB_PATHSPECS",
        "GIT_NOGLOB_PATHSPECS",
        "GIT_ICASE_PATHSPECS",
    )

class NativeGitCommandRunnerSpec : BehaviorSpec({
    val runner = NativeGitCommandRunner()
    val directory = createTemporaryDirectory("loadout-git-runner")
    val emptyDirectory = createTemporaryDirectory("loadout-git-runner-empty")
    val environmentPrintingGitDirectory = createTemporaryDirectory("loadout-git-runner-environment")
    val isolatedGit =
        environmentOverlay {
            "HOME" setTo emptyDirectory
            "GIT_CONFIG_GLOBAL" setTo "/dev/null"
            "GIT_CONFIG_NOSYSTEM" setTo "true"
        }

    afterSpec {
        deleteRecursively(directory)
        deleteRecursively(emptyDirectory)
        deleteRecursively(environmentPrintingGitDirectory)
    }

    fun runGit(
        vararg arguments: String,
        workingDirectory: String = directory,
        environment: EnvironmentOverlay = isolatedGit,
    ): GitCommandResult =
        withWorkingDirectoryAndEnvironment(emptyDirectory, environment) {
            runner.run(arguments.toList(), workingDirectory)
        }

    fun runShellThroughGit(script: String): GitCommandResult = runGit("-c", "alias.script=!$script", "script")

    context("native git command runner spec") {
        given("a git command that writes to both streams and exits with status 3") {
            val script = "echo written to output; echo written to errors >&2; exit 3"

            action("the command is run") {
                val result = runShellThroughGit(script).shouldBeInstanceOf<GitCommandResult.Exited>()

                then("it returns the standard output") {
                    result.standardOutput shouldBe "written to output\n"
                }

                then("it returns the standard error separately") {
                    result.standardError shouldBe "written to errors\n"
                }

                then("it returns the exit status") {
                    result.status shouldBe 3
                }
            }
        }

        given("a git command that is killed by signal 9") {
            val script = "kill -9 \$PPID"

            action("the command is run") {
                val result = runShellThroughGit(script).shouldBeInstanceOf<GitCommandResult.Exited>()

                then("it returns 128 plus the signal as the exit status") {
                    result.status shouldBe 137
                }
            }
        }

        given("a git command that fills both streams beyond their pipe capacity") {
            val writeLargeOutput = "head -c $LARGE_OUTPUT_BYTES /dev/zero"

            action("the command is run") {
                val result =
                    runShellThroughGit("$writeLargeOutput >&2; $writeLargeOutput")
                        .shouldBeInstanceOf<GitCommandResult.Exited>()

                then("it returns the whole standard output") {
                    result.standardOutput.length shouldBe LARGE_OUTPUT_BYTES
                }

                then("it returns the whole standard error") {
                    result.standardError.length shouldBe LARGE_OUTPUT_BYTES
                }
            }
        }

        given("a git command with an argument that contains shell syntax") {
            val argument = "a b;\"c\" 'd' \$HOME \\"

            action("the command is run") {
                val result =
                    runGit("rev-parse", "--sq-quote", argument).shouldBeInstanceOf<GitCommandResult.Exited>()

                then("it passes the argument to git unchanged") {
                    result.standardOutput shouldBe " 'a b;\"c\" '\\''d'\\'' \$HOME \\'\n"
                }
            }
        }

        given("a git repository outside the parent's working directory") {
            val repositoryDirectory = "$directory/repository"
            runGit("init", "--quiet", repositoryDirectory)

            action("git is run with the repository as the working directory") {
                val result =
                    runGit("rev-parse", "--show-toplevel", workingDirectory = repositoryDirectory)
                        .shouldBeInstanceOf<GitCommandResult.Exited>()

                then("it runs in that repository") {
                    result.standardOutput.trim().removePrefix("/private") shouldBe
                        repositoryDirectory.removePrefix("/private")
                }
            }
        }

        given("a working directory that does not exist") {
            val missingDirectory = "$directory/missing"

            action("git is run in it") {
                val result = runGit("--version", workingDirectory = missingDirectory)

                then("it reports that git did not start") {
                    result.shouldBeInstanceOf<GitCommandResult.NotStarted>()
                }
            }
        }

        given("a PATH without git") {
            val environment = isolatedGit + environmentOverlay { "PATH" setTo emptyDirectory }

            action("git is run") {
                val result = runGit("--version", environment = environment)

                then("it reports why git did not start") {
                    result.shouldBeInstanceOf<GitCommandResult.NotStarted>().reason.shouldNotBeBlank()
                }
            }
        }

        given("a parent process with variables that redirect git or change how it matches paths") {
            // Git sets GIT_PREFIX for the aliases it runs, which would hide an inherited value.
            val environmentPrintingGit = "$environmentPrintingGitDirectory/git"
            NativeFileRepository().writeFile(environmentPrintingGit, "#!/bin/sh\nexec /usr/bin/env\n")
            setExecutable(environmentPrintingGit)
            val environment =
                isolatedGit + environmentOverlay {
                    removedVariables.forEach { it setTo INHERITED_VALUE }
                    "PATH" setTo "$environmentPrintingGitDirectory:${readEnvironmentVariable("PATH")}"
                }

            action("git prints the environment it received") {
                val result = runGit(
                    "--version",
                    environment = environment
                ).shouldBeInstanceOf<GitCommandResult.Exited>()

                then("it receives none of those values") {
                    result.standardOutput.lines().filter { INHERITED_VALUE in it } shouldBe emptyList()
                }

                then("it receives the other variables of the parent") {
                    result.standardOutput.lines().filter { it.startsWith("HOME=") } shouldBe
                        listOf("HOME=$emptyDirectory")
                }
            }

            action("the parent reads its own environment after git has run") {
                val parentValues =
                    withWorkingDirectoryAndEnvironment(emptyDirectory, environment) {
                        runner.run(listOf("--version"), directory)
                        removedVariables.map(::readEnvironmentVariable)
                    }

                then("it still has every variable") {
                    parentValues shouldBe removedVariables.map { INHERITED_VALUE }
                }
            }
        }
    }
})
