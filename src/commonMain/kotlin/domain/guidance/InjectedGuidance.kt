package domain.guidance

import domain.policy.FragmentsHomeReading

data class InjectedGuidanceInput(
    val loadoutName: String,
    val fragmentsHome: FragmentsHomeReading,
    val indexedDocs: Boolean,
)

/** Every session reads this text, so keep it short. Changing it makes every generated file out of date. */
fun composeInjectedGuidance(input: InjectedGuidanceInput): String =
    listOfNotNull(
        describeUsage(input),
        DOCUMENTATION_READING.takeIf { input.indexedDocs },
    ).joinToString("\n\n")

private const val DOCUMENTATION_READING =
    "Browse with `loadout read <file>`. " +
        "Repeat `--section 'Exact Title'` per file for relevant sections and prerequisites. " +
        "Update authored indexes when headings change."

private fun describeUsage(input: InjectedGuidanceInput): String {
    val fragmentLocation =
        when (val fragmentsHome = input.fragmentsHome) {
            is FragmentsHomeReading.Known -> " in `${fragmentsHome.path}/`"
            FragmentsHomeReading.Unknown -> ""
        }

    return "Loadout generates this file. Edit the source fragment$fragmentLocation. " +
        "Link new fragments with `loadout fragment link <path> --to ${input.loadoutName}`. " +
        "Run `loadout sync` after edits. Skip rereading instructions you already have."
}
