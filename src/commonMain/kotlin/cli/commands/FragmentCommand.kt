package cli.commands

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context

class FragmentCommand : CliktCommand(name = COMMAND_NAME) {
    override fun help(context: Context): String = "Copy fragments, link them to loadouts, or unlink them"

    override fun run() = Unit

    companion object {
        const val COMMAND_NAME = "fragment"
    }
}
