package domain.policy

import domain.entity.GitHookEvent

/**
 * Git appends the hook arguments to this command. End with a function call so the arguments reach the launcher.
 * Git should still succeed if the launcher is missing or sync fails.
 */
internal fun registeredHookCommand(launcherPath: String): String =
    "loadout_hook() { ${manualHookCall(launcherPath)}; }; loadout_hook"

internal fun manualHookCall(launcherPath: String): String =
    "if [ -x $launcherPath ]; then $launcherPath \"\$@\" || :; fi"

internal fun hookLauncherScript(event: GitHookEvent): String =
    when (event) {
        GitHookEvent.PostCheckout -> SCRIPT_HEADER + SKIP_FILE_CHECKOUTS + SYNC_AUTOMATICALLY
        GitHookEvent.PostMerge -> SCRIPT_HEADER + SYNC_AUTOMATICALLY
    }

private const val SCRIPT_HEADER = """#!/bin/sh
# Syncs Loadout's output files. 'loadout init' overwrites this file.

"""

private const val SKIP_FILE_CHECKOUTS = $$"""# Git passes 0 for a file checkout. Only sync on branch changes.
if [ "$3" = 0 ]; then
    exit 0
fi

"""

private const val SYNC_AUTOMATICALLY = $$"""loadout=${LOADOUT_BIN:-loadout}
# GUI clients may not inherit the shell's PATH.
PATH="${PATH:+$PATH:}/opt/homebrew/bin:/usr/local/bin:$HOME/.local/bin:$HOME/bin:/usr/bin"

if ! command -v "$loadout" >/dev/null 2>&1; then
    echo "[Loadout] Could not find '$loadout', so the output files were not synced." >&2
    echo "[Loadout] Add 'loadout' to your PATH, or set LOADOUT_BIN to its absolute path." >&2
elif ! "$loadout" sync --auto >/dev/null; then
    echo "[Loadout] Auto-sync did not finish. See the messages above." >&2
fi
exit 0
"""
