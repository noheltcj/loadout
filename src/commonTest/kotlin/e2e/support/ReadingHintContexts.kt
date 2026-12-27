package e2e.support

const val READING_GUIDANCE_OPENING = "Browse with `loadout read <file>`."
const val READING_GUIDANCE =
    "$READING_GUIDANCE_OPENING Repeat `--section 'Exact Title'` per file for relevant sections and prerequisites. " +
        "Update authored indexes when headings change."

/** The parts of the injected guidance, in the order a generated file has them. */
enum class GuidancePart(val opening: String) {
    Usage(usageGuidanceOpening),
    DocumentationReading(READING_GUIDANCE_OPENING),
}

fun E2eScenario.givenIndexedDocsAreOn() {
    requireSetupCommand("config", "--indexed-docs", "on")
}
