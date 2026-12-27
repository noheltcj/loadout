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

Write your instructions once as small Markdown files called *fragments*. Group the fragments you need for a task
into a named *loadout*. Loadout writes the result to the files your agents already read, such as `CLAUDE.md`,
`AGENTS.md`, and `GEMINI.md`. You can also [choose your own output files](#output-files).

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
#   - An empty "default" loadout, active in this clone and set as the repository default
#   - Generated CLAUDE.md, AGENTS.md, and GEMINI.md
#   - Post-checkout and post-merge scripts in .githooks/loadout/
#   - Git hooks registered in this clone (Git 2.54 or later)
#   - Ignore rules for the output files in .git/info/exclude (.gitignore is untouched)
```

Commit `.loadout.json`, `.loadouts/`, `.githooks/loadout/`, and your fragments. Teammates run `loadout init` once in
their own clones. On older versions of Git, see [Auto-Sync with Git Hooks](#auto-sync-with-git-hooks).

If you already have loadouts, `loadout init` tries your active loadout first, then the repository default.
If neither is available, it checks how many loadouts you have. It uses a single loadout automatically.
If you have several, it leaves the output files alone and shows you how to choose one.

Already have a hand-written `CLAUDE.md` or `AGENTS.md`? Loadout skips files Git tracks. For an untracked file,
`loadout init` stops and prints the `--adopt` command to back it up before replacing it. See
[Output Files](#output-files) and [Conflicts and Backups](#conflicts-and-backups).

You can copy a fragment from a local Markdown file or a raw HTTPS URL. Read the file before linking it to a loadout.

```bash
# Trust the host before copying a remote fragment.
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

# Print the exact file that Loadout would write
loadout use <name> --std-out
loadout sync --std-out

# Delete a loadout
loadout remove <name>

# View the repository settings
loadout config

# Set or clear the default loadout for Git hooks
loadout config --default-loadout <name>
loadout config --unset-default-loadout

# Choose where to save copied fragments and which hosts to trust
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

# Leave Loadout's usage guidance out of the generated files
loadout config --inject-guidance off
loadout config --user --inject-guidance off

# Tell agents how to read indexed documents
loadout config --indexed-docs on
```

---

## How It Works

Loadout manages three things:

| Concept         | What it is                                                             |
|-----------------|------------------------------------------------------------------------|
| **Fragment**    | A Markdown file with instructions on one topic.                        |
| **Loadout**     | A named list of fragments in the order they appear in the output.      |
| **Output file** | A generated file your agent reads, such as `CLAUDE.md` or `AGENTS.md`. |

Keep project-specific fragments in the repository under `fragments/`. To share conventions across repositories, keep
fragments in a separate version-controlled library.

### Shared vs. Local Mode

```bash
loadout init              # shared mode (default) - loadout definitions are committed
loadout init --mode local # local mode - Git ignores your Loadout setup
```

Shared mode lets a team standardize on the same set of agent profiles. Local mode is for personal workflows where each developer curates their own.

In shared mode, [Git hooks](#auto-sync-with-git-hooks) refresh the output files when you switch branches or merge.
Local mode doesn't install hooks, so run `loadout sync` yourself.

To switch modes, run `loadout init` again. It defaults to shared mode unless you pass `--mode local`.
Switching to local mode leaves existing hooks in place.

### Output Files

By default, Loadout writes the same instructions to `CLAUDE.md`, `AGENTS.md`, and `GEMINI.md`. If you only use
Claude Code, you can set that preference once for all your repositories.

```bash
loadout config --user --output-files CLAUDE.md
loadout sync
```

You can also set a repository default for teammates who haven't set their own preference.

```bash
loadout config --output-files CLAUDE.md,.github/copilot-instructions.md

# Return to the built-in default
loadout config --unset-output-files
```

Loadout uses the first list it finds, starting with your personal settings, then the repository settings, then
the built-in defaults. It never merges lists. Run `loadout config` to see which list applies.

```text
Output files: CLAUDE.md (your user setting; overrides the repository setting CLAUDE.md, .github/copilot-instructions.md)
```

Loadout skips output files that Git tracks and generates the rest. If you see
`Skipped CLAUDE.md because Git tracks it.` and want Loadout to manage that file, stop tracking it,
[adopt it](#conflicts-and-backups), and commit the removal.

```bash
git rm --cached CLAUDE.md
loadout sync --adopt CLAUDE.md
git commit -m "Let Loadout generate CLAUDE.md"
```

When teammates pull that commit, Git removes the file from their working copies. The Loadout hooks regenerate it.
Anyone without hooks can run `loadout init`.

Use Markdown paths relative to the repository root. Loadout creates missing directories such as `.github/`.

- Keep output files outside `.git/`, `.githooks/`, `.loadouts/`, `.loadout-backups/`, and your fragments directory.
- The repository's list can't include a fragment that a loadout uses.
- Choose names that differ by more than capitalization. On a case-insensitive filesystem, `AGENTS.md` and
  `Agents.md` refer to the same file.

When you remove a path from the list, the next sync deletes the generated file if it's unchanged. If you've edited
it, Loadout keeps your copy, stops managing it, and tells you whether Git still ignores it. Until you sync,
`loadout` and most other commands show which files will be added or removed.

### Injected Guidance

Every generated file starts with a short note for your agent. It says which files to edit and how to link and sync
them, so the agent doesn't edit the generated file.

```markdown
Loadout generates this file. Edit the source fragment in `fragments/`. Link new fragments with `loadout fragment link <path> --to default`. Run `loadout sync` after edits. Skip rereading instructions you already have.
```

The note names your active loadout and your fragments directory. It isn't a fragment, so it doesn't appear in your
loadouts or the fragment count. The character counts that Loadout reports cover the whole file, including the note.

Turn the note off for everyone in the repository, or for yourself in every repository. If either setting is off,
Loadout leaves the note out. Run `loadout config` to see which setting applies.

If Loadout can't read a settings file, it can't tell whether you turned the note off. It leaves the note out and warns
you until you fix the file.

```bash
loadout config --inject-guidance off
loadout config --user --inject-guidance off
```

To use your own wording, turn the note off and link a fragment that says what you want.

If your repository has indexed documents, you can add a [reading hint](#reading-hint-for-agents) to the note.

A new release of Loadout can change the note. Your output files are then out of date until the next sync.

### Settings Files

Use `loadout config` to change repository settings in `.loadout.json`. These include the default loadout, output
files, [injected guidance](#injected-guidance), the [reading hint](#reading-hint-for-agents), the directory for
copied fragments (the *fragments home*), trusted hosts, and the copy size limit. In shared mode, commit this file so
your team gets the same settings.

Use `loadout config --user` to choose your own output files or turn off injected guidance. It works even outside a
repository. Loadout saves your preferences in `${XDG_CONFIG_HOME:-$HOME/.config}/loadout/config.json` on macOS and
Linux, or `%APPDATA%\loadout\config.json` on Windows.

Loadout keeps track of the active loadout and the files it manages in `.loadout.local.json`. Don't edit or commit it.

If Loadout can't tell which output files to use, it warns you and keeps managing the files it already knows about.
`loadout fragment copy` won't run until the repository settings are valid.

- If Loadout can't read a settings file, check for merge conflicts, JSON syntax errors, or a value of the wrong
  type. Fix the file by hand. Saving a change with `loadout config` replaces the unreadable file and loses the
  other settings.
- If the warning names an invalid value, fix it by hand or with the matching `loadout config` option. Saving a
  repository setting also removes any other invalid values. `loadout config --user --inject-guidance` keeps them.

A path in your personal list might fall inside the fragments directory in one repository. Loadout warns you and
skips that path there. If that leaves your list empty, it falls back to the repository's list.

### Ignore Rules

Loadout writes ignore rules for generated files and local state to `.git/info/exclude` in your clone.
Your team's `.gitignore` stays unchanged.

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

- The leading slash anchors each rule to the worktree root. For example, `/CLAUDE.md` leaves
  `packages/api/CLAUDE.md` visible to Git.
- Worktrees share one exclude file. Each has its own section, labeled `worktrees/<name>` for linked worktrees.
  Git applies every section to every worktree, so a file stays ignored as long as any worktree lists it.
  When you delete a worktree, the next sync removes its section.
- In local mode, the repository section also lists `/.loadout.json` and `/.loadouts/`. Each worktree's section
  includes its fragments directory. If you change that directory, the old one stays ignored until you switch to
  shared mode. Existing loadouts may still link to fragments there.
- `loadout use`, `loadout sync`, and `loadout init` update only Loadout's sections. In local mode,
  `loadout config --fragments-home` updates them too. If Loadout can't update the rules, it still writes the
  output files and explains how to fix the problem.
- Loadout sets up ignore rules and hooks only when you run it at the root of the Git repository.

Some tools, such as Prettier, read `.gitignore` but not `.git/info/exclude`. If one of them picks up the output
files, add your own `.gitignore` entries.

### Conflicts and Backups

Loadout checks for changes before overwriting a file. If you wrote the file yourself or edited it since the
last sync, `loadout use`, `loadout sync`, and `loadout init` leave all output files alone, exit with status 1,
and show you what to do next.

```text
No output files were changed. Resolve these conflicts first:
  • CLAUDE.md: Loadout did not generate it
To back it up and let Loadout replace it, run:
  loadout init --adopt CLAUDE.md
You can also move it into a fragment, or change the output files with 'loadout config'.
```

`--adopt` copies the file to `.loadout-backups/<UTC timestamp>/<path>.backup` and then replaces it. Repeat `--adopt` for
each file. For a hand-written file, Loadout also shows you how to keep the original instructions as a fragment.

```text
Warning: Backed up CLAUDE.md to .loadout-backups/20261223T102937Z/CLAUDE.md.backup; Loadout did not generate it.
To keep its guidance, move it into a fragment and link it:
  mkdir -p fragments
  mv .loadout-backups/20261223T102937Z/CLAUDE.md.backup fragments/claude.md
  loadout fragment link fragments/claude.md --to default
  loadout sync
```

- `--adopt` won't replace a directory, a symbolic link, a linked fragment, or a file inside a symlinked directory
  or nested Git repository. Move the file or choose a different output path.
- Loadout recognizes its files by the checksums in `.loadout.local.json`. If you lose that file, you may need to
  adopt files Loadout generated earlier.
- If a file already matches the generated content but Loadout has no record of writing it, Loadout leaves it
  alone and shows you how to adopt it.
- Loadout finishes all backups before changing any output files. If a backup fails, your files stay untouched.
- If a later write fails, the command exits with status 1, lists the files it wrote, and shows you how to finish
  the sync.
- Git ignores `.loadout-backups/`. Loadout never deletes your backups.

### Copying External Fragments Safely

`loadout fragment copy` accepts local `.md` files and direct HTTPS links to Markdown files. For remote copies,
the hostname must match one the repository trusts. Loadout rejects redirects, HTML, and encoded responses.
The size limit is 200,000 bytes. You can lower it with `loadout config --maximum-fragment-bytes <bytes>`.

On GitHub, use the raw file URL on `raw.githubusercontent.com`. A `blob/...` link points to an HTML page.

The copy command leaves the fragment unlinked. Review it before adding it to a loadout, since your agent
will treat the text as instructions.

### Auto-Sync with Git Hooks

When you switch branches or merge, Git updates your fragments but leaves ignored output files alone. A new
worktree starts without those files. In shared mode, `loadout init` sets up two hooks that run `loadout sync --auto`
after a branch switch, `git worktree add`, or a merge that finishes without conflicts.

Run `loadout sync` yourself after a rebase (including `git pull --rebase`) or after you resolve and commit a
conflicted merge. Neither hook runs when you finish those operations.

`loadout init` writes `.githooks/loadout/post-checkout` and `.githooks/loadout/post-merge` for you to commit.
It registers both scripts in this clone's Git config and leaves `core.hooksPath` and your other hooks alone.
Run `loadout init` once per clone. Linked worktrees share the same hook registrations.

Automatic registration requires Git 2.54 or later. On older versions, `loadout init` writes the scripts and
prints the lines to add to your own hooks.

```sh
# post-checkout
if [ -x .githooks/loadout/post-checkout ]; then .githooks/loadout/post-checkout "$@" || :; fi

# post-merge
if [ -x .githooks/loadout/post-merge ]; then .githooks/loadout/post-merge "$@" || :; fi
```

Run `git rev-parse --git-path hooks` to find your hooks directory. Make sure both hook scripts are executable.

`loadout sync --auto` uses the repository default loadout. If there's no default, it uses the active loadout.
If neither is set, it does nothing. Use `loadout config` to set the default.

```bash
loadout config --default-loadout <name>
```

- If you pick another loadout with `loadout use`, switching branches restores the repository default (if set).
- If a [conflict](#conflicts-and-backups) blocks the sync, Loadout reports it. Your Git command still finishes.
- In shared mode, `loadout init` rewrites its two scripts on every run and leaves everything else in `.githooks/` alone.
- To turn a hook off in one clone, run `git config --local hook.loadout-post-checkout.enabled false`, or use
  `loadout-post-merge` for the other. `loadout init` respects the setting.
- If the hooks are registered and your own hooks also call these scripts, or `core.hooksPath` points at
  `.githooks/loadout/`, each event triggers two syncs.
- The hooks look for `loadout` on your `PATH` and then in common install directories. Set `LOADOUT_BIN` to an absolute
  path to use another build.

### Worktrees and Cloud Sessions

Some agent tools create worktrees or cloud sessions without running Git hooks. If the generated files are missing,
run this command in the worktree. In a cloud setup script, run it after installing Loadout.

```bash
loadout sync --auto
```

---

## Reading Documents

A lean loadout can point to longer documents that agents read when a task needs them. `loadout read` shows what a
document covers, then prints only the parts you select. It works on the files you already have. You don't need a
loadout, any settings, or a network connection.

Without options, it outlines a `.md` file. Each line shows the line range, heading level, and title.

```bash
loadout read docs/deployment.md
```

```text
1:56 # Deployment
3:30 ## Local
12:30 ### Examples
31:56 ## CI
42:56 ### Examples
```

Select a section by its exact title, or use a line range when a title appears more than once. A section includes its
subsections. You can repeat and combine both options to read several parts at once.

```bash
loadout read docs/deployment.md --section Local
loadout read docs/deployment.md --lines 42:56
loadout read docs/deployment.md --section Local --lines 42:56
```

Outlines and `--section` need a file with the `.md` extension. Line ranges work in any UTF-8 text file, including
code. Both ends are included, and lines past the end of the file are left out.

```bash
loadout read src/Main.kt --lines 1:40
```

- Parts print in file order. Overlapping and adjacent parts merge into one. If separate parts remain, each one follows
  a header such as `@@ lines 42:56 @@`, which is not in the file.
- If any part can't be found, Loadout prints nothing to standard output, explains the problem on standard error, and
  exits with status 1.
- If a code fence is never closed, Loadout can't tell where sections start. The error names the line that opens the
  fence and suggests a `--lines` command, which still works. Close the fence to read by section again.
- The file must be inside the repository and outside its Git directory. Outside a repository, it must be inside the
  working directory. Symbolic links can't lead anywhere else.

### Adding an Index

An outline lists what a document contains. An index also tells agents when to read each section and what to read first.
Add a section titled exactly `Index`, and `loadout read docs/deployment.md` prints that section instead of the outline.

```markdown
## Index

| Section | Use When | Prerequisites |
|---|---|---|
| [Local](#local) | Running the services on your machine. | None |
| [CI](#ci) | Changing the pipeline. | [Local](#local) |
```

Write one row per section. Each link label must match the section's title exactly and link to its heading's anchor.
Each indexed title must be unique in the document. Keep a section's children under one row when they belong together.

Under `Prerequisites`, link to the sections to read first, or write `None`. Agents can read a section and its
prerequisites in one call when they share a document. A prerequisite in another document needs a separate call.

```bash
loadout read docs/deployment.md --section Local --section CI
```

Run `loadout read --help` for the same formats and for ways to recover when a read fails.

### Reading Hint for Agents

If your repository uses indexed documents, turn on a short hint that teaches agents how to read them.

```bash
loadout config --indexed-docs on
loadout sync
```

The hint follows the [injected guidance](#injected-guidance) in every generated file.

```markdown
Browse with `loadout read <file>`. Repeat `--section 'Exact Title'` per file for relevant sections and prerequisites. Update authored indexes when headings change.
```

The hint is off by default. The setting belongs to the repository and changes only this text. `loadout read` works the
same either way, with or without an index.

Turning injected guidance off removes the hint too. Run `loadout config` to see whether the hint will appear and which
setting leaves it out.

```text
Injected guidance: off (your user setting)
Reading hint: off (your user settings turn injected guidance off)
```

---

## Why Fragments?

The value compounds as the fragment library grows:

- **Reuse across projects.** Write your naming conventions, architecture rules, or review ideology once. Reference them from any repo.
- **Specialize per task.** A loadout for feature work includes testing guidance. A loadout for code review includes review ideology. Neither carries the other's baggage.
- **Update shared guidance once.** After editing a fragment or updating your library, run `loadout sync` to pick up the changes.
- **Keep it readable.** A short Markdown file about one topic is easy to review and edit.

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
