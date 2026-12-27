@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.usecase

import data.repository.FileBasedLocalLoadoutStateRepository
import data.repository.Sha256FileDigestRepository
import data.serialization.JsonSerializer
import domain.entity.ChangeFailure
import domain.entity.CompletedBackup
import domain.entity.ConflictReason
import domain.entity.ContentDigest
import domain.entity.CreationCause
import domain.entity.DroppedOutputAction
import domain.entity.LocalLoadoutState
import domain.entity.LocalLoadoutStateReading
import domain.entity.OutputActions
import domain.entity.OutputBackupFailure
import domain.entity.OutputFileBackupReason
import domain.entity.OutputPlan
import domain.entity.OutputPlanApplication
import domain.entity.PathEntry
import domain.entity.PendingCleanup
import domain.entity.PreparationFailure
import domain.entity.ReleaseReason
import domain.entity.RenderedOutput
import domain.entity.RequestedOutputAction
import domain.entity.UserConfigDirectory
import domain.entity.error.LoadoutError
import domain.entity.managedOutputs
import domain.entity.packaging.Result
import domain.guidance.GuidanceInjection
import domain.policy.OutputFilePath
import domain.policy.formatBackupTimestamp
import domain.repository.EnvironmentRepository
import domain.usecase.ApplyOutputPlanInput
import domain.usecase.ApplyOutputPlanUseCase
import domain.usecase.BackUpOutputFilesUseCase
import domain.usecase.InspectOutputPathUseCase
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import unit.policy.loadoutFileLocations
import unit.support.FileOperation
import unit.support.InMemoryFileRepository

private const val PREVIOUS_CONTENT = "Previous guidance\n"
private const val GENERATED_CONTENT = "Generated guidance\n"
private const val EDITED_CONTENT = "Edited guidance\n"
private const val UNREADABLE_STATE = "{ this is not json"
private const val PREVIOUS_LOADOUT_NAME = "previous"
private const val SELECTED_LOADOUT_NAME = "selected"
private const val CURRENT_TIME_MILLIS = 1_000L

private val agentsPath = OutputFilePath("AGENTS.md")
private val claudePath = OutputFilePath("CLAUDE.md")
private val droppedAgentsPath = OutputFilePath("docs/AGENTS.md")
private val droppedClaudePath = OutputFilePath("docs/CLAUDE.md")
private val outputPaths = listOf(agentsPath, claudePath, droppedAgentsPath, droppedClaudePath)

private val stateFile = loadoutFileLocations.localStateFile
private val backupDirectory = "${loadoutFileLocations.backupsDirectory}/${formatBackupTimestamp(CURRENT_TIME_MILLIS)}"
private val stateBackupPath = "$backupDirectory/$stateFile.backup"
private val agentsBackup =
    CompletedBackup.OutputFile(
        agentsPath,
        "$backupDirectory/AGENTS.md.backup",
        OutputFileBackupReason.EditedOutput,
    )

private object FixedEnvironmentRepository : EnvironmentRepository {
    override fun getUserConfigDirectory(): UserConfigDirectory = error("User settings are not read here")

    override fun currentTimeMillis(): Long = CURRENT_TIME_MILLIS
}

private class RecordedOutputs {
    val files = InMemoryFileRepository(outputPaths.associate { path -> path.value to PREVIOUS_CONTENT })
    private val fileDigestRepository = Sha256FileDigestRepository(files)
    private val localLoadoutStateRepository =
        FileBasedLocalLoadoutStateRepository(files, files, JsonSerializer(), loadoutFileLocations)

    val previousDigest = digestOf(PREVIOUS_CONTENT)
    val generatedDigest = digestOf(GENERATED_CONTENT)
    val previousState = LocalLoadoutState(PREVIOUS_LOADOUT_NAME, outputPaths.associateWith { previousDigest })

    init {
        check(localLoadoutStateRepository.saveLocalState(previousState) is Result.Success)
    }

    fun digestOf(content: String): ContentDigest = fileDigestRepository.digestContent(content)

    fun edit(path: OutputFilePath) {
        files.writeFile(path.value, EDITED_CONTENT)
    }

    fun plan(
        requested: List<RequestedOutputAction>,
        dropped: List<DroppedOutputAction>,
    ): OutputPlan.Ready =
        OutputPlan.Ready(
            rendered = RenderedOutput(
                SELECTED_LOADOUT_NAME,
                fragmentCount = 1,
                content = GENERATED_CONTENT,
                digest = generatedDigest,
                guidanceInjection = GuidanceInjection.Enabled
            ),
            localState = readState(),
            actions = OutputActions(requested, dropped),
        )

    fun removals(): List<DroppedOutputAction> = listOf(remove(droppedAgentsPath), remove(droppedClaudePath))

    fun replace(path: OutputFilePath) = RequestedOutputAction.Replace(path, previousDigest)

    fun remove(path: OutputFilePath) = DroppedOutputAction.Remove(path, previousDigest)

    fun adopt(
        path: OutputFilePath,
        content: String = EDITED_CONTENT,
    ) = RequestedOutputAction.Adopt(path, digestOf(content), ConflictReason.EditedOutput)

    fun apply(plan: OutputPlan.Ready): OutputPlanApplication {
        val inspectOutputPath = InspectOutputPathUseCase(files, fileDigestRepository)

        return ApplyOutputPlanUseCase(
            backUpOutputFiles =
            BackUpOutputFilesUseCase(
                fileQueryRepository = files,
                fileMutationRepository = files,
                fileDigestRepository = fileDigestRepository,
                environmentRepository = FixedEnvironmentRepository,
                loadoutFileLocations = loadoutFileLocations,
            ),
            inspectOutputPath = inspectOutputPath,
            fileMutationRepository = files,
            localLoadoutStateRepository = localLoadoutStateRepository,
        )(ApplyOutputPlanInput(plan, fragmentsHome = "fragments"))
    }

    fun readState(): LocalLoadoutStateReading = localLoadoutStateRepository.loadLocalState()

    fun readOutputs(): List<String?> = outputPaths.map(::readOutput)

    fun readOutput(path: OutputFilePath): String? = readContent(path.value)

    fun readContent(path: String): String? =
        files.readFile(path).fold(onSuccess = { content -> content }, onError = { null })
}

private fun injectedFailure(
    operation: FileOperation,
    path: String,
) = LoadoutError.FileSystemError("$operation failed: $path")

private val stateSaveFailure =
    LoadoutError.ConfigurationError(
        "Failed to write local state file: ${injectedFailure(FileOperation.Replace, stateFile).message}"
    )

private fun OutputPlanApplication.requireInterrupted(): OutputPlanApplication.Interrupted =
    shouldBeInstanceOf<OutputPlanApplication.Interrupted>()

private fun OutputPlanApplication.requireRemovalsNotRecorded(): OutputPlanApplication.RemovalsNotRecorded =
    shouldBeInstanceOf<OutputPlanApplication.RemovalsNotRecorded>()

private fun OutputPlanApplication.requireCompleted(): OutputPlanApplication.Completed =
    shouldBeInstanceOf<OutputPlanApplication.Completed>()

class ApplyOutputPlanSpec : BehaviorSpec({
    val unchangedOutputs = List(outputPaths.size) { PREVIOUS_CONTENT }

    Given("a plan that replaces two recorded output files and removes two others") {
        fun RecordedOutputs.replacementAndRemovalPlan() =
            plan(requested = listOf(replace(agentsPath), replace(claudePath)), dropped = removals())

        val updatedOutputs = RecordedOutputs()

        When("the plan is applied") {
            val application = updatedOutputs.apply(updatedOutputs.replacementAndRemovalPlan())

            Then("it writes the requested files and removes the others") {
                updatedOutputs.readOutputs().shouldContainExactly(GENERATED_CONTENT, GENERATED_CONTENT, null, null)
            }

            Then("it saves the new selection and records only the requested files") {
                updatedOutputs.readState() shouldBe
                    LocalLoadoutStateReading.Readable(
                        LocalLoadoutState(
                            SELECTED_LOADOUT_NAME,
                            mapOf(
                                agentsPath to updatedOutputs.generatedDigest,
                                claudePath to updatedOutputs.generatedDigest,
                            ),
                        )
                    )
            }

            Then("it returns the local state it saved last") {
                application.requireCompleted().localState shouldBe updatedOutputs.readState()
            }
        }

        Given("the local state cannot be saved") {
            val outputs = RecordedOutputs().apply { files.failOn(FileOperation.Replace, stateFile) }

            When("the plan is applied") {
                val application = outputs.apply(outputs.replacementAndRemovalPlan())

                Then("it reports the failed save before any output file changes") {
                    application shouldBe
                        OutputPlanApplication.NotStarted(
                            outputs.readState(),
                            PreparationFailure.LocalStateNotSaved(stateSaveFailure),
                        )
                }

                Then("it leaves every output file unchanged") {
                    outputs.readOutputs() shouldBe unchangedOutputs
                }
            }
        }

        Given("the first write fails") {
            val outputs = RecordedOutputs().apply { files.failOn(FileOperation.Replace, agentsPath.value) }

            When("the plan is applied") {
                val application = outputs.apply(outputs.replacementAndRemovalPlan()).requireInterrupted()

                Then("it reports the failed write") {
                    application.failure shouldBe
                        ChangeFailure.WriteFailed(
                            agentsPath,
                            injectedFailure(FileOperation.Replace, agentsPath.value),
                        )
                }

                Then("it leaves every output file unchanged") {
                    outputs.readOutputs() shouldBe unchangedOutputs
                }

                Then("it leaves the local state unchanged") {
                    outputs.readState() shouldBe LocalLoadoutStateReading.Readable(outputs.previousState)
                }
            }
        }

        Given("the second write fails") {
            val outputs = RecordedOutputs().apply { files.failOn(FileOperation.Replace, claudePath.value) }

            When("the plan is applied") {
                val application = outputs.apply(outputs.replacementAndRemovalPlan()).requireInterrupted()

                Then("it lists the first file as written") {
                    application.writtenFiles.shouldContainExactly(agentsPath)
                }

                Then("it records the first file and keeps the previous selection") {
                    outputs.readState() shouldBe
                        LocalLoadoutStateReading.Readable(
                            outputs.previousState.copy(
                                managedOutputs =
                                outputs.previousState.managedOutputs + (agentsPath to outputs.generatedDigest)
                            )
                        )
                }

                Then("it returns the local state it saved last") {
                    application.localState shouldBe outputs.readState()
                }

                Then("it removes nothing") {
                    outputs.readOutput(droppedAgentsPath) shouldBe PREVIOUS_CONTENT
                }
            }
        }

        Given("the second requested file is edited after the plan was made") {
            val outputs = RecordedOutputs()
            val plan = outputs.replacementAndRemovalPlan()
            outputs.edit(claudePath)

            When("the plan is applied") {
                val application = outputs.apply(plan).requireInterrupted()

                Then("it reports that the file changed") {
                    application.failure shouldBe ChangeFailure.ChangedSinceInspection(claudePath)
                }

                Then("it keeps the edit") {
                    outputs.readOutput(claudePath) shouldBe EDITED_CONTENT
                }
            }
        }

        Given("the second requested file is replaced with a symbolic link after the plan was made") {
            val outputs = RecordedOutputs()
            val plan = outputs.replacementAndRemovalPlan()
            outputs.files.addSymbolicLink(claudePath.value)

            When("the plan is applied") {
                val application = outputs.apply(plan).requireInterrupted()

                Then("it reports that the file changed") {
                    application.failure shouldBe ChangeFailure.ChangedSinceInspection(claudePath)
                }

                Then("it keeps the link") {
                    outputs.files.entryAt(claudePath.value) shouldBe Result.Success(PathEntry.SymbolicLink)
                }
            }
        }

        Given("the second requested file cannot be inspected again") {
            val outputs = RecordedOutputs()
            val plan = outputs.replacementAndRemovalPlan()
            outputs.files.failOn(FileOperation.Read, claudePath.value)

            When("the plan is applied") {
                val application = outputs.apply(plan).requireInterrupted()

                Then("it reports why the file was not written") {
                    application.failure shouldBe
                        ChangeFailure.WriteFailed(claudePath, injectedFailure(FileOperation.Read, claudePath.value))
                }
            }
        }

        Given("recording the first written file fails") {
            val outputs =
                RecordedOutputs().apply { files.failOn(FileOperation.Replace, stateFile, successfulAttempts = 1) }

            When("the plan is applied") {
                val application = outputs.apply(outputs.replacementAndRemovalPlan()).requireInterrupted()

                Then("it names the file that has no record") {
                    application.failure shouldBe ChangeFailure.RecordNotSaved(agentsPath, stateSaveFailure)
                }

                Then("it lists that file as written") {
                    application.writtenFiles.shouldContainExactly(agentsPath)
                }

                Then("it does not write the next file") {
                    outputs.readOutput(claudePath) shouldBe PREVIOUS_CONTENT
                }

                Then("it returns the local state it saved last") {
                    application.localState shouldBe LocalLoadoutStateReading.Readable(outputs.previousState)
                }
            }
        }

        Given("saving the new selection fails") {
            val outputs =
                RecordedOutputs().apply { files.failOn(FileOperation.Replace, stateFile, successfulAttempts = 3) }

            When("the plan is applied") {
                val application = outputs.apply(outputs.replacementAndRemovalPlan()).requireInterrupted()

                Then("it reports the failed save") {
                    application.failure shouldBe ChangeFailure.LocalStateNotSaved(stateSaveFailure)
                }

                Then("it removes nothing") {
                    outputs.readOutputs().drop(2).shouldContainExactly(PREVIOUS_CONTENT, PREVIOUS_CONTENT)
                }
            }
        }

        Given("saving the local state after the removals fails") {
            fun outputsWithFailedLastSave() =
                RecordedOutputs().apply { files.failOn(FileOperation.Replace, stateFile, successfulAttempts = 4) }

            val outputs = outputsWithFailedLastSave()

            When("the plan is applied") {
                val application = outputs.apply(outputs.replacementAndRemovalPlan()).requireRemovalsNotRecorded()

                Then("it reports the failed save") {
                    application.error shouldBe stateSaveFailure
                }

                Then("it lists the removed files") {
                    application.changes.removedFiles.shouldContainExactly(droppedAgentsPath, droppedClaudePath)
                }

                Then("it returns the local state it saved last") {
                    application.localState shouldBe outputs.readState()
                }
            }

            Given("the first removal also fails") {
                val outputsWithFailedRemoval =
                    outputsWithFailedLastSave().apply {
                        files.failOn(FileOperation.Delete, droppedAgentsPath.value)
                    }

                When("the plan is applied") {
                    val application =
                        outputsWithFailedRemoval
                            .apply(outputsWithFailedRemoval.replacementAndRemovalPlan())
                            .requireRemovalsNotRecorded()

                    Then("it reports the pending cleanup") {
                        application.pendingCleanup.shouldContainExactly(
                            PendingCleanup(
                                droppedAgentsPath,
                                injectedFailure(FileOperation.Delete, droppedAgentsPath.value),
                            )
                        )
                    }
                }
            }
        }

        Given("the first removal fails") {
            val outputs = RecordedOutputs().apply { files.failOn(FileOperation.Delete, droppedAgentsPath.value) }

            When("the plan is applied") {
                val application = outputs.apply(outputs.replacementAndRemovalPlan()).requireCompleted()

                Then("it reports the pending cleanup") {
                    application.pendingCleanup.shouldContainExactly(
                        PendingCleanup(
                            droppedAgentsPath,
                            injectedFailure(FileOperation.Delete, droppedAgentsPath.value),
                        )
                    )
                }

                Then("it keeps the digest of the file it could not remove") {
                    outputs.readState().managedOutputs[droppedAgentsPath] shouldBe outputs.previousDigest
                }

                Then("it removes the other file") {
                    outputs.readOutput(droppedClaudePath) shouldBe null
                }

                Then("it forgets the other file") {
                    outputs.readState().managedOutputs[droppedClaudePath] shouldBe null
                }

                Then("it saves the new selection") {
                    outputs.readState().shouldBeInstanceOf<LocalLoadoutStateReading.Readable>()
                        .state.activeLoadoutName shouldBe SELECTED_LOADOUT_NAME
                }
            }
        }

        Given("a file to remove is edited after the plan was made") {
            val outputs = RecordedOutputs()
            val plan = outputs.replacementAndRemovalPlan()
            outputs.edit(droppedAgentsPath)

            When("the plan is applied") {
                val application = outputs.apply(plan).requireCompleted()

                Then("it reports the pending cleanup") {
                    application.pendingCleanup.shouldContainExactly(
                        PendingCleanup(droppedAgentsPath, LoadoutError.OutputFileChanged(droppedAgentsPath.value))
                    )
                }

                Then("it keeps the edit") {
                    outputs.readOutput(droppedAgentsPath) shouldBe EDITED_CONTENT
                }

                Then("it keeps the previous digest") {
                    outputs.readState().managedOutputs[droppedAgentsPath] shouldBe outputs.previousDigest
                }
            }
        }

        Given("a file to remove cannot be inspected again") {
            val outputs = RecordedOutputs()
            val plan = outputs.replacementAndRemovalPlan()
            outputs.files.failOn(FileOperation.Read, droppedAgentsPath.value)

            When("the plan is applied") {
                val application = outputs.apply(plan).requireCompleted()

                Then("it reports why the file was not removed") {
                    application.pendingCleanup.shouldContainExactly(
                        PendingCleanup(droppedAgentsPath, injectedFailure(FileOperation.Read, droppedAgentsPath.value))
                    )
                }
            }
        }

        Given("a file to remove disappears after the plan was made") {
            val outputs = RecordedOutputs()
            val plan = outputs.replacementAndRemovalPlan()
            outputs.files.deleteFile(droppedAgentsPath.value)

            When("the plan is applied") {
                val application = outputs.apply(plan).requireCompleted()

                Then("it leaves no cleanup pending") {
                    application.pendingCleanup.shouldBeEmpty()
                }

                Then("it forgets the file") {
                    outputs.readState().managedOutputs[droppedAgentsPath] shouldBe null
                }

                Then("it lists only the file it removed") {
                    application.changes.removedFiles.shouldContainExactly(droppedClaudePath)
                }
            }
        }
    }

    Given("a plan that only removes output files") {
        val outputs = RecordedOutputs()
        val plan =
            OutputPlan.Ready(
                rendered = RenderedOutput(
                    PREVIOUS_LOADOUT_NAME,
                    fragmentCount = 1,
                    content = PREVIOUS_CONTENT,
                    digest = outputs.previousDigest,
                    guidanceInjection = GuidanceInjection.Enabled
                ),
                localState = outputs.readState(),
                actions =
                OutputActions(
                    requested = listOf(agentsPath, claudePath).map(RequestedOutputAction::Retain),
                    dropped = outputs.removals(),
                ),
            )

        Given("the local state cannot be saved") {
            outputs.files.failOn(FileOperation.Replace, stateFile)

            When("the plan is applied") {
                val application = outputs.apply(plan)

                Then("it reports the failed save before any output file changes") {
                    application shouldBe
                        OutputPlanApplication.NotStarted(
                            outputs.readState(),
                            PreparationFailure.LocalStateNotSaved(stateSaveFailure),
                        )
                }

                Then("it leaves every output file unchanged") {
                    outputs.readOutputs() shouldBe unchangedOutputs
                }
            }
        }
    }

    Given("a plan that defers the removal of a file that could not be inspected") {
        val accessError = LoadoutError.FileSystemError("Cannot access path: docs")
        val outputs = RecordedOutputs()
        val plan =
            outputs.plan(
                requested = emptyList(),
                dropped =
                listOf(DroppedOutputAction.DeferRemoval(droppedAgentsPath, outputs.previousDigest, accessError)),
            )

        When("the plan is applied") {
            val application = outputs.apply(plan).requireCompleted()

            Then("it reports the pending cleanup") {
                application.pendingCleanup.shouldContainExactly(PendingCleanup(droppedAgentsPath, accessError))
            }

            Then("it keeps the recorded digest") {
                outputs.readState().managedOutputs[droppedAgentsPath] shouldBe outputs.previousDigest
            }

            Then("it leaves the file in place") {
                outputs.readOutput(droppedAgentsPath) shouldBe PREVIOUS_CONTENT
            }
        }
    }

    Given("a plan that replaces two files and releases an edited one") {
        fun editedOutputs() = RecordedOutputs().apply { edit(droppedAgentsPath) }

        fun RecordedOutputs.releasePlan() =
            plan(
                requested = listOf(replace(agentsPath), replace(claudePath)),
                dropped = listOf(DroppedOutputAction.Release(droppedAgentsPath, ReleaseReason.Edited)),
            )

        val releasedOutputs = editedOutputs()

        When("the plan is applied") {
            releasedOutputs.apply(releasedOutputs.releasePlan())

            Then("it keeps the edited file") {
                releasedOutputs.readOutput(droppedAgentsPath) shouldBe EDITED_CONTENT
            }

            Then("it drops the record of the edited file") {
                releasedOutputs.readState().managedOutputs[droppedAgentsPath] shouldBe null
            }
        }

        Given("the second write fails") {
            val outputs = editedOutputs().apply { files.failOn(FileOperation.Replace, claudePath.value) }

            When("the plan is applied") {
                outputs.apply(outputs.releasePlan())

                Then("it keeps the record of the edited file") {
                    outputs.readState().managedOutputs[droppedAgentsPath] shouldBe outputs.previousDigest
                }
            }
        }
    }

    Given("a plan that adopts two edited output files") {
        fun editedOutputs() =
            RecordedOutputs().apply {
                edit(agentsPath)
                edit(claudePath)
            }

        fun RecordedOutputs.adoptionPlan() =
            plan(requested = listOf(adopt(agentsPath), adopt(claudePath)), dropped = removals())

        Given("the local state cannot be saved") {
            val outputs = editedOutputs().apply { files.failOn(FileOperation.Replace, stateFile) }

            When("the plan is applied") {
                outputs.apply(outputs.adoptionPlan())

                Then("it creates no backup") {
                    outputs.files.fileExists(backupDirectory) shouldBe false
                }
            }
        }

        Given("the second backup fails") {
            val claudeBackupPath = "$backupDirectory/CLAUDE.md.backup"
            val outputs = editedOutputs().apply { files.failOn(FileOperation.Copy, claudeBackupPath) }
            val outputsBefore = outputs.readOutputs()
            val stateBefore = outputs.readContent(stateFile)

            When("the plan is applied") {
                val application = outputs.apply(outputs.adoptionPlan())

                Then("it reports the failure and the completed backup") {
                    application shouldBe
                        OutputPlanApplication.NotStarted(
                            outputs.readState(),
                            PreparationFailure.OutputNotBackedUp(
                                path = claudePath,
                                cause =
                                OutputBackupFailure.CopyFailed(
                                    injectedFailure(FileOperation.Copy, claudeBackupPath)
                                ),
                                completedBackups = listOf(agentsBackup),
                            ),
                        )
                }

                Then("it leaves every output file unchanged") {
                    outputs.readOutputs() shouldBe outputsBefore
                }

                Then("it leaves the local state file unchanged") {
                    outputs.readContent(stateFile) shouldBe stateBefore
                }
            }
        }

        Given("the second file is edited again after the plan was made") {
            val outputs = editedOutputs()
            val plan = outputs.adoptionPlan()
            outputs.files.writeFile(claudePath.value, "Edited twice\n")
            val outputsBefore = outputs.readOutputs()

            When("the plan is applied") {
                val application = outputs.apply(plan)

                Then("it reports that the file changed and the completed backup") {
                    application.shouldBeInstanceOf<OutputPlanApplication.NotStarted>().failure shouldBe
                        PreparationFailure.OutputNotBackedUp(
                            path = claudePath,
                            cause = OutputBackupFailure.ChangedSinceInspection,
                            completedBackups = listOf(agentsBackup),
                        )
                }

                Then("it leaves every output file unchanged") {
                    outputs.readOutputs() shouldBe outputsBefore
                }
            }
        }

        Given("the second write fails") {
            val outputs = editedOutputs().apply { files.failOn(FileOperation.Replace, claudePath.value) }

            When("the plan is applied") {
                val application = outputs.apply(outputs.adoptionPlan()).requireInterrupted()

                Then("it still lists both backups") {
                    application.backups.map(CompletedBackup::backupPath).shouldContainExactly(
                        "$backupDirectory/AGENTS.md.backup",
                        "$backupDirectory/CLAUDE.md.backup",
                    )
                }
            }
        }
    }

    Given("a plan that adopts a file that already matches and replaces another") {
        fun matchingOutputs() = RecordedOutputs().apply { files.writeFile(agentsPath.value, GENERATED_CONTENT) }

        fun RecordedOutputs.matchingAdoptionPlan() =
            plan(
                requested = listOf(adopt(agentsPath, GENERATED_CONTENT), replace(claudePath)),
                dropped = removals(),
            )

        Given("the replacement fails") {
            val outputs = matchingOutputs().apply { files.failOn(FileOperation.Replace, claudePath.value) }

            When("the plan is applied") {
                val application = outputs.apply(outputs.matchingAdoptionPlan()).requireInterrupted()

                Then("it records the adopted file") {
                    outputs.readState().managedOutputs[agentsPath] shouldBe outputs.generatedDigest
                }

                Then("it lists no written files") {
                    application.writtenFiles.shouldBeEmpty()
                }
            }
        }
    }

    Given("a plan that creates an output file") {
        val newPath = OutputFilePath("docs/api/AGENTS.md")

        fun RecordedOutputs.creationPlan() =
            plan(
                requested = listOf(RequestedOutputAction.Create(newPath, CreationCause.NewlyRequested)),
                dropped = removals(),
            )

        val outputsWithNewFile = RecordedOutputs()

        When("the plan is applied") {
            outputsWithNewFile.apply(outputsWithNewFile.creationPlan())

            Then("it writes the file in a new directory") {
                outputsWithNewFile.readOutput(newPath) shouldBe GENERATED_CONTENT
            }
        }

        Given("another file appears at that path after the plan was made") {
            val outputs = RecordedOutputs()
            val plan = outputs.creationPlan()
            outputs.files.createDirectories("docs/api")
            outputs.edit(newPath)

            When("the plan is applied") {
                val application = outputs.apply(plan).requireInterrupted()

                Then("it reports that the path changed") {
                    application.failure shouldBe ChangeFailure.ChangedSinceInspection(newPath)
                }

                Then("it keeps the other file") {
                    outputs.readOutput(newPath) shouldBe EDITED_CONTENT
                }
            }
        }
    }

    Given("an unreadable local state") {
        fun unreadableOutputs() = RecordedOutputs().apply { files.writeFile(stateFile, UNREADABLE_STATE) }

        Given("a plan that creates an output file") {
            val newPath = OutputFilePath("GEMINI.md")

            fun RecordedOutputs.creationPlan() =
                plan(
                    requested = listOf(RequestedOutputAction.Create(newPath, CreationCause.NewlyRequested)),
                    dropped = emptyList(),
                )

            val recoveredOutputs = unreadableOutputs()

            When("the plan is applied") {
                val application = recoveredOutputs.apply(recoveredOutputs.creationPlan()).requireCompleted()

                Then("it copies the unreadable file") {
                    recoveredOutputs.readContent(stateBackupPath) shouldBe UNREADABLE_STATE
                }

                Then("it reports the copy") {
                    application.changes.backups.shouldContainExactly(
                        CompletedBackup.UnreadableLocalState(stateFile, stateBackupPath)
                    )
                }

                Then("it replaces the unreadable file") {
                    recoveredOutputs.readState() shouldBe
                        LocalLoadoutStateReading.Readable(
                            LocalLoadoutState(SELECTED_LOADOUT_NAME, mapOf(newPath to recoveredOutputs.generatedDigest))
                        )
                }
            }

            Given("the unreadable file cannot be copied") {
                val outputs = unreadableOutputs().apply { files.failOn(FileOperation.Copy, stateBackupPath) }

                When("the plan is applied") {
                    val application = outputs.apply(outputs.creationPlan())

                    Then("it names the unreadable file") {
                        application.shouldBeInstanceOf<OutputPlanApplication.NotStarted>().failure shouldBe
                            PreparationFailure.LocalStateNotBackedUp(
                                stateFile,
                                injectedFailure(FileOperation.Copy, stateBackupPath),
                            )
                    }

                    Then("it creates no output file") {
                        outputs.files.fileExists(newPath.value) shouldBe false
                    }

                    Then("it leaves the unreadable file in place") {
                        outputs.readContent(stateFile) shouldBe UNREADABLE_STATE
                    }
                }
            }

            Given("the write fails") {
                val outputs = unreadableOutputs().apply { files.failOn(FileOperation.Replace, newPath.value) }

                When("the plan is applied") {
                    outputs.apply(outputs.creationPlan())

                    Then("it leaves the unreadable file in place") {
                        outputs.readContent(stateFile) shouldBe UNREADABLE_STATE
                    }
                }
            }
        }

        Given("a plan that adopts two output files") {
            fun RecordedOutputs.adoptionPlan() =
                plan(
                    requested =
                    listOf(agentsPath, claudePath).map { path -> adopt(path, PREVIOUS_CONTENT) },
                    dropped = emptyList(),
                )

            Given("the second backup fails") {
                val outputs =
                    unreadableOutputs().apply { files.failOn(FileOperation.Copy, "$backupDirectory/CLAUDE.md.backup") }

                When("the plan is applied") {
                    val application = outputs.apply(outputs.adoptionPlan())

                    Then("it lists the copy of the unreadable file and the first backup") {
                        application.shouldBeInstanceOf<OutputPlanApplication.NotStarted>()
                            .failure.shouldBeInstanceOf<PreparationFailure.OutputNotBackedUp>()
                            .completedBackups.map(CompletedBackup::backupPath)
                            .shouldContainExactly(stateBackupPath, "$backupDirectory/AGENTS.md.backup")
                    }
                }
            }

            Given("the second write fails") {
                val outputs = unreadableOutputs().apply { files.failOn(FileOperation.Replace, claudePath.value) }

                When("the plan is applied") {
                    outputs.apply(outputs.adoptionPlan())

                    Then("it records the first file without a selection") {
                        outputs.readState() shouldBe
                            LocalLoadoutStateReading.Readable(
                                LocalLoadoutState(
                                    activeLoadoutName = null,
                                    managedOutputs = mapOf(agentsPath to outputs.generatedDigest),
                                )
                            )
                    }
                }
            }
        }
    }

    Given("a plan that changes neither the output files nor the local state") {
        val outputs = RecordedOutputs()
        val rendered = RenderedOutput(
            PREVIOUS_LOADOUT_NAME,
            fragmentCount = 1,
            content = PREVIOUS_CONTENT,
            digest = outputs.previousDigest,
            guidanceInjection = GuidanceInjection.Enabled
        )
        val plan =
            OutputPlan.Ready(
                rendered = rendered,
                localState = outputs.readState(),
                actions = OutputActions(outputPaths.map(RequestedOutputAction::Retain), dropped = emptyList()),
            )

        Given("the local state cannot be saved") {
            outputs.files.failOn(FileOperation.Replace, stateFile)

            When("the plan is applied") {
                val application = outputs.apply(plan)

                Then("it completes without saving the local state") {
                    application.shouldBeInstanceOf<OutputPlanApplication.Completed>()
                }
            }
        }
    }
})
