package e2e.support

const val EXISTING_CHECKOUT_HOOK_CONTENT = "#!/bin/sh\nprintf '%s\\n' \"\$@\" > checkout-arguments.txt\nexit 0\n"
const val LEGACY_CHECKOUT_HOOK_CONTENT =
    "#!/bin/sh\n\"\$LOADOUT_BIN\" sync --auto >/dev/null\nprintf 'legacy hook ran\\n' > legacy-hook.txt\nexit 0\n"

fun E2eScenario.givenCheckoutHookWithoutLoadoutCallout(hooksDirectory: String) {
    val path = "$hooksDirectory/post-checkout"
    writeWorkspaceFile(path, EXISTING_CHECKOUT_HOOK_CONTENT)
    setWorkspaceFileExecutable(path)
}

fun E2eScenario.givenLoadoutCalloutIsAbsent(
    registeredHookPath: String,
    managedScriptPath: String,
) {
    val retainedLines = requireWorkspaceFile(registeredHookPath).lines().filterNot { managedScriptPath in it }
    writeWorkspaceFile(registeredHookPath, retainedLines.joinToString("\n"))
}

fun E2eScenario.givenLoadoutCalloutsAreInDispatcher(hooksDirectory: String) {
    val checkoutReference = requireWorkspaceFile("$hooksDirectory/post-checkout")
        .lineSequence().single { postCheckoutHookPath in it }
    val mergeReference = requireWorkspaceFile("$hooksDirectory/post-merge")
        .lineSequence().single { postMergeHookPath in it }
    writeWorkspaceFile(
        "$hooksDirectory/dispatcher",
        "#!/bin/sh\ncase \"\$1\" in\n" +
            "post-checkout)\nshift\n$checkoutReference\n;;\n" +
            "post-merge)\nshift\n$mergeReference\n;;\nesac\n",
    )
    setWorkspaceFileExecutable("$hooksDirectory/dispatcher")
    listOf("post-checkout", "post-merge").forEach { hookName ->
        writeWorkspaceFile(
            "$hooksDirectory/$hookName",
            "#!/bin/sh\nexec \"\$(dirname \"\$0\")/dispatcher\" $hookName \"\$@\"\n",
        )
    }
}

fun E2eScenario.givenLegacyLoadoutCheckoutHookIsRegistered(hooksDirectory: String) {
    writeWorkspaceFile(".githooks/post-checkout", LEGACY_CHECKOUT_HOOK_CONTENT)
    setWorkspaceFileExecutable(".githooks/post-checkout")
    writeWorkspaceFile(
        "$hooksDirectory/post-checkout",
        "#!/bin/sh\nif [ -x '.githooks/post-checkout' ]; then '.githooks/post-checkout' \"\$@\" || :; fi # Loadout hook\n",
    )
    setWorkspaceFileExecutable("$hooksDirectory/post-checkout")
}
