package domain.usecase

import domain.entity.ComposedOutput
import domain.entity.RenderedOutput
import domain.guidance.GuidanceInjection
import domain.guidance.InjectedGuidanceInput
import domain.guidance.ReadingHint
import domain.guidance.composeInjectedGuidance
import domain.guidance.guidanceInjection
import domain.guidance.readingHint
import domain.policy.GENERATED_OUTPUT_HEADER
import domain.repository.FileDigestRepository
import domain.settings.EffectiveSettings

data class RenderLoadoutOutputInput(
    val composedOutput: ComposedOutput,
    val settings: EffectiveSettings,
)

/** The only source of an output file's text. Previews, digests and character counts must all use its result. */
class RenderLoadoutOutputUseCase(
    private val fileDigestRepository: FileDigestRepository,
) {
    operator fun invoke(input: RenderLoadoutOutputInput): RenderedOutput {
        val composedOutput = input.composedOutput
        val guidanceInjection = input.settings.guidanceInjection
        val content =
            listOfNotNull(
                composedOutput.describeHeader(),
                composeEnabledGuidance(guidanceInjection, input),
                composedOutput.content.takeIf(String::isNotEmpty),
            ).joinToString("\n\n")

        return RenderedOutput(
            loadoutName = composedOutput.loadoutName,
            fragmentCount = composedOutput.fragmentCount,
            content = content,
            digest = fileDigestRepository.digestContent(content),
            guidanceInjection = guidanceInjection,
        )
    }

    private fun composeEnabledGuidance(
        guidanceInjection: GuidanceInjection,
        input: RenderLoadoutOutputInput,
    ): String? =
        when (guidanceInjection) {
            GuidanceInjection.Enabled ->
                composeInjectedGuidance(
                    InjectedGuidanceInput(
                        loadoutName = input.composedOutput.loadoutName,
                        fragmentsHome = input.settings.repositorySettings.fragmentsHome,
                        indexedDocs = input.settings.readingHint == ReadingHint.Included,
                    )
                )

            is GuidanceInjection.Disabled,
            is GuidanceInjection.Unknown,
            -> null
        }
}

private fun ComposedOutput.describeHeader(): String =
    listOf(
        GENERATED_OUTPUT_HEADER,
        "<!-- Loadout: $loadoutName -->",
        "<!-- Fragments: $fragmentCount -->",
    ).joinToString("\n")
