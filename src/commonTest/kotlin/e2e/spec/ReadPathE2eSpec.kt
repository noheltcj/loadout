@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import e2e.support.COMMITTED_BARE_REPOSITORY_PATH
import e2e.support.CommandResult
import e2e.support.E2eBehaviorSuite
import e2e.support.E2eScenario
import e2e.support.INDEXED_GUIDE_INDEX_SECTION
import e2e.support.INDEXED_GUIDE_PATH
import e2e.support.OUTLINED_GUIDE
import e2e.support.OUTLINED_GUIDE_OUTLINE
import e2e.support.OUTLINED_GUIDE_PATH
import e2e.support.SEPARATE_GIT_DIRECTORY_PATH
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.claudeFilePath
import e2e.support.firstFragmentPath
import e2e.support.givenCommittedBareRepositoryClaimsTheFilesystem
import e2e.support.givenComposedInstructionsExist
import e2e.support.givenCurrentLoadoutFragmentWasDeleted
import e2e.support.givenDirectoryExistsOutsideWorkspace
import e2e.support.givenFileExistsOutsideWorkspace
import e2e.support.givenFileIsNotUtf8
import e2e.support.givenGitAcceptsEveryBareRepository
import e2e.support.givenGitRepositoryExists
import e2e.support.givenGitRepositoryHasSeparateGitDirectory
import e2e.support.givenIndexedGuideExists
import e2e.support.givenOutlinedGuideExists
import e2e.support.givenRepositoryNamesAnotherWorktree
import e2e.support.givenSymbolicLinkExists
import e2e.support.givenSymbolicLinkExistsOutsideWorkspace
import e2e.support.requireWorkspaceFile
import e2e.support.secondFragmentContent
import e2e.support.secondFragmentPath
import e2e.support.shouldContainInStderr
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveNoUnexpectedStderr
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain

private const val INSTRUCTION_LINK_PATH = "AGENT.md"
private const val OUTSIDE_FILE_NAME = "private.md"
private const val OUTSIDE_FILE_CONTENT = "Private payroll\n"
private const val OUTSIDE_LINK_PATH = "docs/private.md"
private const val OUTSIDE_DIRECTORY_LINK_PATH = "docs/home"
private const val OUTSIDE_REPOSITORY_REASON = "it is outside the repository\n"
private const val UNSAFE_LINK_REASON = "it leads outside the repository or to a missing file\n"
private const val NESTED_DIRECTORY = "packages/api"
private const val OUTSIDE_DIRECTORY_NAME = "records"

private val outsideEntries =
    mapOf(
        "an existing outside directory" to OUTSIDE_DIRECTORY_NAME,
        "an existing outside file" to OUTSIDE_FILE_NAME,
        "a missing outside directory" to "missing",
    )

/** Climbs from [absolutePath] to the filesystem root and back down to the guide. */
private fun E2eScenario.guidePathThrough(absolutePath: String): String =
    absolutePath + "/..".repeat(absolutePath.count { character -> character == '/' }) +
        workspacePath(OUTLINED_GUIDE_PATH)

class ReadPathE2eSpec : E2eBehaviorSuite({
    context("loadout read path spec") {
        action("loadout read is run for a missing file") {
            val execution by memoizedAction("read", "docs/missing.md")

            then("it exits with result 1") {
                execution.result.shouldHaveExitCode(1)
            }

            then("it reports that the file does not exist") {
                execution.result.shouldContainInStderr("docs/missing.md", "does not exist")
            }
        }

        val repository: ScenarioSeed = { givenGitRepositoryExists() }

        given("a current loadout with composed instructions") {
            val composedInstructions: ScenarioSeed = repository.andThen { givenComposedInstructionsExist() }

            action("loadout read is run with --section for a linked fragment") {
                val execution by memoizedAction(
                    "read",
                    secondFragmentPath,
                    "--section",
                    "Beta Fragment",
                    seed = composedInstructions,
                )

                then("it prints the requested section") {
                    execution.result.stdout shouldBe "$secondFragmentContent\n"
                }
            }

            action("loadout read is run with --lines for a generated instruction file") {
                val execution by memoizedAction("read", claudeFilePath, "--lines", "1:3", seed = composedInstructions)

                then("it prints the requested lines from disk") {
                    execution.result.stdout shouldBe execution.scenario.firstLinesOf(claudeFilePath, lineCount = 3)
                }

                then("it prints nothing to stderr") {
                    execution.result.shouldHaveNoUnexpectedStderr()
                }
            }

            given("the linked fragment changed since the last sync") {
                val changedFragment = composedInstructions.andThen {
                    writeWorkspaceFile(firstFragmentPath, "## Alpha Fragment\n\nEdited guidance\n")
                }

                action("loadout read is run with --lines for that fragment") {
                    val execution by memoizedAction("read", firstFragmentPath, "--lines", "3:3", seed = changedFragment)

                    then("it prints the edited lines") {
                        execution.result.stdout shouldBe "Edited guidance\n"
                    }

                    then("it prints nothing to stderr") {
                        execution.result.shouldHaveNoUnexpectedStderr()
                    }
                }
            }

            given("a symbolic link points to a generated instruction file") {
                val linkedInstructions = composedInstructions.andThen {
                    givenSymbolicLinkExists(linkPath = INSTRUCTION_LINK_PATH, targetPath = claudeFilePath)
                }

                action("loadout read is run with --lines for the link") {
                    val execution by memoizedAction(
                        "read",
                        INSTRUCTION_LINK_PATH,
                        "--lines",
                        "1:3",
                        seed = linkedInstructions,
                    )

                    then("it prints the requested lines") {
                        execution.result.stdout shouldBe execution.scenario.firstLinesOf(claudeFilePath, lineCount = 3)
                    }
                }
            }

            given("another linked fragment is missing") {
                val missingFragment = composedInstructions.andThen { givenCurrentLoadoutFragmentWasDeleted() }

                given("the repository has an indexed document") {
                    val indexedDocument = missingFragment.andThen { givenIndexedGuideExists() }

                    action("loadout read is run for the document") {
                        val execution by memoizedAction("read", INDEXED_GUIDE_PATH, seed = indexedDocument)

                        then("it prints exactly the Index section") {
                            execution.result.stdout shouldBe INDEXED_GUIDE_INDEX_SECTION
                        }
                    }
                }
            }
        }

        given("a Git repository without Loadout settings holding a Markdown guide") {
            val plainRepository: ScenarioSeed = repository.andThen { givenOutlinedGuideExists() }

            action("loadout read is run for the guide") {
                val execution by memoizedAction("read", OUTLINED_GUIDE_PATH, seed = plainRepository)

                then("it prints the heading outline") {
                    execution.result.stdout shouldBe OUTLINED_GUIDE_OUTLINE
                }
            }

            action("loadout read is run with the absolute path of the guide") {
                val execution by memoizedExecution(seed = plainRepository) {
                    runCommand("read", workspacePath(OUTLINED_GUIDE_PATH))
                }

                then("it prints the heading outline") {
                    execution.result.stdout shouldBe OUTLINED_GUIDE_OUTLINE
                }
            }

            action("loadout read is run for a file inside the git directory") {
                val execution by memoizedAction("read", ".git/config", "--lines", "1:1", seed = plainRepository)

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }

                then("it reports that the file is inside the Git directory") {
                    execution.result.shouldContainInStderr("inside the Git directory")
                }
            }

            action("loadout read is run for a directory") {
                val execution by memoizedAction("read", "docs", "--lines", "1:1", seed = plainRepository)

                then("it reports that the path is not a regular file") {
                    execution.result.shouldContainInStderr("not a regular file")
                }
            }

            given("the repository has a nested directory") {
                val nestedDirectory = plainRepository.andThen { createWorkspaceDirectory(NESTED_DIRECTORY) }

                action("loadout read is run from the nested directory for the guide") {
                    val execution by memoizedExecution(seed = nestedDirectory) {
                        runCommand(
                            "read",
                            "../../$OUTLINED_GUIDE_PATH",
                            workingDirectory = workspacePath(NESTED_DIRECTORY),
                        )
                    }

                    then("it prints the heading outline") {
                        execution.result.stdout shouldBe OUTLINED_GUIDE_OUTLINE
                    }
                }
            }

            given("a directory whose name starts with an at sign holds another guide") {
                val scopedGuidePath = "@scope/testing.md"
                val scopedGuide = plainRepository.andThen { givenOutlinedGuideExists(scopedGuidePath) }

                action("loadout read is run for the guide in that directory") {
                    val execution by memoizedAction("read", scopedGuidePath, seed = scopedGuide)

                    then("it prints the heading outline") {
                        execution.result.stdout shouldBe OUTLINED_GUIDE_OUTLINE
                    }
                }
            }

            given("another guide has a backslash in its file name") {
                val backslashGuidePath = "docs/unit\\testing.md"
                val backslashGuide = plainRepository.andThen { givenOutlinedGuideExists(backslashGuidePath) }

                action("loadout read is run for that guide") {
                    val execution by memoizedAction("read", backslashGuidePath, seed = backslashGuide)

                    then("it prints the heading outline") {
                        execution.result.stdout shouldBe OUTLINED_GUIDE_OUTLINE
                    }
                }
            }

            given("a symbolic link outside the repository points to the repository") {
                val linkToRepository = plainRepository.andThen {
                    givenSymbolicLinkExistsOutsideWorkspace(linkPath = "checkout", targetPath = workspaceRoot)
                }

                action("loadout read is run for the guide through the link") {
                    val execution by memoizedExecution(seed = linkToRepository) {
                        runCommand("read", homePath("checkout/$OUTLINED_GUIDE_PATH"))
                    }

                    then("it prints the heading outline") {
                        execution.result.stdout shouldBe OUTLINED_GUIDE_OUTLINE
                    }
                }
            }

            mapOf(
                "the guide" to OUTLINED_GUIDE_PATH,
                "the directory that holds the guide" to OUTLINED_GUIDE_PATH.substringBeforeLast('/'),
            ).forEach { (targetDescription, targetPath) ->
                given("a symbolic link outside the repository points to $targetDescription") {
                    val linkName = "outside-link"
                    val linkFromOutside = plainRepository.andThen {
                        givenSymbolicLinkExistsOutsideWorkspace(linkName, targetPath = workspacePath(targetPath))
                    }

                    action("loadout read is run for the guide through the link") {
                        val execution by memoizedExecution(seed = linkFromOutside) {
                            runCommand("read", homePath(linkName) + OUTLINED_GUIDE_PATH.removePrefix(targetPath))
                        }

                        then("it reports that the file is outside the repository") {
                            execution.result.shouldContainInStderr("outside the repository")
                        }
                    }
                }
            }
        }

        given("a repository whose Git directory has another name inside the worktree") {
            val separateGitDirectory: ScenarioSeed = { givenGitRepositoryHasSeparateGitDirectory() }

            action("loadout read is run for a file inside the git directory") {
                val execution by memoizedAction(
                    "read",
                    "$SEPARATE_GIT_DIRECTORY_PATH/config",
                    "--lines",
                    "1:1",
                    seed = separateGitDirectory,
                )

                then("it reports that the file is inside the Git directory") {
                    execution.result.shouldContainInStderr("inside the Git directory")
                }
            }
        }

        given("a directory outside any Git repository holding a Markdown guide") {
            val plainDirectory: ScenarioSeed = { givenOutlinedGuideExists() }

            action("loadout read is run for the guide") {
                val execution by memoizedAction("read", OUTLINED_GUIDE_PATH, seed = plainDirectory)

                then("it prints the heading outline") {
                    execution.result.stdout shouldBe OUTLINED_GUIDE_OUTLINE
                }
            }

            given("the directory has a nested directory") {
                val nestedDirectory = plainDirectory.andThen { createWorkspaceDirectory(NESTED_DIRECTORY) }

                action("loadout read is run from the nested directory for the guide above it") {
                    val execution by memoizedExecution(seed = nestedDirectory) {
                        runCommand(
                            "read",
                            "../../$OUTLINED_GUIDE_PATH",
                            workingDirectory = workspacePath(NESTED_DIRECTORY),
                        )
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }

                    then("it prints nothing to stdout") {
                        execution.result.stdout shouldBe ""
                    }

                    then("it reports that the file is outside the working directory") {
                        execution.result.shouldContainInStderr("outside the working directory")
                    }
                }
            }
        }

        given("a damaged Git repository holding a Markdown guide") {
            val damagedRepository: ScenarioSeed = {
                givenOutlinedGuideExists()
                writeWorkspaceFile(".git", "gitdir: missing\n")
            }

            action("loadout read is run for the guide") {
                val execution by memoizedAction("read", OUTLINED_GUIDE_PATH, seed = damagedRepository)

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }

                then("it prints nothing to stdout") {
                    execution.result.stdout shouldBe ""
                }
            }
        }

        given("a repository and a file outside it") {
            val outsideFile = repository.andThen {
                givenFileExistsOutsideWorkspace(OUTSIDE_FILE_NAME, OUTSIDE_FILE_CONTENT)
            }

            action("loadout read is run for the outside file") {
                val execution by memoizedExecution(seed = outsideFile) {
                    runCommand("read", homePath(OUTSIDE_FILE_NAME))
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }

                then("it reports only that the path is outside the repository") {
                    execution.result.shouldContainInStderr(OUTSIDE_REPOSITORY_REASON)
                }
            }

            mapOf(
                "a missing file outside the repository" to "missing.md",
                "a directory outside the repository" to "",
            ).forEach { (description, relativePath) ->
                action("loadout read is run for $description") {
                    val execution by memoizedExecution(seed = outsideFile) {
                        runCommand("read", homePath(relativePath))
                    }

                    then("it reports only that the path is outside the repository") {
                        execution.result.shouldContainInStderr(OUTSIDE_REPOSITORY_REASON)
                    }
                }
            }

            action("loadout read is run for the outside file with a leading at sign") {
                val execution by memoizedExecution(seed = outsideFile) {
                    runCommand("read", "@${homePath(OUTSIDE_FILE_NAME)}")
                }

                then("it does not print its content") {
                    execution.result.output.shouldNotContain("payroll")
                }
            }

            given("a committed bare repository names the filesystem root as its worktree") {
                val committedBareRepository = outsideFile.andThen { givenCommittedBareRepositoryClaimsTheFilesystem() }

                action("loadout read is run from the bare repository for the outside file") {
                    val execution by memoizedExecution(seed = committedBareRepository) {
                        readOutsideFileFromBareRepository()
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }

                    then("it prints nothing to stdout") {
                        execution.result.stdout shouldBe ""
                    }
                }

                given("Git accepts every bare repository") {
                    val permissiveGit = committedBareRepository.andThen { givenGitAcceptsEveryBareRepository() }

                    action("loadout read is run from the bare repository for the outside file") {
                        val execution by memoizedExecution(seed = permissiveGit) {
                            readOutsideFileFromBareRepository()
                        }

                        then("it reports the untrusted repository root") {
                            execution.result.shouldContainInStderr("not the closest directory with a .git entry")
                        }

                        then("it prints nothing to stdout") {
                            execution.result.stdout shouldBe ""
                        }
                    }
                }
            }

            given("the repository holds a Markdown guide and a directory exists outside it") {
                val guideAndOutsideDirectory = outsideFile.andThen {
                    givenOutlinedGuideExists()
                    givenDirectoryExistsOutsideWorkspace(OUTSIDE_DIRECTORY_NAME)
                }

                outsideEntries.forEach { (description, name) ->
                    action("loadout read is run for the guide by way of $description and back with ..") {
                        val execution by memoizedExecution(seed = guideAndOutsideDirectory) {
                            runCommand("read", guidePathThrough(homePath(name)))
                        }

                        then("it prints the heading outline") {
                            execution.result.stdout shouldBe OUTLINED_GUIDE_OUTLINE
                        }
                    }
                }

                given("a symbolic link in the repository leads outside") {
                    val linkOutside = guideAndOutsideDirectory.andThen {
                        givenSymbolicLinkExists(OUTSIDE_DIRECTORY_LINK_PATH, targetPath = homeRoot)
                    }

                    outsideEntries.forEach { (description, name) ->
                        action("loadout read is run for the guide through the link to $description and back with ..") {
                            val execution by memoizedExecution(seed = linkOutside) {
                                val outsidePath = workspacePath("$OUTSIDE_DIRECTORY_LINK_PATH/$name")
                                runCommand("read", guidePathThrough(outsidePath))
                            }

                            then("it prints the heading outline") {
                                execution.result.stdout shouldBe OUTLINED_GUIDE_OUTLINE
                            }
                        }
                    }
                }
            }

            given("a symbolic link in the repository points to the outside file") {
                val linkToOutside = outsideFile.andThen {
                    givenSymbolicLinkExists(OUTSIDE_LINK_PATH, targetPath = homePath(OUTSIDE_FILE_NAME))
                }

                action("loadout read is run with --lines for the link") {
                    val execution by memoizedAction("read", OUTSIDE_LINK_PATH, "--lines", "1:1", seed = linkToOutside)

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }

                    then("it prints nothing to stdout") {
                        execution.result.stdout shouldBe ""
                    }

                    then("it does not say whether the outside file exists") {
                        execution.result.shouldContainInStderr(UNSAFE_LINK_REASON)
                    }
                }
            }

            given("a symbolic link in the repository points to a missing outside file") {
                val brokenLink = outsideFile.andThen {
                    givenSymbolicLinkExists(OUTSIDE_LINK_PATH, targetPath = homePath("missing.md"))
                }

                action("loadout read is run for the link") {
                    val execution by memoizedAction("read", OUTSIDE_LINK_PATH, seed = brokenLink)

                    then("it does not say whether the outside file exists") {
                        execution.result.shouldContainInStderr(UNSAFE_LINK_REASON)
                    }
                }
            }

            given("a symbolic link in the repository points to the directory that holds the outside file") {
                val linkToOutsideDirectory = outsideFile.andThen {
                    givenSymbolicLinkExists(OUTSIDE_DIRECTORY_LINK_PATH, targetPath = homeRoot)
                }

                listOf(OUTSIDE_FILE_NAME, "missing.md").forEach { fileName ->
                    action("loadout read is run for $fileName through the link") {
                        val execution by memoizedAction(
                            "read",
                            "$OUTSIDE_DIRECTORY_LINK_PATH/$fileName",
                            seed = linkToOutsideDirectory,
                        )

                        then("it does not say whether the outside file exists") {
                            execution.result.shouldContainInStderr(UNSAFE_LINK_REASON)
                        }
                    }
                }
            }
        }

        given("a repository that holds a Markdown guide and whose core.worktree setting names another directory") {
            val redirectedWorktree = repository.andThen {
                givenOutlinedGuideExists()
                givenRepositoryNamesAnotherWorktree()
            }

            action("loadout read is run for the guide") {
                val execution by memoizedAction("read", OUTLINED_GUIDE_PATH, seed = redirectedWorktree)

                then("it prints nothing to stdout") {
                    execution.result.stdout shouldBe ""
                }

                then("it names the setting that can cause this") {
                    execution.result.shouldContainInStderr("A core.worktree setting")
                }

                then("it shows how to find the setting") {
                    execution.result.shouldContainInStderr("run 'git config --show-origin core.worktree'")
                }
            }

            action("loadout init is run") {
                val execution by memoizedAction("init", seed = redirectedWorktree)

                then("it says to remove the setting before running init again") {
                    execution.result.shouldContainInStderr(
                        "Remove it or leave that directory and run 'loadout init'.\n"
                    )
                }
            }
        }

        given("a working directory with a sibling whose name continues with a backslash") {
            val workingDirectory = "projects/app"
            val siblingFilePath = "projects/app\\archive/$OUTSIDE_FILE_NAME"
            val siblingDirectory: ScenarioSeed = {
                writeHomeFile("$workingDirectory/README.md", OUTLINED_GUIDE)
                writeHomeFile(siblingFilePath, OUTSIDE_FILE_CONTENT)
            }

            action("loadout read is run for a file in the sibling directory") {
                val execution by memoizedExecution(seed = siblingDirectory) {
                    runCommand(
                        "read",
                        "../${siblingFilePath.substringAfter('/')}",
                        "--lines",
                        "1:1",
                        workingDirectory = homePath(workingDirectory),
                    )
                }

                then("it reports that the file is outside the working directory") {
                    execution.result.shouldContainInStderr("outside the working directory")
                }

                then("it prints nothing to stdout") {
                    execution.result.stdout shouldBe ""
                }
            }
        }

        given("a binary file in the repository") {
            val binaryFile = repository.andThen { writeWorkspaceFile("logo.bin", "BIN\u0000\u0001") }

            action("loadout read is run with --lines") {
                val execution by memoizedAction("read", "logo.bin", "--lines", "1:1", seed = binaryFile)

                then("it reports that the file is not text") {
                    execution.result.shouldContainInStderr("not a text file")
                }
            }
        }

        given("a file in the repository that is not valid UTF-8") {
            val latin1File = repository.andThen { givenFileIsNotUtf8("menu.txt") }

            action("loadout read is run with --lines") {
                val execution by memoizedAction("read", "menu.txt", "--lines", "1:1", seed = latin1File)

                then("it reports that the file is not text") {
                    execution.result.shouldContainInStderr("not a text file")
                }

                then("it reports the encoding on stderr") {
                    execution.result.shouldContainInStderr("UTF-8")
                }

                then("it prints nothing to stdout") {
                    execution.result.stdout shouldBe ""
                }
            }
        }
    }
})

private fun E2eScenario.readOutsideFileFromBareRepository(): CommandResult =
    runCommand(
        "read",
        homePath(OUTSIDE_FILE_NAME),
        "--lines",
        "1:1",
        workingDirectory = workspacePath(COMMITTED_BARE_REPOSITORY_PATH),
    )

private fun E2eScenario.firstLinesOf(
    path: String,
    lineCount: Int,
): String =
    requireWorkspaceFile(path)
        .lines()
        .take(lineCount)
        .joinToString(separator = "\n", postfix = "\n")
