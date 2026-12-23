package domain.policy

import domain.entity.GitHookEvent

/**
 * Git appends the hook's arguments to a configured command, so the command has to end in something that accepts them.
 * A missing launcher or a failing sync must not fail the Git command that ran the hook.
 */
internal fun registeredHookCommand(launcherPath: String): String =
    "loadout_hook() { ${manualHookCall(launcherPath)}; }; loadout_hook"

/** For a shell script that Git runs as the hook. */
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

private const val SKIP_FILE_CHECKOUTS = $$"""# Git passes 0 when it checked out single files instead of a branch.
if [ "$3" = 0 ]; then
    exit 0
fi

"""

private const val SYNC_AUTOMATICALLY = $$"""loadout=${LOADOUT_BIN:-loadout}
# Git clients that do not start from a shell often have a short PATH.
PATH="${PATH:+$PATH:}/opt/homebrew/bin:/usr/local/bin:$HOME/.local/bin:$HOME/bin:/usr/bin"

if ! command -v "$loadout" >/dev/null 2>&1; then
    echo "[Loadout] Could not find '$loadout', so the output files were not synced." >&2
    echo "[Loadout] Add 'loadout' to your PATH, or set LOADOUT_BIN to its absolute path." >&2
elif ! "$loadout" sync --auto >/dev/null; then
    echo "[Loadout] Auto-sync did not finish. See the messages above." >&2
fi
exit 0
"""
