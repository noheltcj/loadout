package domain.entity

import domain.policy.GENERATED_OUTPUT_HEADER

data class ComposedOutput(
    val loadoutName: String,
    val content: String,
    val fragmentCount: Int,
) {
    fun toFileContent(): String =
        buildString {
            appendLine(GENERATED_OUTPUT_HEADER)
            appendLine("<!-- Loadout: $loadoutName -->")
            appendLine("<!-- Fragments: $fragmentCount -->")
            appendLine()
            append(content)
        }
}
