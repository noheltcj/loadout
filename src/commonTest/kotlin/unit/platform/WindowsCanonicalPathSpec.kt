@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.platform

import data.platform.plainWindowsPath
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class WindowsCanonicalPathSpec : BehaviorSpec({
    mapOf(
        "a verbatim path on a drive" to ("""\\?\C:\repo\docs""" to "C:/repo/docs"),
        "a verbatim path on a network share" to ("""\\?\UNC\server\share\docs""" to "//server/share/docs"),
        "a path without a prefix" to ("""C:\repo""" to "C:/repo"),
    ).forEach { (description, case) ->
        val (verbatimPath, expectedPath) = case

        Given(description) {
            When("it is restated as a plain path") {
                val plainPath = plainWindowsPath(verbatimPath)

                Then("it is $expectedPath") {
                    plainPath shouldBe expectedPath
                }
            }
        }
    }
})
