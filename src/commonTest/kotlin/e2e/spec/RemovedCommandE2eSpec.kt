@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import e2e.support.E2eBehaviorSuite
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.firstFragmentPath
import e2e.support.givenInitializedRepositoryHasLinkedFragment
import e2e.support.requireLoadout
import e2e.support.shouldContainInStderr
import e2e.support.shouldHaveExitCode
import io.kotest.matchers.shouldBe

private data class RemovedCommandCase(
    val name: String,
    val option: String,
    val replacement: String,
    val typo: String,
)

private val removedCommands =
    listOf(
        RemovedCommandCase(name = "add", option = "--to", replacement = "loadout fragment link", typo = "addd"),
        RemovedCommandCase(name = "link", option = "--to", replacement = "loadout fragment link", typo = "linkk"),
        RemovedCommandCase(name = "unlink", option = "--from", replacement = "loadout fragment unlink", typo = "unlnk"),
    )

class RemovedCommandE2eSpec : E2eBehaviorSuite({
    context("removed command spec") {
        action("loadout is run with --from") {
            val execution by memoizedAction("--from", "default")

            then("it rejects --from without pointing to the removed option") {
                execution.result.shouldContainInStderr("no such option --from\n")
            }
        }

        action("loadout remove is run with -from") {
            val execution by memoizedAction("remove", "-from", "default", firstFragmentPath)

            then("it rejects -f without suggesting the removed option") {
                execution.result.shouldContainInStderr("no such option -f\n")
            }
        }

        given("an initialized repository with a linked fragment") {
            val linkedFragment: ScenarioSeed = { givenInitializedRepositoryHasLinkedFragment() }

            removedCommands.forEach { command ->
                action("loadout ${command.name} is run with ${command.option}") {
                    val execution by memoizedAction(
                        command.name,
                        firstFragmentPath,
                        command.option,
                        "default",
                        seed = linkedFragment,
                    )

                    then("it names ${command.replacement}") {
                        execution.result.shouldContainInStderr(
                            "'loadout ${command.name}' has been replaced by '${command.replacement}'.\n"
                        )
                    }

                    then("it prints the command to run instead") {
                        execution.result.shouldContainInStderr(
                            "Run: ${command.replacement} $firstFragmentPath ${command.option} default\n"
                        )
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }

                action("loadout ${command.name} is run without arguments") {
                    val execution by memoizedAction(command.name, seed = linkedFragment)

                    then("it points to the help of ${command.replacement}") {
                        execution.result.shouldContainInStderr("Run: ${command.replacement} --help\n")
                    }
                }

                action("loadout is run with the misspelled command ${command.typo}") {
                    val execution by memoizedAction(command.typo, seed = linkedFragment)

                    then("it does not suggest a removed command") {
                        execution.result.shouldContainInStderr("no such subcommand ${command.typo}\n")
                    }
                }
            }

            action("loadout link is run with a path that has a space") {
                val execution by memoizedAction(
                    "link",
                    "fragments/code review.md",
                    "--to",
                    "default",
                    seed = linkedFragment
                )

                then("it quotes the path in the command to run instead") {
                    execution.result.shouldContainInStderr(
                        "Run: loadout fragment link 'fragments/code review.md' --to default\n"
                    )
                }
            }

            action("loadout link is run with a path that starts with an at sign") {
                val execution by memoizedAction("link", "@$firstFragmentPath", "--to", "default", seed = linkedFragment)

                then("it prints the path as it was typed") {
                    execution.result.shouldContainInStderr(
                        "Run: loadout fragment link @$firstFragmentPath --to default\n"
                    )
                }
            }

            action("loadout link is run with a dashed path after the end of the options") {
                val execution by memoizedAction("link", "--to=default", "--", "-notes.md", seed = linkedFragment)

                then("it ends the options before the path in the command to run instead") {
                    execution.result.shouldContainInStderr(
                        "Run: loadout fragment link --to=default -- -notes.md\n"
                    )
                }
            }

            action("loadout link is run with more than one --") {
                val execution by memoizedAction("link", "notes.md", "--", "a", "--", "b", seed = linkedFragment)

                then("it prints every -- where it was typed") {
                    execution.result.shouldContainInStderr("Run: loadout fragment link notes.md -- a -- b\n")
                }
            }

            action("loadout remove is run with --from and a dashed path after the end of the options") {
                val execution by memoizedAction("remove", "--from", "default", "--", "-notes.md", seed = linkedFragment)

                then("it ends the options before the path in the command to run instead") {
                    execution.result.shouldContainInStderr(
                        "Run: loadout fragment unlink --from default -- -notes.md\n"
                    )
                }
            }

            action("loadout remove is run with --from but no loadout") {
                val execution by memoizedAction("remove", firstFragmentPath, "--from", seed = linkedFragment)

                then("it prints the command to run instead as it was typed") {
                    execution.result.shouldContainInStderr("Run: loadout fragment unlink $firstFragmentPath --from\n")
                }
            }

            action("loadout remove is run with --from") {
                val execution by memoizedCapturedExecution(
                    seed = linkedFragment,
                    capture = { requireLoadout("default") },
                ) { _ ->
                    runCommand("remove", firstFragmentPath, "--from", "default")
                }

                then("it names loadout fragment unlink") {
                    execution.result.shouldContainInStderr(
                        "'loadout remove <path> --from <loadout>' has been replaced by 'loadout fragment unlink'.\n"
                    )
                }

                then("it prints the command to run instead") {
                    execution.result.shouldContainInStderr(
                        "Run: loadout fragment unlink $firstFragmentPath --from default\n"
                    )
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }

                then("it leaves the loadout unchanged") {
                    execution.scenario.requireLoadout("default") shouldBe execution.captured
                }
            }
        }
    }
})
