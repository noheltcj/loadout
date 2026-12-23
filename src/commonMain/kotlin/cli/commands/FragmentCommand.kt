package cli.commands

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context

class FragmentCommand : CliktCommand(name = "fragment") {
    override fun help(context: Context): String = "Copy fragments, link them to loadouts, or unlink them"

    override fun run() = Unit
}
