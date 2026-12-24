package cli.commands.extension

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.terminal
import domain.policy.affectsGeneratedText
import domain.usecase.LoadoutOutputPreview

fun CliktCommand.echoLoadoutOutputPreview(preview: LoadoutOutputPreview) {
    echoRepositorySettingsWarnings(preview.repositorySettingsWarnings.filter { it.affectsGeneratedText })
    echoUserSettingsWarnings(preview.userSettingsWarnings.filter { it.affectsGeneratedText })
    echoOmittedGuidance(preview.rendered.guidanceInjection)
    printExactly(preview.rendered.content)
}

/** `echo` would expand tabs, rewrite escape sequences and add a newline. */
fun CliktCommand.printExactly(content: String) {
    terminal.rawPrint(content)
}
