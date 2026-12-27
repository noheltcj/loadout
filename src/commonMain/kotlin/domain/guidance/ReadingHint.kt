package domain.guidance

import domain.entity.packaging.NonEmptyList
import domain.policy.SettingsLayer
import domain.settings.EffectiveSettings
import domain.settings.readableSettings

/** Whether generated files tell agents how to read indexed documents, and why not if they don't. */
sealed interface ReadingHint {
    data object Included : ReadingHint

    data object IndexedDocsOff : ReadingHint

    data class Suppressed(val suppressedBy: NonEmptyList<SettingsLayer>) : ReadingHint

    data class Unknown(val unreadableLayers: NonEmptyList<SettingsLayer>) : ReadingHint
}

/** The hint is part of the injected guidance, so any setting that turns the guidance off suppresses it. */
val EffectiveSettings.readingHint: ReadingHint
    get() =
        if (repositorySettings.readableSettings?.indexedDocs == false) {
            ReadingHint.IndexedDocsOff
        } else {
            when (val guidanceInjection = guidanceInjection) {
                // Injection is only enabled when both layers are readable, so indexed documents are on here.
                GuidanceInjection.Enabled -> ReadingHint.Included
                is GuidanceInjection.Disabled -> ReadingHint.Suppressed(guidanceInjection.disabledBy)
                is GuidanceInjection.Unknown -> ReadingHint.Unknown(guidanceInjection.unreadableLayers)
            }
        }
