@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import e2e.support.E2eBehaviorSuite
import e2e.support.action
import e2e.support.shouldContainInOutput
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveExitCode
import io.kotest.matchers.string.shouldNotContain

class ParserE2eSpec : E2eBehaviorSuite({
    context("parser spec") {
        action("loadout is run with an invalid subcommand") {
            val execution by memoizedAction("wat")

            then("it exits with result 1") {
                execution.result.shouldHaveExitCode(1)
            }

            then("it outputs the parser error") {
                execution.result.shouldContainInOutput("no such subcommand")
            }

            then("it suggests help or usage") {
                execution.result.shouldContainInOutput("Usage:")
            }
        }

        action("loadout is run with the misspelled subcommand synk") {
            val execution by memoizedAction("synk")

            then("it suggests sync") {
                execution.result.shouldContainInOutput("Did you mean sync?")
            }
        }

        action("loadout is run with --help") {
            val execution by memoizedAction("--help")

            then("it shows how to add a fragment to a loadout") {
                execution.result.shouldContainInStdout("loadout fragment link fragments/testing.md --to default\n")
            }

            then("it omits the removed commands") {
                execution.result.stdout shouldNotContain Regex("(?m)^ +(add|link|unlink)\\b")
            }
        }

        action("loadout use is run without a loadout name") {
            val execution by memoizedAction("use")

            then("it exits with result 1") {
                execution.result.shouldHaveExitCode(1)
            }

            then("it outputs usage guidance") {
                execution.result.shouldContainInOutput("Usage:")
            }
        }

        action("loadout init is run with an invalid --mode value") {
            val execution by memoizedAction("init", "--mode", "invalid")

            then("it exits with result 1") {
                execution.result.shouldHaveExitCode(1)
            }

            then("it outputs the allowed mode values") {
                execution.result.shouldContainInOutput("SHARED, LOCAL")
            }
        }
    }
})
