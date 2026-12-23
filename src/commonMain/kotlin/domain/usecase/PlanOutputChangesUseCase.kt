package domain.usecase

import domain.entity.ComposedOutput
import domain.entity.GitTracking
import domain.entity.LinkedFragmentSource
import domain.entity.LocalLoadoutStateReading
import domain.entity.OutputActions
import domain.entity.OutputConflict
import domain.entity.OutputPlan
import domain.entity.RenderedOutput
import domain.entity.RequestedOutputAction
import domain.entity.error.AdoptionRejection
import domain.entity.error.LoadoutError
import domain.entity.managedOutputs
import domain.entity.packaging.Result
import domain.entity.packaging.toNonEmptyListOrNull
import domain.policy.DroppedPathEvidence
import domain.policy.OutputFilePath
import domain.policy.RequestedPathEvidence
import domain.policy.chooseDroppedOutput
import domain.policy.chooseRequestedOutput
import domain.policy.rejectAdoption
import domain.repository.FileDigestRepository
import domain.repository.FileQueryRepository
import domain.repository.GitIndexRepository

data class PlanOutputChangesInput(
    val composedOutput: ComposedOutput,
    val requestedPaths: List<OutputFilePath>,
    val localState: LocalLoadoutStateReading,
    val adoptedPaths: Set<String>,
)

class PlanOutputChangesUseCase(
    private val fileQueryRepository: FileQueryRepository,
    private val fileDigestRepository: FileDigestRepository,
    private val gitIndexRepository: GitIndexRepository,
    private val findLinkedFragmentSources: FindLinkedFragmentSourcesUseCase,
    private val inspectOutputPath: InspectOutputPathUseCase,
) {
    operator fun invoke(input: PlanOutputChangesInput): Result<OutputPlan, LoadoutError> {
        val paths = input.requestedPaths.toSet() + input.localState.managedOutputs.keys

        return findLinkedFragmentSources(paths).flatMap { fragmentSources ->
            gitIndexRepository.findTracking(paths).flatMap { tracking ->
                val requestedEvidence = gatherRequestedEvidence(input, fragmentSources, tracking)
                val rejections = rejectAdoptions(input.adoptedPaths, requestedEvidence).toNonEmptyListOrNull()

                if (rejections == null) {
                    val droppedEvidence = gatherDroppedEvidence(input, fragmentSources, tracking)
                    Result.Success(choosePlan(input, requestedEvidence, droppedEvidence))
                } else {
                    Result.Error(LoadoutError.AdoptionsRejected(rejections))
                }
            }
        }
    }

    private fun gatherRequestedEvidence(
        input: PlanOutputChangesInput,
        fragmentSources: Map<OutputFilePath, LinkedFragmentSource>,
        tracking: GitTracking,
    ): List<RequestedPathEvidence> {
        val records = input.localState.managedOutputs

        return input.requestedPaths.map { path ->
            RequestedPathEvidence(
                path = path,
                indexPath = tracking.indexPathOf(path),
                fragmentSource = fragmentSources[path],
                occupant = inspectOutputPath(path),
                recordedDigest = records[path] ?: findAlias(path, records.keys)?.let(records::get),
                isAdopted = path.value in input.adoptedPaths,
            )
        }
    }

    private fun gatherDroppedEvidence(
        input: PlanOutputChangesInput,
        fragmentSources: Map<OutputFilePath, LinkedFragmentSource>,
        tracking: GitTracking,
    ): List<DroppedPathEvidence> =
        input.localState.managedOutputs
            .filterKeys { path -> path !in input.requestedPaths }
            .map { (path, recordedDigest) ->
                DroppedPathEvidence(
                    path = path,
                    indexPath = tracking.indexPathOf(path),
                    fragmentSource = fragmentSources[path],
                    occupant = inspectOutputPath(path),
                    recordedDigest = recordedDigest,
                    sameFileAsRequested = findAlias(path, input.requestedPaths),
                )
            }

    /** Finds the same file under a spelling that differs only by case, as macOS and Windows allow. */
    private fun findAlias(
        path: OutputFilePath,
        candidates: Collection<OutputFilePath>,
    ): OutputFilePath? =
        candidates.firstOrNull { candidate ->
            candidate.value.equals(path.value, ignoreCase = true) &&
                fileQueryRepository.isSameFile(candidate.value, path.value)
        }

    private fun choosePlan(
        input: PlanOutputChangesInput,
        requestedEvidence: List<RequestedPathEvidence>,
        droppedEvidence: List<DroppedPathEvidence>,
    ): OutputPlan {
        val rendered = render(input.composedOutput)
        val requestedOutputs = requestedEvidence.map { evidence -> chooseRequestedOutput(evidence, rendered.digest) }
        val conflicts = requestedOutputs.filterIsInstance<OutputConflict>().toNonEmptyListOrNull()
        val actions =
            OutputActions(
                requested = requestedOutputs.filterIsInstance<RequestedOutputAction>(),
                dropped = droppedEvidence.map(::chooseDroppedOutput),
            )

        return if (conflicts == null) {
            OutputPlan.Ready(rendered, input.localState, actions)
        } else {
            OutputPlan.Blocked(rendered, input.localState, conflicts, withheldActions = actions)
        }
    }

    private fun render(composedOutput: ComposedOutput): RenderedOutput {
        val content = composedOutput.toFileContent()

        return RenderedOutput(composedOutput.loadoutName, content, fileDigestRepository.digestContent(content))
    }
}

private fun GitTracking.indexPathOf(path: OutputFilePath): String? =
    when (this) {
        GitTracking.OutsideRepository -> null
        is GitTracking.InsideRepository -> trackedPaths[path]
    }

private fun rejectAdoptions(
    adoptedPaths: Set<String>,
    requestedEvidence: List<RequestedPathEvidence>,
): List<AdoptionRejection> {
    val requestedPaths = requestedEvidence.map { evidence -> evidence.path.value }.toSet()

    return (adoptedPaths - requestedPaths).map(AdoptionRejection::NotAnOutputFile) +
        requestedEvidence.filter(RequestedPathEvidence::isAdopted).mapNotNull(::rejectAdoption)
}
