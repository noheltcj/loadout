package cli

import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.output.MordantHelpFormatter
import com.github.ajalt.mordant.rendering.Whitespace
import com.github.ajalt.mordant.rendering.Widget
import com.github.ajalt.mordant.widgets.Text

/** The default formatter joins the epilog's lines and drops their indentation. */
class PreformattedEpilogHelpFormatter(context: Context) : MordantHelpFormatter(context) {
    override fun renderEpilog(epilog: String): Widget = Text(epilog, whitespace = Whitespace.PRE_WRAP)
}
