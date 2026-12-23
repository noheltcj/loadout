# 🎒 Loadout

[![GitHub Release](https://img.shields.io/github/v/release/noheltcj/loadout)](https://github.com/noheltcj/loadout/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Lint](https://github.com/noheltcj/loadout/actions/workflows/lint.yml/badge.svg)](https://github.com/noheltcj/loadout/actions/workflows/lint.yml)
[![macOS](https://img.shields.io/badge/macOS-arm64%20%7C%20x64-blue)](https://github.com/noheltcj/loadout/releases)
[![Linux](https://img.shields.io/badge/Linux-arm64%20%7C%20x64-blue)](https://github.com/noheltcj/loadout/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-Multiplatform-7F52FF?logo=kotlin)](https://kotlinlang.org/docs/multiplatform.html)

**Composable system prompts for AI coding agents.**

Your `AGENTS.md` shouldn't be a 500-line wall of text that you copy between repos and pray stays consistent. Loadout treats agent guidance the way package managers treat dependencies: small, focused fragments that you compose into purpose-built profiles.

---

## The Problem

Most teams manage their AI agent prompts by hand as one monolithic `CLAUDE.md` or `AGENTS.md` per repo, maintained through copy-paste. This breaks down fast:

- **Drift.** The same coding conventions exist in twelve repos, worded twelve different ways.
- **Bloat.** Every agent sees every instruction, whether it's relevant to its task or not.
- **No specialization.** A code-review agent and a feature-development agent have fundamentally different jobs, but they read the same prompt.

## The Fix

Loadout lets you write prompt guidance once as Markdown fragments, then compose them into loadouts. Loadouts are named profiles that produce the agent files your tools already read: `CLAUDE.md`, `AGENTS.md`, and `GEMINI.md` by default, or [the files you choose](#output-files).

```
fragments/
├── universal/
│   ├── naming-conventions.md
│   └── code-review-ideology.md
├── kotlin/
│   └── kmp-project-structure.md
└── testing/
    └── behavior-first-testing.md
```

```bash
# One loadout for day-to-day development
loadout create engineer --desc "Kotlin-Multiplatform Engineer" \
  --fragment fragments/universal/naming-conventions.md \
  --fragment fragments/kotlin/kmp-project-structure.md \
  --fragment fragments/testing/behavior-first-testing.md

# Another for code review, with different priorities
loadout create code-reviewer \
  --clone engineer \
  --desc "Ideology-Aware Code Reviewer" \
  --fragment fragments/universal/code-review-ideology.md

# Switch contexts in one command
loadout use code-reviewer
```

Each `loadout use` or `loadout sync` regenerates the output files. Your agent reads the right guidance for the right job.

---

## Install

### Homebrew (macOS / Linux)

```bash
brew tap noheltcj/loadout
brew install loadout
```

### GitHub Releases

Prebuilt binaries for macOS (arm64/x64) and Linux (arm64/x64) are available on the [releases page](https://github.com/noheltcj/loadout/releases). On Windows, build from source.

### Build from Source

```bash
git clone https://github.com/noheltcj/loadout.git
cd loadout

# Supported targets: LinuxArm64, LinuxX64, MacosArm64, MacosX64, MingwX64
./gradlew linkReleaseExecutableMacosArm64

./build/bin/macosArm64/releaseExecutable/loadout.kexe --help
```

---

## Quick Start

```bash
# Initialize Loadout at the root of your repository
loadout init

# In a new project, shared mode (the default) gives you:
#   - An empty, active "default" loadout, set as the repository default
#   - Generated CLAUDE.md, AGENTS.md, and GEMINI.md
#   - Post-checkout and post-merge scripts in .githooks/loadout/
#   - Git hooks that run those scripts, registered in this clone (Git 2.54 or later)
#   - Ignore rules for the output files in .git/info/exclude (.gitignore is untouched)
```

Commit `.loadout.json`, `.loadouts/`, `.githooks/loadout/`, and your fragments. Teammates run `loadout init` once in
their own clones. On older versions of Git, see [Auto-Sync with Git Hooks](#auto-sync-with-git-hooks).

In a repository that already has loadouts, `loadout init` activates the one you were using, or else the repository
default, or else the only loadout. If none of those applies, it generates no output files and prints the commands for
choosing one.

Already have a hand-written `CLAUDE.md` or `AGENTS.md`? If Git tracks it, `loadout init` leaves it alone. Otherwise
`loadout init` stops before changing anything and prints the command that backs the file up and replaces it. See
[Output Files](#output-files) and [Conflicts and Backups](#conflicts-and-backups).

To add guidance, copy fragments from a local Markdown file or a trusted raw HTTPS URL, review them, and link them
explicitly:

```bash
# Remote hosts are denied until the repository trusts them.
loadout config --trust-fragment-host raw.githubusercontent.com

loadout fragment copy \
  https://raw.githubusercontent.com/noheltcj/loadout/refs/heads/main/fragments/universal/uses-unambiguous-modeling.md \
  universal/unambiguous.md

loadout fragment link fragments/universal/unambiguous.md --to default
loadout sync
```

From here, the workflow is: **copy or write fragments → compose loadouts → sync output files.**

```bash
# See what's active
loadout

# List all loadouts
loadout list

# Create a new loadout
loadout create <name> --desc "Usually the purpose of the loadout / profile"

# Copy and compose fragments
loadout fragment copy <local-path-or-raw-https-url> [destination.md]
loadout fragment link path/to/fragment.md --to <loadout>
loadout fragment unlink path/to/fragment.md --from <loadout>

# Switch to a different loadout
loadout use <name>

# Regenerate the output files after editing fragments
loadout sync

# Back up an existing output file and let Loadout replace it
loadout sync --adopt CLAUDE.md

# Preview output without writing files
loadout use <name> --std-out

# Delete a loadout
loadout remove <name>

# View the repository settings
loadout config

# Set or clear the repository default loadout, which the Git hooks use
loadout config --default-loadout <name>
loadout config --unset-default-loadout

# Set the fragments home and the hosts that fragments may be copied from
loadout config --fragments-home <repository-relative-directory>
loadout config --trust-fragment-host <exact-hostname>
loadout config --untrust-fragment-host <exact-hostname>

# Choose the output files for the repository
loadout config --output-files CLAUDE.md,.github/copilot-instructions.md
loadout config --unset-output-files

# View or choose your own output files for every repository
loadout config --user
loadout config --user --output-files CLAUDE.md
loadout config --user --unset-output-files
```

---

## How It Works

Loadout manages three things:

| Concept         | What it is                                                             |
|-----------------|------------------------------------------------------------------------|
| **Fragment**    | A Markdown file containing focused guidance on one concern.            |
| **Loadout**     | A named profile that references a set of fragments.                    |
| **Output file** | A generated file your agent reads, such as `CLAUDE.md` or `AGENTS.md`. |

Keep project-specific fragments in the repository under `fragments/`. To share conventions across repositories, keep
fragments in a separate version-controlled library.

### Shared vs. Local Mode

```bash
loadout init              # shared mode (default) - loadout definitions are committed
loadout init --mode local # local mode - nothing Loadout writes is committed
```

Shared mode lets a team standardize on the same set of agent profiles. Local mode is for personal workflows where each developer curates their own.

Shared mode also sets up [Git hooks](#auto-sync-with-git-hooks) that sync the output files after a branch switch or a
merge. Local mode registers none, so run `loadout sync` yourself.

To change modes, run `loadout init` with the mode you want. Without `--mode`, it always selects shared mode. Switching to
local mode leaves existing hooks in place.

### Output Files

By default, Loadout writes the same guidance to `CLAUDE.md`, `AGENTS.md`, and `GEMINI.md`. Only use Claude Code? Choose
your own list once, and it follows you into every repository:

```bash
loadout config --user --output-files CLAUDE.md
loadout sync
```

A repository can set a default for contributors who have not chosen:

```bash
loadout config --output-files CLAUDE.md,.github/copilot-instructions.md

# Return to the built-in default
loadout config --unset-output-files
```

Your list wins over the repository's, which wins over the built-in default. A list replaces the one below it; lists never
merge. `loadout config` shows which list applies and why:

```text
Output files: CLAUDE.md (your user setting; overrides the repository setting CLAUDE.md, .github/copilot-instructions.md)
```

Loadout never changes or deletes a file that Git tracks. It prints `Skipped CLAUDE.md because Git tracks it.` and
generates the rest. To hand a committed file over to Loadout, stop tracking it,
[adopt it](#conflicts-and-backups), and commit the removal:

```bash
git rm --cached CLAUDE.md
loadout sync --adopt CLAUDE.md
git commit -m "Let Loadout generate CLAUDE.md"
```

Pulling that commit deletes the file in your teammates' clones. The Loadout hooks generate it again; a clone without them
needs `loadout init`.

Entries in a list must follow these rules:

- Entries are Markdown files, relative to the repository root. Loadout creates missing directories such as `.github/`.
- Entries cannot be inside `.git/`, `.githooks/`, `.loadouts/`, `.loadout-backups/`, or the fragments home. A repository
  list cannot name a fragment that a loadout uses.
- Two entries cannot differ only by case, because macOS and Windows treat them as one file.

When a file drops out of the list, the next sync deletes it. If someone edited the file, Loadout keeps it, stops managing
it, and tells you whether Git still ignores it. Until you sync a change to the list, `loadout` and most other commands
name the files that the sync will add or remove.

### Settings Files

`loadout config` changes the repository settings in `.loadout.json`: the default loadout, the fragments home, trusted
fragment hosts, the fragment copy size limit, and the output files. Shared mode commits this file, so the whole team gets
the same settings.

`loadout config --user` changes your own settings, which hold only your output files. It works outside any repository and
saves to `${XDG_CONFIG_HOME:-$HOME/.config}/loadout/config.json` on macOS and Linux, or
`%APPDATA%\loadout\config.json` on Windows.

Loadout also keeps `.loadout.local.json`, which records the active loadout and the output files it manages. It is not
meant to be edited or committed.

`loadout config` rejects invalid settings, but a hand edit can still break a file. If Loadout cannot read the file that
sets your output files, or its list is empty or has an invalid entry, Loadout warns you and keeps the output files it
already manages. `loadout fragment copy` refuses to run until `.loadout.json` is fixed.

- If the warning says that the file could not be read, look for merge-conflict markers, another syntax error, or a value of
  the wrong type, and fix it by hand. A `loadout config` change replaces the whole file and loses its other settings,
  including the output file list.
- If the warning names an invalid value, correct it by hand or with the matching `loadout config` option. Any
  `loadout config` change also removes the invalid values from `.loadout.json`.

An entry in your own list can be valid in one repository and fall inside the fragments home of another. Loadout skips it
there with a warning, and uses the repository's list if that leaves yours empty.

### Ignore Rules

Loadout never edits `.gitignore`. Output files and runtime state belong to one clone, so Loadout keeps their ignore
rules in that clone's `.git/info/exclude`, inside sections it manages:

```gitignore
# >>> loadout (worktree: main) - managed by Loadout, do not edit
/CLAUDE.md
/AGENTS.md
/GEMINI.md
# <<< loadout (worktree: main)
# >>> loadout (repository: shared mode) - managed by Loadout, do not edit
/.loadout.local.json
/.loadout-backups/
# <<< loadout (repository: shared mode)
```

- Patterns are anchored to the worktree root, so a hand-written `packages/api/CLAUDE.md` stays visible to Git.
- All worktrees of a repository share one exclude file, so each has its own section, labeled `worktrees/<name>` for a
  linked worktree. Git applies every section to every worktree, so a file stays ignored everywhere while any worktree
  still lists it. The next sync removes the section of a deleted worktree.
- In local mode, the repository section also lists `/.loadout.json` and `/.loadouts/`, and each worktree's section lists
  its own fragments home. A fragments home you have since changed stays listed until you switch to shared mode, because
  loadouts can still link fragments there.
- `loadout use`, `loadout sync`, and `loadout init` keep the sections current, and so does
  `loadout config --fragments-home` in local mode. Lines outside them are left alone. If the file cannot be updated, the
  command still writes the output files and prints a warning that says how to fix it.
- Loadout sets up ignore rules and hooks only when you run it at the root of the Git repository.

Some tools, such as Prettier, read `.gitignore` but not `.git/info/exclude`. If one of them picks up the output
files, add your own `.gitignore` entries.

### Conflicts and Backups

Loadout replaces a file only if it wrote that file and nobody has edited it since. If an output path holds a hand-written
or edited file, `loadout use`, `loadout sync`, and `loadout init` change nothing, exit with status 1, and print the
command to run next:

```text
No output files were changed. Resolve these conflicts first:
  • CLAUDE.md: Loadout did not generate it
To back it up and let Loadout replace it, run:
  loadout init --adopt CLAUDE.md
You can also move it into a fragment, or change the output files with 'loadout config'.
```

`--adopt` copies the file to `.loadout-backups/<UTC timestamp>/<path>.backup` and then replaces it. Repeat the option to
adopt several files. For a hand-written file, Loadout also prints the commands that turn the backup into a fragment:

```text
Warning: Backed up CLAUDE.md to .loadout-backups/20261223T102937Z/CLAUDE.md.backup; Loadout did not generate it.
To keep its guidance, move it into a fragment and link it:
  mkdir -p fragments
  mv .loadout-backups/20261223T102937Z/CLAUDE.md.backup fragments/claude.md
  loadout fragment link fragments/claude.md --to default
  loadout sync
```

- `--adopt` cannot replace a directory, a symbolic link, a fragment that a loadout uses, or anything inside a symlinked
  directory or a nested Git repository. Move it, or change the output files.
- Loadout recognizes its own files by the digests in `.loadout.local.json`. If that file is lost, files it generated
  earlier may need `--adopt`.
- If a file already matches the generated content but Loadout has no record of writing it, Loadout leaves it alone and
  prints the `--adopt` command that takes it over.
- Every backup finishes before any output file changes. If one fails, no output file changes.
- If a later write fails, the command exits with status 1, lists the files it already wrote, and prints the command that
  finishes the job.
- Git ignores `.loadout-backups/`, and Loadout never deletes anything in it.

### Copying External Fragments Safely

`loadout fragment copy` accepts local `.md` files and direct HTTPS Markdown documents. Remote copying uses an exact
repository-owned hostname allowlist, disables redirects, rejects HTML and encoded responses, and limits documents to
200,000 bytes. Projects may configure a lower limit with `loadout config --maximum-fragment-bytes <bytes>`.

GitHub `blob/...` links are HTML pages and are rejected. Use the corresponding `raw.githubusercontent.com` URL.
Copied content is never linked or composed automatically: review it before adding it to a loadout, because fragment
text becomes instructions for the agents that read the output files.

### Auto-Sync with Git Hooks

Git ignores the output files, so a branch switch or a merge can leave them out of date, and a new worktree starts
without them. In shared mode, `loadout init` sets up two hooks that run `loadout sync --auto` after a branch switch,
`git worktree add`, or a merge that completes without conflicts.

Neither hook runs when a rebase finishes, including `git pull --rebase`, or when you commit a merge that stopped on
conflicts. Run `loadout sync` after those.

It writes the scripts `.githooks/loadout/post-checkout` and `.githooks/loadout/post-merge` for you to commit with your
loadout definitions, and registers them as named hooks in the clone's Git config. It does not change `core.hooksPath` or
any other hook script, so your own hooks and hook manager keep working.

Git never copies its config to a clone, so run `loadout init` once in every clone. Worktrees share the config of the
clone they belong to.

Registration needs Git 2.54 or later. On older versions, `loadout init` writes the scripts, registers nothing, and prints
the line to add to each of your own hook scripts:

```sh
# post-checkout
if [ -x .githooks/loadout/post-checkout ]; then .githooks/loadout/post-checkout "$@" || :; fi

# post-merge
if [ -x .githooks/loadout/post-merge ]; then .githooks/loadout/post-merge "$@" || :; fi
```

Your hook scripts belong in the directory that `git rev-parse --git-path hooks` prints, and must be executable.

`loadout sync --auto` uses the repository default loadout, or the active loadout when no default is set. With neither, it
does nothing. Set the default with:

```bash
loadout config --default-loadout <name>
```

- Because the default comes first, a branch switch replaces a different loadout that you chose with `loadout use`.
- The hooks never make a Git command fail. If a [conflict](#conflicts-and-backups) blocks the sync, Git finishes and the
  sync prints the conflict.
- `loadout init` overwrites its two scripts on every run and leaves everything else in `.githooks/` alone.
- To turn a hook off in one clone, run `git config --local hook.loadout-post-checkout.enabled false`, or use
  `loadout-post-merge` for the other. `loadout init` respects the setting.
- If the hooks are registered and your own hooks also call these scripts, or `core.hooksPath` points at
  `.githooks/loadout/`, each event syncs twice, which is harmless.
- The hooks look for `loadout` on your `PATH` and then in common install directories. Set `LOADOUT_BIN` to an absolute
  path to use another build.

### Worktrees and Cloud Sessions

Agent tools can start a worktree or cloud session without running your Git hooks. If the output files are missing in a
shared-mode repository, generate them from the repository default loadout. Run this in the worktree, or in the cloud
session's setup script after installing Loadout:

```bash
loadout sync --auto
```

---

## Why Fragments?

The value compounds as the fragment library grows:

- **Reuse across projects.** Write your naming conventions, architecture rules, or review ideology once. Reference them from any repo.
- **Specialize per task.** A loadout for feature work includes testing guidance. A loadout for code review includes review ideology. Neither carries the other's baggage.
- **Evolve independently.** Update a fragment or check out a newer commit of your fragment library, and `loadout sync` propagates the change.
- **Keep it readable.** Each fragment is a short, self-contained Markdown file on a single concern, so it is easy to review and refine.

---

## Development

The CLI is built with Kotlin Multiplatform targeting native executables. The codebase follows a clean-architecture layout:

- `src/commonMain/kotlin/cli/` - Command definitions and output rendering
- `src/commonMain/kotlin/domain/` - Entities, policies, repository interfaces, and use cases
- `src/commonMain/kotlin/data/` - Repository implementations and serialization
- `src/nativeMain/kotlin/` - Native entrypoints and platform wiring

```bash
# Run the test suite (the Git hook specs need Git 2.54 or later)
./gradlew check
```

---

## Contributing

Contributions are welcome.

1. Fork the repo.
2. Create a feature branch: `git checkout -b feature/your-feature`.
3. Run tests: `./gradlew check`.
4. Open a PR with a clear description and small, focused commits.

---

## License

[MIT](LICENSE)
