package cli.commands.extension

/** Continue the sentence with what to run once the repository is fixed. */
internal const val UNTRUSTED_REPOSITORY_ROOT_REPAIR =
    "A core.worktree setting or a directory shaped like a bare repository can cause this. " +
        "To find the setting, run 'git config --show-origin core.worktree'. Remove it or leave that directory"
