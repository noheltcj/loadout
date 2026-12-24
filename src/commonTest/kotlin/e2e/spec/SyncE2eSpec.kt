@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import cli.Constants
import domain.entity.LocalLoadoutState
import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.claudeFilePath
import e2e.support.defaultOutputFilePaths
import e2e.support.firstFragmentContent
import e2e.support.firstFragmentPath
import e2e.support.generatedFile
import e2e.support.gitExcludeFilePath
import e2e.support.givenConfigPointsAtDeletedLoadout
import e2e.support.givenCurrentLoadoutFragmentWasDeleted
import e2e.support.givenCurrentLoadoutFragmentsHaveChangedSinceLastComposition
import e2e.support.givenCurrentLoadoutIsAlreadySynchronized
import e2e.support.givenCurrentLoadoutIsSet
import e2e.support.givenFilesWereLastModifiedLongAgo
import e2e.support.givenGitCannotRun
import e2e.support.givenGitCommandFails
import e2e.support.givenGitRepositoryExists
import e2e.support.givenInitializedGitRepository
import e2e.support.givenLoadoutDefinitionIsDanglingLink
import e2e.support.givenLoadoutDefinitionIsUnreadable
import e2e.support.givenLocalStateIsUnreadable
import e2e.support.givenRepositoryDefaultLoadoutIsSet
import e2e.support.givenRepositorySettingsAreUnreadable
import e2e.support.givenRepositorySettingsTrustFragmentHosts
import e2e.support.givenTwoLoadoutsExistAndAlphaIsCurrent
import e2e.support.requireBodyAfterGuidance
import e2e.support.requireRecordedDigest
import e2e.support.secondFragmentContent
import e2e.support.shouldContainInOutput
import e2e.support.shouldContainInStderr
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveActiveLoadoutName
import e2e.support.shouldHaveBodyAfterGuidance
import e2e.support.shouldHaveExitCode
import e2e.support.shouldHaveGeneratedFiles
import e2e.support.shouldHaveNoUnexpectedStderr
import e2e.support.shouldHaveStaleWarning
import e2e.support.shouldNotHaveStaleWarning
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

private const val INVALID_TRUSTED_HOST = "169.254.169.254"
private const val INVALID_TRUSTED_HOST_WARNING =
    "Warning: Invalid trusted fragment host '$INVALID_TRUSTED_HOST' was ignored."

private data class SynchronizedLoadoutCapture(
    val generatedBody: String,
    val localState: LocalLoadoutState,
)

class SyncE2eSpec : E2eBehaviorSuite({
    context("loadout sync spec") {
        given("no current loadout is set") {
            action("loadout sync is run with --help") {
                val execution by memoizedAction("sync", "--help")

                then("it says which loadout --auto uses") {
                    execution.result.stdout.replace(Regex("\\s+"), " ") shouldContain
                        "Use the repository default loadout, or the active loadout when no default is set"
                }
            }

            action("loadout sync is run") {
                val execution by memoizedAction("sync")

                then("it outputs that no current loadout is set") {
                    execution.result.shouldContainInOutput("No current loadout set.")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            action("loadout sync is run with --auto") {
                val execution by memoizedAction("sync", "--auto")

                then("it writes nothing") {
                    execution.scenario.listWorkspaceEntries() shouldBe emptyList()
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }
            }
        }

        given("alpha is the current loadout, no repository default is set, and an output file is missing") {
            val outputFileIsMissing: ScenarioSeed = {
                givenTwoLoadoutsExistAndAlphaIsCurrent()
                deleteWorkspaceFile(claudeFilePath)
            }

            action("loadout sync is run with --auto") {
                val execution by memoizedAction("sync", "--auto", seed = outputFileIsMissing)

                then("it regenerates the file from the active loadout") {
                    execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                }
            }
        }

        given("the config points at a deleted loadout") {
            action("loadout sync is run") {
                val execution by memoizedAction(
                    "sync",
                    seed = {
                        givenConfigPointsAtDeletedLoadout(name = "alpha")
                    }
                )

                then("it outputs that the current loadout no longer exists") {
                    execution.result.shouldContainInOutput("Loadout 'alpha' not found")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }
        }

        given("alpha is the current loadout and beta is the repository default") {
            val betaIsRepositoryDefault: ScenarioSeed = {
                givenTwoLoadoutsExistAndAlphaIsCurrent()
                givenRepositoryDefaultLoadoutIsSet("beta")
            }

            action("loadout sync is run with --auto and --std-out") {
                val execution by memoizedAction("sync", "--auto", "--std-out", seed = betaIsRepositoryDefault)

                then("it prints the composed content of the repository default loadout") {
                    execution.result.shouldContainInStdout(secondFragmentContent)
                }
            }

            action("loadout sync is run with --auto") {
                val execution by memoizedAction("sync", "--auto", seed = betaIsRepositoryDefault)

                then("it activates the repository default loadout") {
                    execution.scenario.shouldHaveActiveLoadoutName("beta")
                }
            }

            given("the repository settings then became unreadable") {
                val defaultLoadoutIsUnknown: ScenarioSeed =
                    betaIsRepositoryDefault.andThen {
                        givenRepositorySettingsAreUnreadable()
                    }

                action("loadout sync is run with --std-out --auto") {
                    val execution by memoizedAction("sync", "--std-out", "--auto", seed = defaultLoadoutIsUnknown)

                    then("it warns that the repository settings could not be read") {
                        execution.result.shouldContainInStderr(
                            "Warning: Could not read .loadout.json, so Loadout ignored it. "
                        )
                    }

                    then("it prints only alpha's generated file on standard output") {
                        execution.result.stdout shouldBe generatedFile(firstFragmentContent, loadoutName = "alpha")
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }

                action("loadout sync is run with --std-out") {
                    val execution by memoizedAction("sync", "--std-out", seed = defaultLoadoutIsUnknown)

                    then("it warns that the repository settings could not be read") {
                        execution.result.shouldContainInStderr(
                            "Warning: Could not read .loadout.json, so Loadout ignored it. "
                        )
                    }
                }
            }
        }

        given("composing the current loadout fails") {
            val brokenCurrentLoadout: ScenarioSeed = {
                givenCurrentLoadoutIsSet(name = "alpha")
                givenCurrentLoadoutFragmentWasDeleted()
            }

            action("loadout sync is run") {
                val execution by memoizedAction("sync", seed = brokenCurrentLoadout)

                then("it outputs the composition error") {
                    execution.result.shouldContainInOutput("Fragment not found: $firstFragmentPath")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }
        }

        given("an initialized git repository whose exclude file was last modified long ago") {
            val excludeFileWasModifiedLongAgo: ScenarioSeed = {
                givenInitializedGitRepository()
                givenFilesWereLastModifiedLongAgo(gitExcludeFilePath)
            }

            action("loadout sync is run") {
                val execution by memoizedCapturedExecution(
                    seed = excludeFileWasModifiedLongAgo,
                    capture = { listFileDetails(gitExcludeFilePath) },
                ) { _ ->
                    runCommand("sync")
                }

                then("it leaves the modification time of the exclude file unchanged") {
                    execution.scenario.listFileDetails(gitExcludeFilePath) shouldBe execution.captured
                }
            }
        }

        given("the current loadout is already synchronized") {
            val currentLoadoutIsAlreadySynchronized: ScenarioSeed = {
                givenCurrentLoadoutIsAlreadySynchronized(name = "alpha")
            }

            action("loadout sync is run") {
                val execution by memoizedCapturedExecution(
                    seed = currentLoadoutIsAlreadySynchronized,
                    capture = {
                        requireBodyAfterGuidance()
                    },
                ) { _ ->
                    runCommand("sync")
                }

                then("it outputs that the current loadout is active and up to date") {
                    execution.result.shouldContainInStdout("Loadout `alpha` is active and up to date. Nothing to do.")
                }

                then("it does not rewrite the output files") {
                    execution.scenario.requireBodyAfterGuidance() shouldBe execution.captured
                }
            }

            given("the output files and the local state were last modified long ago") {
                val generatedPaths = (defaultOutputFilePaths + Constants.LOCAL_LOADOUT_STATE_FILE).toTypedArray()
                val filesWereModifiedLongAgo: ScenarioSeed =
                    currentLoadoutIsAlreadySynchronized.andThen {
                        givenFilesWereLastModifiedLongAgo(*generatedPaths)
                    }

                action("loadout sync is run") {
                    val execution by memoizedCapturedExecution(
                        seed = filesWereModifiedLongAgo,
                        capture = { listFileDetails(*generatedPaths) },
                    ) { _ ->
                        runCommand("sync")
                    }

                    then("it leaves their modification times unchanged") {
                        execution.scenario.listFileDetails(*generatedPaths) shouldBe execution.captured
                    }
                }
            }

            action("one of the output files is manually deleted") {
                val execution by memoizedExecution(seed = currentLoadoutIsAlreadySynchronized) {
                    deleteWorkspaceFile(claudeFilePath)
                    runCommand("sync")
                }

                then("it regenerates the missing file and restores the full generated set") {
                    execution.scenario.shouldHaveGeneratedFiles()
                }

                then("it reports that it rewrote the files") {
                    execution.result.shouldContainInStdout("Generated files")
                }

                then("it does not report the up-to-date message") {
                    execution.result.stdout.shouldNotContain("is active and up to date. Nothing to do.")
                }
            }

            action("loadout sync is run with --std-out") {
                val execution by memoizedCapturedExecution(
                    seed = currentLoadoutIsAlreadySynchronized,
                    capture = {
                        SynchronizedLoadoutCapture(
                            generatedBody = requireBodyAfterGuidance(),
                            localState = readLocalLoadoutState(),
                        )
                    },
                ) { _ ->
                    runCommand("sync", "--std-out")
                }

                then("it prints the current composed content") {
                    execution.result.shouldContainInStdout(firstFragmentContent)
                }

                then("it does not write files") {
                    execution.scenario.requireBodyAfterGuidance() shouldBe execution.captured.generatedBody
                }

                then("it does not change the local state") {
                    execution.scenario.readLocalLoadoutState() shouldBe execution.captured.localState
                }
            }

            given("the local state cannot be read") {
                val localStateIsUnreadable: ScenarioSeed =
                    currentLoadoutIsAlreadySynchronized.andThen {
                        givenLocalStateIsUnreadable()
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = localStateIsUnreadable)

                    then("it tells the user to choose a loadout") {
                        execution.result.shouldContainInStderr("Run 'loadout use <name>' to choose a loadout.")
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("the repository settings were edited by hand to trust an invalid host") {
                val invalidTrustedHost: ScenarioSeed =
                    currentLoadoutIsAlreadySynchronized.andThen {
                        givenRepositorySettingsTrustFragmentHosts(INVALID_TRUSTED_HOST)
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = invalidTrustedHost)

                    then("it warns that the invalid trusted host was ignored") {
                        execution.result.shouldContainInStderr(INVALID_TRUSTED_HOST_WARNING)
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }

                action("loadout sync is run with --std-out") {
                    val execution by memoizedAction("sync", "--std-out", seed = invalidTrustedHost)

                    then("it prints no repository settings warning") {
                        execution.result.stderr shouldNotContain INVALID_TRUSTED_HOST_WARNING
                    }
                }
            }
        }

        given("the current loadout fragments have changed since the last composition") {
            val updatedContent = "## Alpha Fragment\n\nUpdated guidance"
            val fragmentsHaveChanged: ScenarioSeed = {
                givenCurrentLoadoutFragmentsHaveChangedSinceLastComposition(updatedContent = updatedContent)
            }

            action("loadout sync is run") {
                val execution by memoizedAction("sync", seed = fragmentsHaveChanged)

                then("it recomposes the current loadout") {
                    execution.scenario.shouldHaveBodyAfterGuidance(updatedContent)
                }

                then("it writes CLAUDE.md, AGENTS.md, and GEMINI.md") {
                    execution.scenario.shouldHaveGeneratedFiles()
                }

                then("it records the digest of the recomposed file") {
                    execution.scenario.requireRecordedDigest() shouldBe
                        execution.scenario.digestWorkspaceFile(claudeFilePath)
                }

                then("the next command exits with result 0") {
                    execution.scenario.runCommand("list").shouldHaveExitCode(0)
                }

                then("it clears the synchronization warning on the next command") {
                    execution.scenario.runCommand("list").shouldNotHaveStaleWarning()
                }
            }

            given("another loadout definition is unreadable") {
                val inventoryIsUnreadable: ScenarioSeed =
                    fragmentsHaveChanged.andThen {
                        givenLoadoutDefinitionIsUnreadable("broken")
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = inventoryIsUnreadable)

                    then("it names the unreadable definition") {
                        execution.result.shouldContainInStderr("Failed to parse loadout .loadouts/broken.json: ")
                    }

                    then("it leaves the output files unchanged") {
                        execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("another loadout definition is a symbolic link to a missing file") {
                val definitionIsDanglingLink: ScenarioSeed =
                    fragmentsHaveChanged.andThen {
                        givenLoadoutDefinitionIsDanglingLink("broken")
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = definitionIsDanglingLink)

                    then("it names the unreadable definition") {
                        execution.result.shouldContainInStderr("Cannot open file: .loadouts/broken.json")
                    }

                    then("it leaves the output files unchanged") {
                        execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }

            given("the workspace is not a git repository and Git cannot run") {
                val gitCannotRun: ScenarioSeed =
                    fragmentsHaveChanged.andThen {
                        givenGitCannotRun()
                    }

                action("loadout sync is run") {
                    val execution by memoizedAction("sync", seed = gitCannotRun)

                    then("it recomposes the current loadout") {
                        execution.scenario.shouldHaveBodyAfterGuidance(updatedContent)
                    }

                    then("it exits with result 0") {
                        execution.result.shouldHaveExitCode(0)
                    }
                }
            }

            given("the workspace is a git repository") {
                val workspaceIsGitRepository: ScenarioSeed =
                    fragmentsHaveChanged.andThen {
                        givenGitRepositoryExists()
                    }

                given("git ls-files fails") {
                    val gitIndexLookupFails: ScenarioSeed =
                        workspaceIsGitRepository.andThen {
                            givenGitCommandFails("ls-files")
                        }

                    action("loadout sync is run") {
                        val execution by memoizedCapturedExecution(
                            seed = gitIndexLookupFails,
                            capture = { readLocalLoadoutState() },
                        ) { _ ->
                            runCommand("sync")
                        }

                        then("it outputs the Git error") {
                            execution.result.shouldContainInStderr("'git ls-files' failed: fatal: ls-files failed")
                        }

                        then("it leaves the output files unchanged") {
                            execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                        }

                        then("it does not change the local state") {
                            execution.scenario.readLocalLoadoutState() shouldBe execution.captured
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }
                    }
                }

                given("Git cannot run") {
                    val gitCannotRunInRepository: ScenarioSeed =
                        workspaceIsGitRepository.andThen {
                            givenGitCannotRun()
                        }

                    action("loadout sync is run") {
                        val execution by memoizedAction("sync", seed = gitCannotRunInRepository)

                        then("it reports that Git could not be started") {
                            execution.result.shouldContainInStderr("Could not start Git: ")
                        }

                        then("it leaves the output files unchanged") {
                            execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                        }

                        then("it exits with result 1") {
                            execution.result.shouldHaveExitCode(1)
                        }
                    }

                    action("loadout sync is run with --std-out") {
                        val execution by memoizedCapturedExecution(
                            seed = gitCannotRunInRepository,
                            capture = { readLocalLoadoutState() },
                        ) { _ ->
                            runCommand("sync", "--std-out")
                        }

                        then("it prints the recomposed content") {
                            execution.result.shouldContainInStdout(updatedContent)
                        }

                        then("it prints nothing to stderr") {
                            execution.result.shouldHaveNoUnexpectedStderr()
                        }

                        then("it does not change the local state") {
                            execution.scenario.readLocalLoadoutState() shouldBe execution.captured
                        }
                    }
                }
            }

            action("loadout sync is run with --std-out") {
                val execution by memoizedCapturedExecution(
                    seed = fragmentsHaveChanged,
                    capture = {
                        readLocalLoadoutState()
                    },
                ) { _ ->
                    runCommand("sync", "--std-out")
                }

                then("it prints the recomposed content") {
                    execution.result.shouldContainInStdout(updatedContent)
                }

                then("it does not write files") {
                    execution.scenario.shouldHaveBodyAfterGuidance(firstFragmentContent)
                }

                then("it does not change the local state") {
                    execution.scenario.readLocalLoadoutState() shouldBe execution.captured
                }

                then("the next command exits with result 0") {
                    execution.scenario.runCommand("list").shouldHaveExitCode(0)
                }

                then("it leaves the synchronization warning in place on the next command") {
                    execution.scenario.runCommand("list").shouldHaveStaleWarning()
                }
            }
        }
    }
})
