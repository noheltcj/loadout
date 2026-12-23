@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.policy

import domain.entity.RepositorySettings
import domain.policy.RepositorySettingsRepair
import domain.policy.RepositorySettingsRepairWarning
import domain.policy.repairRepositorySettings
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.core.spec.style.scopes.BehaviorSpecWhenContainerScope
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe

private suspend fun BehaviorSpecWhenContainerScope.thenRepairedSettingsHaveValues(
    repair: RepositorySettingsRepair,
    expectedSettings: RepositorySettings,
) {
    Then("it preserves the configured default loadout") {
        repair.settings.defaultLoadoutName shouldBe expectedSettings.defaultLoadoutName
    }
    Then("it returns a safe fragments home") {
        repair.settings.fragmentsHome shouldBe expectedSettings.fragmentsHome
    }
    Then("it returns normalized, sorted, distinct trusted hosts") {
        repair.settings.trustedFragmentSourceHosts.shouldContainExactly(
            expectedSettings.trustedFragmentSourceHosts
        )
    }
    Then("it returns a supported copy limit") {
        repair.settings.maximumFragmentCopyBytes shouldBe expectedSettings.maximumFragmentCopyBytes
    }
    Then("it returns only valid output files") {
        repair.settings.outputFiles shouldBe expectedSettings.outputFiles
    }
}

private fun RepositorySettingsRepair.ignoredOutputFiles(): List<String> =
    warnings
        .filterIsInstance<RepositorySettingsRepairWarning.InvalidOutputFileIgnored>()
        .map(RepositorySettingsRepairWarning.InvalidOutputFileIgnored::invalidOutputFile)

class RepositorySettingsRepairSpec : BehaviorSpec({
    Given("repository settings configure a project loadout and a valid custom copy policy") {
        val settings = RepositorySettings(
            defaultLoadoutName = "project",
            fragmentsHome = "guidance/library",
            trustedFragmentSourceHosts = listOf("trusted.example.com"),
            maximumFragmentCopyBytes = 1_024,
        )

        When("the repository settings are repaired") {
            val repair = repairRepositorySettings(settings, loadoutFileLocations)

            thenRepairedSettingsHaveValues(repair, settings)

            Then("it emits no repair warnings") {
                repair.warnings shouldBe emptyList()
            }
        }

        Given("the valid values need separator and hostname normalization") {
            val mixedSettings = settings.copy(
                fragmentsHome = "guidance\\library",
                trustedFragmentSourceHosts = listOf(" RAW.githubusercontent.com ", "example.com", "EXAMPLE.com"),
            )
            val expectedSettings = settings.copy(
                trustedFragmentSourceHosts = listOf("example.com", "raw.githubusercontent.com")
            )

            When("the repository settings are repaired") {
                val repair = repairRepositorySettings(mixedSettings, loadoutFileLocations)

                thenRepairedSettingsHaveValues(repair, expectedSettings)

                Then("it emits no warnings for valid values that only need normalization") {
                    repair.warnings shouldBe emptyList()
                }
            }
        }

        Given("the fragments home escapes the repository") {
            val unsafeSettings = settings.copy(fragmentsHome = "../outside")
            val expectedSettings = settings.copy(fragmentsHome = RepositorySettings.DEFAULT_FRAGMENTS_HOME)

            When("the repository settings are repaired") {
                val repair = repairRepositorySettings(unsafeSettings, loadoutFileLocations)

                thenRepairedSettingsHaveValues(repair, expectedSettings)

                Then("it reports the ignored fragments home") {
                    repair.warnings shouldBe listOf(
                        RepositorySettingsRepairWarning.InvalidFragmentsHomeIgnored("../outside")
                    )
                }
            }
        }

        Given("invalid hosts are added alongside valid trusted hosts") {
            val unsafeSettings = settings.copy(
                trustedFragmentSourceHosts = listOf(" EXAMPLE.com ", "169.254.169.254", "*.example.com", "example.com")
            )
            val expectedSettings = settings.copy(trustedFragmentSourceHosts = listOf("example.com"))

            When("the repository settings are repaired") {
                val repair = repairRepositorySettings(unsafeSettings, loadoutFileLocations)

                thenRepairedSettingsHaveValues(repair, expectedSettings)

                Then("it reports each ignored host") {
                    repair.warnings.shouldContainExactlyInAnyOrder(
                        RepositorySettingsRepairWarning.InvalidTrustedHostIgnored("169.254.169.254"),
                        RepositorySettingsRepairWarning.InvalidTrustedHostIgnored("*.example.com"),
                    )
                }
            }
        }

        Given("the maximum copy size is changed to zero") {
            val unsafeSettings = settings.copy(maximumFragmentCopyBytes = 0)
            val expectedSettings = settings.copy(
                maximumFragmentCopyBytes = RepositorySettings.DEFAULT_MAXIMUM_FRAGMENT_COPY_BYTES
            )

            When("the repository settings are repaired") {
                val repair = repairRepositorySettings(unsafeSettings, loadoutFileLocations)

                thenRepairedSettingsHaveValues(repair, expectedSettings)

                Then("it reports the ignored copy limit") {
                    repair.warnings shouldBe listOf(RepositorySettingsRepairWarning.InvalidCopyLimitIgnored(0))
                }
            }
        }

        Given("all copy policy fields contain invalid values") {
            val unsafeSettings = settings.copy(
                fragmentsHome = "../outside",
                trustedFragmentSourceHosts = listOf("169.254.169.254"),
                maximumFragmentCopyBytes = 0,
            )
            val expectedSettings = RepositorySettings(defaultLoadoutName = settings.defaultLoadoutName)

            When("the repository settings are repaired") {
                val repair = repairRepositorySettings(unsafeSettings, loadoutFileLocations)

                thenRepairedSettingsHaveValues(repair, expectedSettings)

                Then("it warns that the invalid fragments home was ignored") {
                    repair.warnings.shouldContain(
                        RepositorySettingsRepairWarning.InvalidFragmentsHomeIgnored("../outside")
                    )
                }
                Then("it warns that the invalid host was ignored") {
                    repair.warnings.shouldContain(
                        RepositorySettingsRepairWarning.InvalidTrustedHostIgnored("169.254.169.254")
                    )
                }
                Then("it warns that the invalid copy limit was ignored") {
                    repair.warnings.shouldContain(RepositorySettingsRepairWarning.InvalidCopyLimitIgnored(0))
                }
                Then("it emits exactly one warning for each invalid field") {
                    repair.warnings.size shouldBe 3
                }
            }
        }

        Given("valid output files are configured") {
            val outputFilesSettings = settings.copy(
                outputFiles = listOf("CLAUDE.md", ".github/copilot-instructions.md")
            )

            When("the repository settings are repaired") {
                val repair = repairRepositorySettings(outputFilesSettings, loadoutFileLocations)

                thenRepairedSettingsHaveValues(repair, outputFilesSettings)

                Then("it emits no repair warnings") {
                    repair.warnings shouldBe emptyList()
                }
            }
        }

        Given("an output file escapes the repository alongside a valid one") {
            val unsafeSettings = settings.copy(outputFiles = listOf("../outside.md", "CLAUDE.md"))
            val expectedSettings = settings.copy(outputFiles = listOf("CLAUDE.md"))

            When("the repository settings are repaired") {
                val repair = repairRepositorySettings(unsafeSettings, loadoutFileLocations)

                thenRepairedSettingsHaveValues(repair, expectedSettings)

                Then("it reports the ignored output file") {
                    repair.ignoredOutputFiles().shouldContainExactly("../outside.md")
                }
            }
        }

        Given("two output files differ only by case") {
            val caseCollisionSettings = settings.copy(outputFiles = listOf("CLAUDE.md", "claude.md"))
            val expectedSettings = settings.copy(outputFiles = listOf("CLAUDE.md"))

            When("the repository settings are repaired") {
                val repair = repairRepositorySettings(caseCollisionSettings, loadoutFileLocations)

                thenRepairedSettingsHaveValues(repair, expectedSettings)

                Then("it reports the later spelling as ignored") {
                    repair.ignoredOutputFiles().shouldContainExactly("claude.md")
                }
            }
        }

        Given("an output file is beneath an earlier output file") {
            val collidingSettings = settings.copy(outputFiles = listOf("notes.md", "notes.md/CLAUDE.md"))
            val expectedSettings = settings.copy(outputFiles = listOf("notes.md"))

            When("the repository settings are repaired") {
                val repair = repairRepositorySettings(collidingSettings, loadoutFileLocations)

                thenRepairedSettingsHaveValues(repair, expectedSettings)

                Then("it reports the later output file as ignored") {
                    repair.ignoredOutputFiles().shouldContainExactly("notes.md/CLAUDE.md")
                }
            }
        }

        Given("an output file is a parent of an earlier output file") {
            val collidingSettings = settings.copy(outputFiles = listOf("notes.md/CLAUDE.md", "notes.md"))
            val expectedSettings = settings.copy(outputFiles = listOf("notes.md/CLAUDE.md"))

            When("the repository settings are repaired") {
                val repair = repairRepositorySettings(collidingSettings, loadoutFileLocations)

                thenRepairedSettingsHaveValues(repair, expectedSettings)

                Then("it reports the later output file as ignored") {
                    repair.ignoredOutputFiles().shouldContainExactly("notes.md")
                }
            }
        }

        Given("an output file is beneath an earlier output file spelled in another case") {
            val collidingSettings = settings.copy(outputFiles = listOf("NOTES.md", "notes.md/CLAUDE.md"))
            val expectedSettings = settings.copy(outputFiles = listOf("NOTES.md"))

            When("the repository settings are repaired") {
                val repair = repairRepositorySettings(collidingSettings, loadoutFileLocations)

                thenRepairedSettingsHaveValues(repair, expectedSettings)

                Then("it reports the later output file as ignored") {
                    repair.ignoredOutputFiles().shouldContainExactly("notes.md/CLAUDE.md")
                }
            }
        }

        Given("every output file is invalid") {
            val unsafeSettings = settings.copy(outputFiles = listOf("../outside.md", ".git/notes.md"))
            val expectedSettings = settings.copy(outputFiles = null)

            When("the repository settings are repaired") {
                val repair = repairRepositorySettings(unsafeSettings, loadoutFileLocations)

                thenRepairedSettingsHaveValues(repair, expectedSettings)

                Then("it reports each ignored output file") {
                    repair.ignoredOutputFiles().shouldContainExactly("../outside.md", ".git/notes.md")
                }
            }
        }

        Given("the fragments home escapes the repository and an output file sits in the default fragments home") {
            val unsafeSettings =
                settings.copy(fragmentsHome = "../outside", outputFiles = listOf("fragments/notes.md", "CLAUDE.md"))
            val expectedSettings =
                settings.copy(
                    fragmentsHome = RepositorySettings.DEFAULT_FRAGMENTS_HOME,
                    outputFiles = listOf("CLAUDE.md")
                )

            When("the repository settings are repaired") {
                val repair = repairRepositorySettings(unsafeSettings, loadoutFileLocations)

                thenRepairedSettingsHaveValues(repair, expectedSettings)

                Then("it checks the output files against the repaired fragments home") {
                    repair.ignoredOutputFiles().shouldContainExactly("fragments/notes.md")
                }
            }
        }
    }
})
