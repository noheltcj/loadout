@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package e2e.spec

import e2e.support.E2eBehaviorSuite
import e2e.support.HEADINGLESS_NOTES_PATH
import e2e.support.INDEXED_GUIDE_CI_SECTION
import e2e.support.INDEXED_GUIDE_INDEX_SECTION
import e2e.support.INDEXED_GUIDE_LOCAL_RANGE
import e2e.support.INDEXED_GUIDE_LOCAL_SECTION
import e2e.support.INDEXED_GUIDE_PATH
import e2e.support.INDEXED_GUIDE_RELEASE_RANGE
import e2e.support.INDEXED_GUIDE_RELEASE_SECTION
import e2e.support.OUTLINED_GUIDE
import e2e.support.OUTLINED_GUIDE_OUTLINE
import e2e.support.OUTLINED_GUIDE_PATH
import e2e.support.REPEATED_EXAMPLES_FIRST_RANGE
import e2e.support.REPEATED_EXAMPLES_OUTLINE
import e2e.support.REPEATED_EXAMPLES_SECOND_RANGE
import e2e.support.REPEATED_EXAMPLES_SECTION
import e2e.support.SOURCE_FILE_PATH
import e2e.support.ScenarioSeed
import e2e.support.action
import e2e.support.andThen
import e2e.support.givenGitRepositoryExists
import e2e.support.givenGuideHasFencedIndexExample
import e2e.support.givenGuideHasUnclosedFence
import e2e.support.givenGuideRepeatsExamplesSection
import e2e.support.givenHeadinglessNotesExist
import e2e.support.givenIndexedGuideExists
import e2e.support.givenIndexedGuideHasSecondIndex
import e2e.support.givenOutlinedGuideExists
import e2e.support.givenSourceFileExists
import e2e.support.shouldContainInStderr
import e2e.support.shouldContainInStdout
import e2e.support.shouldHaveExitCode
import io.kotest.matchers.collections.shouldContainInOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain

class ReadE2eSpec : E2eBehaviorSuite({
    context("loadout read spec") {
        action("loadout read is run with --help") {
            val execution by memoizedAction("read", "--help")

            then("it describes the index format") {
                execution.result.shouldContainInStdout("| Section | Use When | Prerequisites |")
            }

            then("it shows the lines of an outline") {
                execution.result.stdout.lines().map(String::trim) shouldContainInOrder
                    listOf("3:30 ## Local", "12:30 ### Examples")
            }

            then("it shows how to select a section from an outline") {
                execution.result.shouldContainInStdout("loadout read docs/deployment.md --section Local")
            }

            then("it shows the header before each separate part") {
                execution.result.shouldContainInStdout("@@ lines 3:30 @@")
            }

            then("it explains how to recover from an unclosed fence") {
                execution.result.shouldContainInStdout("Unclosed code fence")
            }
        }

        val repository: ScenarioSeed = { givenGitRepositoryExists() }

        given("a repository with an indexed document") {
            val indexedDocument: ScenarioSeed = repository.andThen { givenIndexedGuideExists() }

            action("loadout read is run without bounds") {
                val execution by memoizedAction("read", INDEXED_GUIDE_PATH, seed = indexedDocument)

                then("it prints exactly the Index section") {
                    execution.result.stdout shouldBe INDEXED_GUIDE_INDEX_SECTION
                }
            }

            action("loadout read is run with one --section") {
                val execution by memoizedAction(
                    "read",
                    INDEXED_GUIDE_PATH,
                    "--section",
                    "Local",
                    seed = indexedDocument,
                )

                then("it prints exactly the section") {
                    execution.result.stdout shouldBe INDEXED_GUIDE_LOCAL_SECTION
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }
            }

            action("loadout read is run with two -s bounds in reverse order for sections with another between them") {
                val execution by memoizedAction(
                    "read",
                    INDEXED_GUIDE_PATH,
                    "-s",
                    "Release",
                    "-s",
                    "Local",
                    seed = indexedDocument,
                )

                then("it prints both sections in document order") {
                    execution.result.stdout.lines().filterNot(::isRangeMarker).joinToString("\n") shouldBe
                        INDEXED_GUIDE_LOCAL_SECTION + INDEXED_GUIDE_RELEASE_SECTION
                }

                then("it precedes each section with a marker in the form --lines accepts") {
                    execution.result.stdout shouldBe
                        "@@ lines $INDEXED_GUIDE_LOCAL_RANGE @@\n$INDEXED_GUIDE_LOCAL_SECTION" +
                        "@@ lines $INDEXED_GUIDE_RELEASE_RANGE @@\n$INDEXED_GUIDE_RELEASE_SECTION"
                }
            }

            action("loadout read is run with two --section bounds for sections that follow one another") {
                val execution by memoizedAction(
                    "read",
                    INDEXED_GUIDE_PATH,
                    "--section",
                    "Local",
                    "--section",
                    "CI",
                    seed = indexedDocument,
                )

                then("it prints both sections as one range with no marker") {
                    execution.result.stdout shouldBe INDEXED_GUIDE_LOCAL_SECTION + INDEXED_GUIDE_CI_SECTION
                }
            }

            action("loadout read is run with a --section and an adjacent --lines range") {
                val execution by memoizedAction(
                    "read",
                    INDEXED_GUIDE_PATH,
                    "--section",
                    "Local",
                    "--lines",
                    "18:18",
                    seed = indexedDocument,
                )

                then("it prints both as one range") {
                    execution.result.stdout shouldBe "$INDEXED_GUIDE_LOCAL_SECTION## CI\n"
                }
            }

            action("loadout read is run with one existing and one missing --section") {
                val execution by memoizedAction(
                    "read",
                    INDEXED_GUIDE_PATH,
                    "--section",
                    "Local",
                    "--section",
                    "Rollback",
                    seed = indexedDocument,
                )

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }

                then("it prints nothing to stdout") {
                    execution.result.stdout shouldBe ""
                }

                then("it names the missing title on stderr") {
                    execution.result.shouldContainInStderr("Rollback")
                }
            }

            given("a second Index heading") {
                val secondIndex = indexedDocument.andThen { givenIndexedGuideHasSecondIndex() }

                action("loadout read is run without bounds") {
                    val execution by memoizedAction("read", INDEXED_GUIDE_PATH, seed = secondIndex)

                    then("it reports the ambiguous index with both matching ranges") {
                        execution.result.shouldContainInStderr("Index", "3:9", "26:28")
                    }

                    then("it prints nothing to stdout") {
                        execution.result.stdout shouldBe ""
                    }
                }

                action("loadout read is run with a missing --section") {
                    val execution by memoizedAction(
                        "read",
                        INDEXED_GUIDE_PATH,
                        "--section",
                        "Rollback",
                        seed = secondIndex,
                    )

                    then("it suggests reading either index by its line range") {
                        execution.result.shouldContainInStderr("--lines 3:9 or --lines 26:28\n")
                    }
                }
            }
        }

        given("a Markdown document with headings and no Index") {
            val outlinedDocument: ScenarioSeed = repository.andThen { givenOutlinedGuideExists() }

            action("loadout read is run without bounds") {
                val execution by memoizedAction("read", OUTLINED_GUIDE_PATH, seed = outlinedDocument)

                then("it prints only heading ranges, levels and titles in document order") {
                    execution.result.stdout shouldBe OUTLINED_GUIDE_OUTLINE
                }

                then("it exits with result 0") {
                    execution.result.shouldHaveExitCode(0)
                }

                then("it leaves the document unchanged") {
                    execution.scenario.readWorkspaceFile(OUTLINED_GUIDE_PATH) shouldBe OUTLINED_GUIDE
                }
            }

            action("loadout read is run with --section Index") {
                val execution by memoizedAction(
                    "read",
                    OUTLINED_GUIDE_PATH,
                    "--section",
                    "Index",
                    seed = outlinedDocument,
                )

                then("it reports the missing title") {
                    execution.result.shouldContainInStderr("'Index' not found")
                }

                then("it suggests reading the document without options") {
                    execution.result.shouldContainInStderr("Read the document without options")
                }
            }

            given("two sections have the same title") {
                val repeatedTitle = outlinedDocument.andThen { givenGuideRepeatsExamplesSection() }

                action("loadout read is run without bounds") {
                    val execution by memoizedAction("read", OUTLINED_GUIDE_PATH, seed = repeatedTitle)

                    then("it lists both sections with their distinct ranges") {
                        execution.result.stdout shouldBe REPEATED_EXAMPLES_OUTLINE
                    }
                }

                action("loadout read is run with --section for that title") {
                    val execution by memoizedAction(
                        "read",
                        OUTLINED_GUIDE_PATH,
                        "--section",
                        "Examples",
                        seed = repeatedTitle,
                    )

                    then("it suggests the matching line ranges on stderr") {
                        execution.result.shouldContainInStderr(
                            "--lines $REPEATED_EXAMPLES_FIRST_RANGE",
                            "--lines $REPEATED_EXAMPLES_SECOND_RANGE",
                        )
                    }
                }

                action("loadout read is run with --lines for the second range") {
                    val execution by memoizedAction(
                        "read",
                        OUTLINED_GUIDE_PATH,
                        "--lines",
                        REPEATED_EXAMPLES_SECOND_RANGE,
                        seed = repeatedTitle,
                    )

                    then("it prints exactly the second section") {
                        execution.result.stdout shouldBe REPEATED_EXAMPLES_SECTION
                    }
                }
            }

            given("a fenced example contains an Index heading") {
                val fencedIndex = outlinedDocument.andThen { givenGuideHasFencedIndexExample() }

                action("loadout read is run without bounds") {
                    val execution by memoizedAction("read", OUTLINED_GUIDE_PATH, seed = fencedIndex)

                    then("it omits the example heading from the outline") {
                        execution.result.stdout shouldBe
                            "1:17 # Testing\n3:10 ## Local\n7:10 ### Examples\n11:17 ## CI\n"
                    }
                }
            }

            given("the last code fence is unclosed") {
                val unclosedFence = outlinedDocument.andThen { givenGuideHasUnclosedFence() }

                action("loadout read is run without bounds") {
                    val execution by memoizedAction("read", OUTLINED_GUIDE_PATH, seed = unclosedFence)

                    then("it reports the line that opens the fence") {
                        execution.result.shouldContainInStderr("line 15", "never closed")
                    }

                    then("it suggests reading the lines around the fence") {
                        execution.result.shouldContainInStderr("loadout read $OUTLINED_GUIDE_PATH --lines 10:16")
                    }
                }

                action("loadout read is run with --section for a section before the fence") {
                    val execution by memoizedAction(
                        "read",
                        OUTLINED_GUIDE_PATH,
                        "--section",
                        "Local",
                        seed = unclosedFence,
                    )

                    then("it reports the unclosed fence") {
                        execution.result.shouldContainInStderr("never closed")
                    }

                    then("it prints nothing to stdout") {
                        execution.result.stdout shouldBe ""
                    }
                }

                action("loadout read is run with --lines") {
                    val execution by memoizedAction(
                        "read",
                        OUTLINED_GUIDE_PATH,
                        "--lines",
                        "15:16",
                        seed = unclosedFence
                    )

                    then("it prints exactly the requested lines") {
                        execution.result.stdout shouldBe "```sh\n# Never closed\n"
                    }
                }
            }
        }

        given("a Markdown file with no headings") {
            val headinglessDocument: ScenarioSeed = repository.andThen { givenHeadinglessNotesExist() }

            action("loadout read is run without bounds") {
                val execution by memoizedAction("read", HEADINGLESS_NOTES_PATH, seed = headinglessDocument)

                then("it reports that the document has no headings") {
                    execution.result.shouldContainInStderr("no headings")
                }

                then("it suggests reading the lines that exist") {
                    execution.result.shouldContainInStderr("loadout read $HEADINGLESS_NOTES_PATH --lines 1:1")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }

            action("loadout read is run with --section") {
                val execution by memoizedAction(
                    "read",
                    HEADINGLESS_NOTES_PATH,
                    "--section",
                    "Local",
                    seed = headinglessDocument,
                )

                then("it reports that the document has no headings") {
                    execution.result.shouldContainInStderr("no headings")
                }

                then("it suggests reading the lines that exist") {
                    execution.result.shouldContainInStderr("loadout read $HEADINGLESS_NOTES_PATH --lines 1:1\n")
                }
            }
        }

        given("a source file in the repository") {
            val sourceFile: ScenarioSeed = repository.andThen { givenSourceFileExists() }

            action("loadout read is run without bounds") {
                val execution by memoizedAction("read", SOURCE_FILE_PATH, seed = sourceFile)

                then("it reports that outlines need a Markdown file") {
                    execution.result.shouldContainInStderr("Markdown (.md)")
                }

                then("it suggests reading the lines that exist") {
                    execution.result.shouldContainInStderr("loadout read $SOURCE_FILE_PATH --lines 1:5")
                }

                then("it prints nothing to stdout") {
                    execution.result.stdout shouldBe ""
                }
            }

            action("loadout read is run with --lines for lines indented with tabs") {
                val execution by memoizedAction("read", SOURCE_FILE_PATH, "--lines", "3:5", seed = sourceFile)

                then("it prints exactly those lines") {
                    execution.result.stdout shouldBe "fun main() {\n\tprintln(\"  ready\")\n}\n"
                }
            }

            action("loadout read is run with --section") {
                val execution by memoizedAction("read", SOURCE_FILE_PATH, "--section", "main", seed = sourceFile)

                then("it reports that section bounds require a Markdown file") {
                    execution.result.shouldContainInStderr("Markdown")
                }

                then("it suggests reading the lines that exist") {
                    execution.result.shouldContainInStderr("loadout read $SOURCE_FILE_PATH --lines 1:5\n")
                }
            }

            action("loadout read is run with a --lines range that starts past the end of the file") {
                val execution by memoizedAction("read", SOURCE_FILE_PATH, "--lines", "6:40", seed = sourceFile)

                then("it reports where the file ends") {
                    execution.result.shouldContainInStderr("line 5")
                }
            }

            action("loadout read is run with a --lines end far past the end of the file") {
                val execution by memoizedAction(
                    "read",
                    SOURCE_FILE_PATH,
                    "--lines",
                    "5:99999999999",
                    seed = sourceFile,
                )

                then("it prints through the last line") {
                    execution.result.stdout shouldBe "}\n"
                }
            }

            action("loadout read is run with a --lines range that ends before it starts") {
                val execution by memoizedAction("read", SOURCE_FILE_PATH, "--lines", "5:3", seed = sourceFile)

                then("it describes the expected range") {
                    execution.result.shouldContainInStderr("<start>:<end>")
                }

                then("it exits with result 1") {
                    execution.result.shouldHaveExitCode(1)
                }
            }
        }

        given("a source file whose name contains a space") {
            val spacedFile = repository.andThen { givenSourceFileExists("src/Main copy.kt") }

            action("loadout read is run without bounds") {
                val execution by memoizedAction("read", "src/Main copy.kt", seed = spacedFile)

                then("it quotes the path in the suggested command") {
                    execution.result.shouldContainInStderr("loadout read 'src/Main copy.kt' --lines 1:5\n")
                }
            }
        }

        given("a source file whose name starts with a dash") {
            val dashedFile = repository.andThen { givenSourceFileExists("-Main.kt") }

            action("loadout read is run without bounds") {
                val execution by memoizedAction("read", "--", "-Main.kt", seed = dashedFile)

                then("it ends the options before the path in the suggested command") {
                    execution.result.shouldContainInStderr("loadout read --lines 1:5 -- -Main.kt\n")
                }
            }

            action("loadout read is run with --lines before the end of the options") {
                val execution by memoizedAction("read", "--lines", "1:1", "--", "-Main.kt", seed = dashedFile)

                then("it prints the requested lines") {
                    execution.result.stdout shouldBe "package app\n"
                }
            }
        }

        given("an empty Markdown file") {
            val emptyDocumentPath = "docs/empty.md"
            val emptyDocument = repository.andThen { writeWorkspaceFile(emptyDocumentPath, "") }

            listOf(emptyList(), listOf("--lines", "1:1")).forEach { bounds ->
                val boundsDescription = if (bounds.isEmpty()) "without bounds" else "with --lines"

                action("loadout read is run $boundsDescription") {
                    val execution by memoizedAction(
                        "read",
                        emptyDocumentPath,
                        *bounds.toTypedArray(),
                        seed = emptyDocument,
                    )

                    then("it reports that the file is empty") {
                        execution.result.shouldContainInStderr("$emptyDocumentPath is empty")
                    }

                    then("it suggests no command") {
                        execution.result.stderr.shouldNotContain("loadout read")
                    }

                    then("it exits with result 1") {
                        execution.result.shouldHaveExitCode(1)
                    }
                }
            }
        }
    }
})

private fun isRangeMarker(line: String): Boolean = line.startsWith("@@ lines ")
