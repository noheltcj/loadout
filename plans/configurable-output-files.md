# Finish configurable output files safely

**Status** — Implemented. The text below describes the code at `8dc18e1`, before the repairs.

This is the implementation plan for the repairs. It supersedes the earlier `plans/configurable-output-files.md` draft (see `26c6bd0`) and the registration strategy in [the completed hook plan](git-hook-registration.md). Ticked items are done, and unticked items remain.

## Decision

Build on the existing branch. It already resolves whole lists in the order **user → repository → built-in**, validates nested Markdown paths, explains which setting won, backs up files, and tests real Git workflows. Preserve those features, the existing `config` commands, `--std-out`, and the three built-in filenames.

The remaining question is who owns each file. Choosing an output path indicates where a developer wants guidance. It does not authorize Loadout to replace someone’s edits, change a tracked file, or consume a fragment as its own output.

Ship the repairs in the order below. Publishing a committed default and delivering instructions through agent-specific hooks are separate projects.

## 1. Inspect the entire change before writing

- [x] Introduce `PlanOutputChangesUseCase` with a `PlanOutputChangesInput` and a sealed action per path. Share the result between [status](../src/commonMain/kotlin/domain/usecase/CheckLoadoutSyncUseCase.kt) and [activation](../src/commonMain/kotlin/domain/usecase/ActivateComposedLoadoutUseCase.kt). Keep planning read-only. The CLI renders the decisions.
- [x] Resolve settings once. Render the final file content once, including the loadout name and fragment count. Compare the bytes the writer will emit with the actual file. Switching to a clone with identical guidance must update the header. Report missing files, edits, conflicts, and outstanding cleanup in status. Remove the body-only `contentHash` shortcut for output freshness.
- [x] Inspect the union of requested paths and previously managed paths. Validate stored paths again before filesystem access. Reject file/directory pairs such as `first.md` and `first.md/second.md` in [list validation](../src/commonMain/kotlin/domain/policy/OutputFilesValidation.kt), including case aliases. Check existing parent components before creating anything. Never schedule a removal that could delete a requested path through a case-only rename or alias.
- [x] Collect linked fragments across **all** loadouts, including sources outside `fragmentsHome`. Compare normalized paths and resolved aliases. A requested output that overlaps a source is a conflict. A former output now used as a source must be released intact. If the loadout inventory cannot be read, report the error before mutation.

Apply checks to the effective list on every filesystem activation, including a hand-edited setting, a user override, and a hook invocation. Reject invalid explicit settings before saving them. A repair or fallback must never turn a collision into permission to overwrite a file. Keep `--std-out` independent of output inspection, Git, and state writes.

### Ask Git which files it tracks

- [x] Replace the binary index parser (`FileBasedGitIndexRepository`) with a batch query through `GitIndexRepository`. Use [`git ls-files --cached -z`](https://git-scm.com/docs/git-ls-files) with literal paths, from the worktree root. Include old paths before deciding what to prune. Protect tracked paths even if their working copies are missing. Cover version 4 indexes and linked worktrees.
- [x] Keep Git process execution in `data` behind an argument-vector runner with an explicit working directory, separate stdout and stderr, and an exit status. Keep platform shims small. Use [`git rev-parse`](https://git-scm.com/docs/git-rev-parse) for Git-owned paths and the common directory. Avoid shell interpolation and changes to the parent process environment.
- [x] Distinguish a non-Git workspace, a successful lookup, and unknown tracking state. Outside Git, ordinary composition and file sync still work. If Git is unavailable or lookup fails in a repository, stop before mutating outputs and report why. Never translate a failed lookup into an empty tracked set.

## 2. Make ownership explicit

- [x] Separate the active selection from a per-path record of the last bytes Loadout wrote in [local state](../src/commonMain/kotlin/domain/entity/LocalLoadoutState.kt). Retain each path’s digest when the active loadout is removed. An absent, unreadable, or unrecognized record supplies no ownership evidence. Report unreadable state.
- [x] Replace the [header-only fallback](../src/commonMain/kotlin/domain/usecase/InspectOutputPathUseCase.kt) with the rules below. A generated header can help describe a file to the user. It cannot prove the file is unchanged.

Apply the first matching rule after validation. A release drops Loadout’s claim on a path and keeps the file intact.

| Path and evidence | Planned action |
| --- | --- |
| Tracked by Git, requested or previously managed | Preserve it, release any old claim, and report the skipped path. Never recreate, replace, ignore, or prune it on behalf of this worktree. |
| Dropped path now used as a fragment, a link, or a path beneath a linked parent | Release it without following the link. |
| Dropped path already absent | Forget its record. |
| Dropped regular file matching its recorded digest | Remove it. |
| Any other dropped path, including an edited file or a link | Release it and explain why. |
| Requested unsafe path, linked parent, symbolic link (including a dangling link), directory, or other non-regular occupant | Report a conflict. Never follow a link to write or delete its target. |
| Requested path absent | Create it and record its digest. |
| Eligible file explicitly named by `--adopt` | Back it up, replace it only if needed, and record its digest. |
| Requested regular file already equal to the rendered bytes | Leave it alone. Retain a matching record and release a stale one. Equality alone grants no new ownership. |
| Requested regular file matching its previous digest, with different desired bytes | Replace it and update its digest. |
| Any other requested file | Preserve it and report a conflict. |

**Proposed adoption workflow.** Allow repeatable `--adopt <path>` on manual `init`, `use`, and `sync`. Each argument must identify a requested, untracked regular file with unknown ownership or edits. Back up its exact bytes before taking ownership, even if the bytes already match. Reject unrelated paths, tracked files, links, fragment collisions, `--auto`, and `--std-out`. Show a concrete retry command for an eligible conflict. A user can also move the file into a fragment or change the output list.

Unresolved conflicts block the entire output change with exit 1 before backups, output writes, pruning, selection changes, or ignore edits. Skipped tracked files are advisory. If all targets are tracked, report that no local outputs were generated and identify the protected files. Remove the post-deletion `git rm` advice and the tracking flag on `RemovedOutputFile`.

## 3. Make application and recovery predictable

- [x] Refactor the writer (`WriteComposedFilesUseCase`) to apply only the planned actions. Complete all required [backups](../src/commonMain/kotlin/domain/usecase/BackUpOutputFilesUseCase.kt) before changing outputs. If any backup fails, leave every output untouched. Surface completed backup paths on stderr even if a later step fails.
- [x] Recheck the occupant before destructive actions. Stop if the file changed since inspection. Use temporary siblings and atomic replacement for file and state writes. Keep a record for every successful write and every outstanding removal. Update the active selection after the requested writes succeed.
- [x] In pruning (`PruneOutputFilesUseCase`), forget an old path only after removal, confirmed absence, or deliberate release. A failed deletion retains its old digest and ignore claim. Return a nonzero result that names the failure. Replan on retry so an intervening edit causes release instead of deletion. If state persistence fails, stop and treat unrecorded bytes conservatively on retry.
- [x] Reconcile ignore rules from actual managed paths, including pending cleanup. Keep existing ownership sections as bookkeeping. Git applies the [common exclude file](https://git-scm.com/docs/gitignore) to every linked worktree, so the effective patterns are their union. Preserve other live worktrees’ claims and unrelated lines. Serialize shared-file updates and drop obsolete claims when their worktrees disappear.
- [x] Report “kept and no longer managed” on release. Only promise visibility in Git after checking it. Keep the warning if ignore reconciliation fails and retry it even when all outputs are current.

## 4. Simplify initialization and Git integration

- [x] Fix [initialization with existing loadouts](../src/commonMain/kotlin/domain/usecase/InitializeLoadoutProjectUseCase.kt). Preserve a valid active selection. In a fresh clone with no active selection and a valid repository default, compose that default during `init`. With no resolvable selection, name the next action. For a new repository, plan against the proposed empty default before persisting it. A conflict must leave `init` safe to retry with `--adopt`.
- [x] Keep the branch’s Git-triggered selection policy for this repair. `sync --auto` prefers the configured default, then the active selection when the default is unset. With neither it exits 0 without writing. Fix the misleading help and README. Defer session-start precedence to the harness work.
- [x] Replace directory scanning and shell edits (`RegisterGitHooksUseCase`) and the handwritten config parser (`FileBasedGitConfigRepository`) with repository-local [named hooks introduced in Git 2.54](https://github.blog/open-source/git/highlights-from-git-2-54/). Detect support. Register distinct Loadout names for `post-checkout` and `post-merge` using `git config --local`. Verify effective registration with [`git hook list --show-scope`](https://git-scm.com/docs/git-hook) and exercise the events in tests.
- [x] Preserve existing hooks, dispatchers, disabled hooks, and `core.hooksPath`. Repeated initialization must avoid duplicate event entries. Report conflicting names or explicit disablement. Leave earlier integrations intact and document possible duplicate calls. A backup script containing a forwarding line proves nothing about registration.
- [x] Keep a guarded invocation for each event. Reuse the existing Loadout launchers, forward Git arguments, skip file-only checkouts, honor `LOADOUT_BIN`, and surface missing binaries and sync failures without failing Git. A checkout lacking the launcher must still succeed. Local-mode initialization must not register hooks.
- [x] On Git without named hooks, print the guarded calls for manual integration and leave existing scripts alone. Report registration separately from output generation so an integration problem cannot hide completed writes or backup locations. State clearly that registration is local to a clone.

For example, the manual checkout call for a shell dispatcher is `if [ -x .githooks/loadout/post-checkout ]; then .githooks/loadout/post-checkout "$@" || :; fi`. Use the corresponding `post-merge` path for the merge event.

## Acceptance and handoff

Add failing cases with each slice in [the shared e2e specs](../src/commonTest/kotlin/e2e/spec), using isolated homes, Git config, and temporary repositories. Extend reusable seeds with `andThen`, make every post-command state explicit, and keep one assertion per leaf. Replace assertions that expect tracked deletion, implicit adoption, or edits to third-party scripts. Use unit tests for action selection and deterministic I/O failures.

```text
given an initialized repository with a generated AGENTS.md
  given its body was edited and a sync dropped it from the output list
    given the output list includes AGENTS.md again
      when sync --auto runs
        it preserves the edit
        it reports the conflict
      when sync --adopt AGENTS.md runs
        it saves the exact edited bytes in a backup
        it records ownership of the replacement
  given AGENTS.md was committed and the user selected only CLAUDE.md
    when sync --auto runs
      it leaves the tracked file unchanged
      it reports the preserved path
given cleanup of docs/AGENTS.md failed and permissions were restored
  when sync runs again
    it removes the unchanged stale file
  given the file was edited after the failure
    when sync runs again
      it keeps the edited file
```

| Specs to extend | Additional cases required before merge |
| --- | --- |
| `OutputBackup`, `Remove`, `Use`, `Status` | Missing or unreadable state, removal of the active loadout, identical bodies with different headers, unknown matching content, failed backup, links, and a second sync with no writes. |
| `RepositoryOutputFiles`, `UserOutputFiles`, `Sync` | Source collision in another loadout, parent/child path pair in either order, case-only rename, tracked target still requested, version 4 index, failed Git lookup, and side-effect-free stdout. |
| `IgnoreRules` | Two live worktrees with different lists. Use `git check-ignore -v` to verify the remaining claim after one releases the file and visibility after the last claim disappears. |
| `Init`, `GitHookRegistration`, `Hook` | Fresh clone, existing selection, repeated registration, backup-only dispatcher, global hooks path, existing non-shell hook, unsupported Git, actual linked checkout and merge, file-only checkout, and non-blocking failures. |

- [x] Run focused specs after each change, then `./gradlew check` from a fresh build of the revised branch. Verify real Git behavior on macOS and compile the Windows target. The review’s cached native suite passed 1,025 tests before these repairs. Several tests assert behavior this plan changes.
- [ ] Verify real Git behavior on Linux. CI has not yet run for this branch.
- [x] Update [the README](../README.md) for adoption, tracked files, retry behavior, shared ignores, and hook support. Remove the universal first-checkout guarantee and the advice to force-add an output managed by personal settings.
- [ ] Keep committed default generation, a read-only CI freshness check, and harness registration in follow-up plans. Those features can reuse the planner once the ownership and retry tests pass.
