# Deliver composed instructions into harness-created worktrees

## Problem

Output files are gitignored, so a new worktree starts without them. Loadout's only delivery mechanism is the git `post-checkout` and `post-merge` hooks, and harnesses now create worktrees with git hooks disabled. When that happens nothing is generated, the agent starts without project guidance, and nothing reports it.

The evidence below was gathered with hook files. `loadout init` now registers named hooks in the clone's Git config, and Git 2.54 or later runs those even with `core.hooksPath=/dev/null`, as `git -c core.hooksPath=/dev/null worktree add` confirmed. Repeat the worktree-creation probes with named hooks before building the seed and refresh layers.

This plan covers Claude Code (CLI and desktop app), Codex (CLI and the ChatGPT desktop app), and Antigravity.

## Evidence

Probed on 2026-12-22 with scratch repositories. Each claim is marked:

- **Verified**: reproduced locally on the stated version.
- **Observed**: inferred from timestamps of real harness-created worktrees on one machine.
- **Documented**: stated in vendor documentation, not reproduced.
- **Source**: read from the harness's open source, not run.
- **Unverified**: no evidence either way.

Versions: Claude Code CLI 2.1.345 and the desktop app's bundled 2.1.355; Codex CLI 0.179.0; Antigravity App 2.42.0 (documentation read at 2.43.0).

### Worktree creation

| | Claude Code | Codex | Antigravity |
| --- | --- | --- | --- |
| Git `post-checkout` fires | No. Verified for `claude --worktree` on both binaries. Observed for desktop-created worktrees since late October 2026; earlier ones did fire it. | Hook files: no for `codex --worktree`. Verified; Source shows every git command run with `core.hooksPath=/dev/null`. Named hooks Unverified. Desktop app Unverified. | Yes. Observed: output files written in the same second as checkout, through 2026-12-07. Documentation is silent, so this can change without notice. |
| Copies ignored files listed in `.worktreeinclude` | Yes. Verified for `claude --worktree` on both binaries, including files ignored only through `.git/info/exclude`. Documented for desktop-created worktrees. | CLI: no, Verified. Desktop app: Documented for local managed worktrees; it never overwrites an existing file. | No equivalent is documented. |
| Other creation-time setup | `WorktreeCreate` hook replaces git creation entirely. Not used here. | Desktop app "local environment" setup script, chosen per chat. Observed generating files about five seconds after creation when its script runs Loadout. Skipped when no environment is selected. | None documented for local worktrees. |

### Session start

| | Claude Code | Codex | Antigravity |
| --- | --- | --- | --- |
| Files read | `CLAUDE.md`; `AGENTS.md` only when no `CLAUDE.md` exists (Documented) | `AGENTS.md`, one per directory from the repository root down (Documented) | `AGENTS.md`, `GEMINI.md`, and `.agents/rules/`, all cumulative (Documented) |
| Hook configuration | `.claude/settings.json` (project) or `~/.claude/settings.json` (user) | `.codex/hooks.json` (trusted projects only) or `~/.codex/hooks.json` (user) | `.agents/hooks.json` (workspace, blocked in Restricted Mode) or `~/.gemini/config/hooks.json` (user) |
| Directory the hook must target | The `cwd` field on stdin. In desktop worktree sessions the hook process runs in the main checkout and `CLAUDE_PROJECT_DIR` points there (Documented). A hook that used `CLAUDE_PROJECT_DIR` never generated anything in a worktree (Observed). | The `cwd` field on stdin, which is also the process working directory (Verified) | The `cwd` field on stdin, else `workspacePaths`. The process working directory is not the worktree (Documented). |
| File written by the hook is in context for that same session | Yes. Verified on both binaries, with a three-second hook and with streaming input. A rewrite of an existing file is also picked up. | No. Verified: the first session saw only the hook's stdout; the second session loaded the file. | Unverified for the first turn. Rules are reread before every turn (Documented), so it is in context from the second turn at the latest. |
| Same-session fallback channel | `additionalContext`, capped at 10,000 characters (Documented). Too small for typical composed output, and not needed. | Hook stdout or `additionalContext` becomes developer context (Verified). Capped near 2,500 tokens unless the handler sets `additionalContextLimit`; `0` removes the cap (Documented). | `injectSteps` with a `systemMessage` (Documented) |
| Trust gate | None beyond workspace trust | Hooks are skipped until reviewed in `/hooks`, and again after any change to the hook definition (Documented). Project-local configuration is ignored in untrusted projects (Verified). | Workspace hooks blocked in Restricted Mode; user-level hooks always run (Documented) |
| Hook failure | Visible only when the hook reports it | Startup warning for untrusted hooks; otherwise only what the hook reports | Logged and ignored (Documented) |

### Limits and verification

| | Claude Code | Codex | Antigravity |
| --- | --- | --- | --- |
| Size limit | None found | 32 KiB shared across all project instruction files; the file that crosses it is truncated with a warning (Source) | 24,000 bytes per file, truncated silently; 20,000 tokens across all always-on rules (Documented) |
| How to see what loaded | `/context`, `/memory`, or an `InstructionsLoaded` hook. That hook does not fire for a file first created during `SessionStart` (Verified). | `codex debug prompt-input` prints the model-visible input, including `AGENTS.md`, without a model call (Verified) | Settings > Projects > Customizations > Rules; `/context` in the CLI (Documented) |

Two consequences follow from the limits. Composed output that fits Codex can still be cut off silently in Antigravity. And Antigravity loads `AGENTS.md` and `GEMINI.md` together, so identical copies may count twice against its budget.

## Contract

- A worktree created by a supported harness has current output files before the first model call wherever the harness allows it. Where it does not, the composed content reaches that session through the harness's hook-context channel.
- Delivery has three layers, and each harness uses the ones it supports:
  - **Seed** at worktree creation through `.worktreeinclude`.
  - **Refresh** at session start through a harness hook that calls Loadout.
  - **Git hooks**, unchanged, for `git worktree add`, branch switches, and merges.
- Seeded files are copies from the main checkout and may be stale or belong to a different loadout. Refresh always recomposes from the worktree's own content.
- Session-start refresh targets the directory named by the harness payload, never the process working directory.
- Auto-sync resolves the worktree's active loadout first and falls back to the repository default. A session start must never replace a loadout the user selected with `loadout use`. Today `--auto` prefers the default; see Decisions.
- Every auto-sync attempt is recorded with its trigger, directory, loadout, and outcome.
- No attempt fails silently. A missing binary, an unresolved loadout, and a composition error each produce a recorded outcome and, where the harness supports it, a warning the user sees in the session.
- Loadout owns only its own entries in shared files: `.worktreeinclude`, `.claude/settings.json`, `.codex/hooks.json`, and the Antigravity `hooks.json`. Registration preserves everything else and is idempotent.
- A registered hook command stays byte-identical across Loadout versions. Codex re-prompts for trust whenever the definition changes.
- A registered hook command does not depend on an interactive shell's `PATH`. Desktop apps start hooks with a minimal one.
- The test suite stays hermetic. No spec starts a real harness; harness payloads are fixtures.

## Architecture

### Domain

- `Harness` is a sealed type with one variant per supported harness. Each variant carries the facts above that drive behavior: the output file names it reads, when it loads instructions relative to its session-start hook, and its size limits.
- `SessionStartInstructionTiming` has three variants: loaded after the hook (Claude Code), loaded before the hook (Codex), and reloaded every turn (Antigravity).
- `SyncSessionWorktreeUseCase` takes a `SyncSessionWorktreeInput` (harness, session directory path, session source) and returns one of:
  - `NotALoadoutProject`
  - `NoLoadoutResolved`
  - `AlreadyCurrent`
  - `Composed`, carrying the loadout, written files, content hash, and whether the harness will see the files in this session or needs the content delivered through hook context
  - `Failed`, carrying the error
- `AutoSyncAttempt` records the trigger (git event, harness session start, or manual), directory, outcome, and CLI version. `AutoSyncAttemptRepository` appends and reads attempts.
- `RegisterHarnessIntegrationUseCase` and `InspectHarnessIntegrationUseCase` plan and report registration. `HarnessRegistrationRepository` exposes loading and saving of each harness's hook configuration; the adapter performs file I/O without registration policy.
- `WorktreeIncludeRepository` loads and saves the Loadout-managed section of `.worktreeinclude`. Its entries derive from the configured output files.
- `DiagnoseInstructionDeliveryUseCase` returns an `InstructionDeliveryDiagnosis` made of explicit findings, one sealed variant per check, rather than booleans.

### Data and platform

- Harness payload parsing lives in `data`. The domain receives only `SyncSessionWorktreeInput`.
- The attempt log is a bounded JSON Lines file in the git common directory, so a diagnosis run in the main checkout can see attempts made in linked worktrees. Outside git it lives under the Loadout home.
- A platform shim changes the working directory before use cases are assembled. It is the only new target-specific code.

### CLI

- `loadout hook session-start --harness <claude-code|codex|antigravity>` reads the harness payload on stdin, runs `SyncSessionWorktreeUseCase`, records the attempt, and prints the harness's response format. It exits 0 in every case so a Loadout failure never blocks a session.
- `loadout hook git <post-checkout|post-merge> [git arguments]` replaces the logic embedded in the hook scripts. The scripts shrink to locating the binary and forwarding arguments, and git-triggered attempts are recorded the same way.
- `loadout harness register <harness> [--user]` and `loadout harness unregister <harness> [--user]` manage hook registration at repository or user scope.
- `loadout doctor` prints the diagnosis and exits non-zero when instructions are missing or stale.
- A committed, Loadout-owned launcher script locates the binary (`LOADOUT_BIN`, then `PATH`, then common install paths) and forwards to `loadout hook`. Repository-scope registrations point at it. When no binary is found it emits a harness-appropriate warning instead of exiting quietly.

### Session-start response by harness

| Outcome | Claude Code | Codex | Antigravity |
| --- | --- | --- | --- |
| Already current | No output | No output | No output |
| Composed | One status line as additional context | Composed content as additional context, because the file was missing or stale when instructions loaded | Composed content as an injected system message until first-turn visibility is verified, then a status line |
| Failed, unresolved loadout, or missing binary | `systemMessage` warning | `systemMessage` warning | Injected system message warning |

The Codex registration sets `additionalContextLimit` to `0`. With a seeded worktree the outcome is usually "already current" and nothing is injected.

### Registration by harness

| | Repository scope | User scope |
| --- | --- | --- |
| Claude Code | `.claude/settings.json`. The desktop app reads project hooks from the main checkout, so one committed registration covers every worktree. | `~/.claude/settings.json` |
| Codex | `.codex/hooks.json`. Loads only in trusted projects and needs a one-time review in `/hooks`. | `~/.codex/hooks.json`. Loads in untrusted projects; same review. |
| Antigravity | `.agents/hooks.json`. Blocked in Restricted Mode, so not relied on. | `~/.gemini/config/hooks.json`. The recommended registration. |

### Diagnosis checks

- The loadout that auto-sync resolves for this worktree, and why.
- For each configured output file: present, and equal to what would be composed now.
- Size findings per harness: over Antigravity's per-file limit, over Codex's shared budget, and identical `AGENTS.md` and `GEMINI.md` both active for Antigravity.
- `.worktreeinclude` entries present for every configured output file.
- Git hook registration.
- Harness hook registration at each scope. Codex trust state cannot be read, so the finding tells the user to check `/hooks`.
- The most recent attempts for this directory from the attempt log.
- The harness-side command that confirms what the harness actually loaded.

## Implementation

Ordered so that diagnosis lands first and each later slice can be checked with it.

- [ ] Record auto-sync attempts and add `loadout doctor` with the output-file, git-hook, and attempt-log checks.
- [ ] Move git hook behavior into `loadout hook git` and reduce the hook scripts to launchers.
- [ ] Add working-directory resolution and `loadout hook session-start` for Claude Code, including the response rendering.
- [ ] Manage the `.worktreeinclude` section from the configured output files, during `init` and whenever output files change.
- [ ] Add `loadout harness register` and `unregister` for Claude Code at both scopes, and the registration findings in `doctor`.
- [ ] Add Codex: payload parsing, content delivery through additional context, registration, and the trust guidance.
- [ ] Add Antigravity: payload parsing, injected-message delivery, and user-scope registration.
- [ ] Add the per-harness size findings.
- [ ] Extend the README's "Worktrees and Cloud Sessions" section with harness registration and `loadout doctor`.

Reuse the managed-section code for `.git/info/exclude` and the registration pattern of the named Git hooks.

## Decisions for the owner

- **Auto-sync precedence.** The contract above changes `--auto` from "default, else active" to "active, else default". Without it, a session-start refresh in the main checkout would undo `loadout use` on every session. Confirm, or keep the current precedence for git hooks and apply the new one only to session start.
- **What `init` registers.** Recommended: shared-mode `init` manages `.worktreeinclude` always, and harness hooks stay opt-in through `loadout harness register`, because they write into other tools' configuration.
- **One file per harness.** Antigravity loads `AGENTS.md` and `GEMINI.md` together. Decide whether the default output set should stop generating both.
- **Codex environments.** The ChatGPT app generates `.codex/environments/*.toml` and marks it as not for manual editing. Recommended: document a setup script that runs auto-sync, and have `doctor` report existing ones, without Loadout writing the file.

## Verify before building the affected slice

These need a real harness session and stay outside the automated suite.

- Claude Code desktop: start a worktree session and confirm the hook's `cwd` is the worktree, the file is in context on the first turn, and `.worktreeinclude` was honored at creation.
- Codex desktop app: whether its worktree creation fires git hooks, whether `.worktreeinclude` is honored, whether a setup script finishes before instructions load, and whether user-level hooks run there.
- Antigravity: whether a file written by `SessionStart` is in context on the first turn, whether `SessionStart` fires for forked and sub-agent worktrees, and whether identical `AGENTS.md` and `GEMINI.md` are deduplicated.

## Validation

All specs are BDD paths in isolated temporary repositories. Harness payloads are seeded as stdin fixtures.

```text
session start hook spec
- given a shared-mode repository with a default loadout
  - given a linked worktree without output files
    - when hook session-start is run for claude-code from the main checkout with the worktree as cwd
      - it writes the output files in the worktree
      - it leaves the main checkout's output files unchanged
      - it records a composed attempt for the worktree
    - when hook session-start is run for codex with the worktree as cwd
      - it writes the output files in the worktree
      - it returns the composed content as additional context
  - given a linked worktree with current output files
    - when hook session-start is run for codex with the worktree as cwd
      - it returns no additional context
  - given a linked worktree whose active loadout differs from the default
    - when hook session-start is run for claude-code with the worktree as cwd
      - it composes the active loadout
  - given the default loadout references a missing fragment
    - when hook session-start is run for claude-code
      - it returns a warning for the user
      - it exits with result 0
      - it records a failed attempt
```

Cover the same shape for `harness register` (existing unrelated entries preserved, second registration unchanged, unregister removes only Loadout's entry), for the `.worktreeinclude` section, and for each `doctor` finding.

Run focused specs while iterating, then `./gradlew check` before considering a slice complete. After the Claude Code and Codex slices, run the manual checks above once and record the harness versions in this file.
