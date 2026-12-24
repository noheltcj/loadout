@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.usecase

import data.repository.FileBasedLoadoutRepository
import data.repository.Sha256FileDigestRepository
import data.serialization.JsonSerializer
import domain.entity.CreationCause
import domain.entity.DroppedOutputAction
import domain.entity.GitTracking
import domain.entity.LocalLoadoutState
import domain.entity.LocalLoadoutStateReading
import domain.entity.OutputPlan
import domain.entity.RenderedOutput
import domain.entity.RepositorySettings
import domain.entity.RequestedOutputAction
import domain.entity.error.AdoptionRejection
import domain.entity.error.LoadoutError
import domain.entity.packaging.NonEmptyList
import domain.entity.packaging.Result
import domain.entity.recordsBeforeRemovals
import domain.guidance.GuidanceInjection
import domain.policy.GENERATED_OUTPUT_HEADER
import domain.policy.OutputFilePath
import domain.policy.repairRepositorySettings
import domain.repository.GitIndexRepository
import domain.settings.RepositorySettingsReading
import domain.usecase.ActivationContext
import domain.usecase.FindLinkedFragmentSourcesUseCase
import domain.usecase.InspectOutputPathUseCase
import domain.usecase.OutputFilesResolution
import domain.usecase.OutputFilesSource
import domain.usecase.PlanOutputChangesInput
import domain.usecase.PlanOutputChangesUseCase
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import unit.policy.loadoutFileLocations
import unit.support.FileOperation
import unit.support.InMemoryFileRepository

private const val LOADOUT_NAME = "team"
private const val GENERATED_CONTENT = "$GENERATED_OUTPUT_HEADER\n\nGuidance"
private const val HAND_WRITTEN_CONTENT = "# Team guidance\n"

private val uppercasePath = OutputFilePath("AGENTS.md")
private val lowercasePath = OutputFilePath("agents.md")

private class FixedGitIndexRepository(private val tracking: GitTracking) : GitIndexRepository {
    override fun findTracking(paths: Set<OutputFilePath>): Result<GitTracking, LoadoutError> = Result.Success(tracking)
}

private class PlannerSeed(
    val files: InMemoryFileRepository,
    val tracking: GitTracking = GitTracking.OutsideRepository,
) {
    private val fileDigestRepository = Sha256FileDigestRepository(files)

    val generatedDigest = fileDigestRepository.digestContent(GENERATED_CONTENT)

    private val rendered =
        RenderedOutput(
            LOADOUT_NAME,
            fragmentCount = 1,
            content = GENERATED_CONTENT,
            digest = generatedDigest,
            guidanceInjection = GuidanceInjection.Enabled,
        )

    val localState =
        LocalLoadoutStateReading.Readable(
            LocalLoadoutState(
                activeLoadoutName = LOADOUT_NAME,
                managedOutputs = mapOf(uppercasePath to generatedDigest),
            )
        )

    fun plan(
        requestedPaths: List<OutputFilePath>,
        adoptedPaths: Set<String> = emptySet(),
    ): Result<OutputPlan, LoadoutError> =
        PlanOutputChangesUseCase(
            fileQueryRepository = files,
            gitIndexRepository = FixedGitIndexRepository(tracking),
            findLinkedFragmentSources =
            FindLinkedFragmentSourcesUseCase(
                loadoutRepository =
                FileBasedLoadoutRepository(
                    fileQueryRepository = files,
                    fileMutationRepository = files,
                    serializer = JsonSerializer(),
                    loadoutsDirectory = loadoutFileLocations.loadoutsDirectory,
                ),
                fileQueryRepository = files,
            ),
            inspectOutputPath = InspectOutputPathUseCase(files, fileDigestRepository),
        )(PlanOutputChangesInput(rendered, contextRequesting(requestedPaths), localState, adoptedPaths))
}

private fun contextRequesting(requestedPaths: List<OutputFilePath>): ActivationContext =
    ActivationContext(
        repositorySettings =
        RepositorySettingsReading.Readable(
            repairRepositorySettings(
                RepositorySettings(outputFiles = requestedPaths.map(OutputFilePath::value)),
                loadoutFileLocations,
            )
        ),
        outputFiles =
        OutputFilesResolution(
            outputFiles = requestedPaths,
            source = OutputFilesSource.RepositorySetting,
            generalUserSettingsWarnings = emptyList(),
            repositorySpecificUserSettingsWarnings = emptyList(),
        ),
    )

private fun Result<OutputPlan, LoadoutError>.requireReadyPlan(): OutputPlan.Ready =
    shouldBeInstanceOf<Result.Success<OutputPlan>>().value.shouldBeInstanceOf<OutputPlan.Ready>()

class PlanOutputChangesSpec : BehaviorSpec({
    Given("a recorded output file AGENTS.md") {
        fun recordedAgentsFile() = PlannerSeed(InMemoryFileRepository(mapOf(uppercasePath.value to GENERATED_CONTENT)))

        Given("agents.md names the same file") {
            val seed = recordedAgentsFile().apply { files.addAlias(lowercasePath.value, uppercasePath.value) }

            When("changes are planned for agents.md") {
                val plan = seed.plan(requestedPaths = listOf(lowercasePath))

                Then("it retains the file under the requested spelling") {
                    plan.requireReadyPlan().actions.requested shouldBe
                        listOf(RequestedOutputAction.Retain(lowercasePath))
                }

                Then("it forgets the previous spelling") {
                    plan.requireReadyPlan().actions.dropped shouldBe
                        listOf(DroppedOutputAction.Forget(uppercasePath))
                }
            }
        }

        Given("agents.md names a different path") {
            val seed = recordedAgentsFile()

            When("changes are planned for agents.md") {
                val plan = seed.plan(requestedPaths = listOf(lowercasePath))

                Then("it creates agents.md") {
                    plan.requireReadyPlan().actions.requested shouldBe
                        listOf(RequestedOutputAction.Create(lowercasePath, CreationCause.NewlyRequested))
                }

                Then("it removes AGENTS.md") {
                    plan.requireReadyPlan().actions.dropped shouldBe
                        listOf(DroppedOutputAction.Remove(uppercasePath, seed.generatedDigest))
                }
            }
        }

        Given("AGENTS.md cannot be read") {
            val seed = recordedAgentsFile().apply { files.failOn(FileOperation.Read, uppercasePath.value) }

            When("changes are planned for CLAUDE.md") {
                val plan = seed.plan(requestedPaths = listOf(OutputFilePath("CLAUDE.md")))

                Then("it defers the removal of AGENTS.md") {
                    plan.requireReadyPlan().actions.dropped.single()
                        .shouldBeInstanceOf<DroppedOutputAction.DeferRemoval>()
                }

                Then("it keeps the record of AGENTS.md") {
                    plan.requireReadyPlan().recordsBeforeRemovals()[uppercasePath] shouldBe seed.generatedDigest
                }
            }
        }
    }

    Given("requested paths that are tracked, absent, and already managed") {
        val trackedPath = OutputFilePath("TRACKED.md")
        val absentPath = OutputFilePath("ABSENT.md")
        val seed =
            PlannerSeed(
                files =
                InMemoryFileRepository(
                    mapOf(trackedPath.value to HAND_WRITTEN_CONTENT, uppercasePath.value to GENERATED_CONTENT)
                ),
                tracking = GitTracking.InsideRepository(mapOf(trackedPath to trackedPath.value)),
            )

        When("all of them and an unrelated path are adopted") {
            val plan =
                seed.plan(
                    requestedPaths = listOf(trackedPath, absentPath, uppercasePath),
                    adoptedPaths = setOf("README.md", trackedPath.value, absentPath.value, uppercasePath.value),
                )

            Then("it reports every rejection together") {
                plan shouldBe
                    Result.Error(
                        LoadoutError.AdoptionsRejected(
                            rejections =
                            NonEmptyList(
                                first = AdoptionRejection.NotAnOutputFile("README.md"),
                                rest =
                                listOf(
                                    AdoptionRejection.TrackedByGit(trackedPath.value),
                                    AdoptionRejection.Absent(absentPath.value),
                                    AdoptionRejection.AlreadyManaged(uppercasePath.value),
                                ),
                            ),
                            repositorySettingsWarnings = emptyList(),
                            userSettingsWarnings = emptyList(),
                            layerToRepair = null,
                        )
                    )
            }
        }
    }
})
