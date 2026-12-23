# Register references without owning the project's hooks directory

> **Historical plan.** [Finish configurable output files safely](configurable-output-files.md) supersedes this registration strategy. The completed steps and validation below describe the implementation at `8dc18e1`.

## Contract

- Shared initialization leaves `core.hooksPath` unchanged and uses Git's default hooks directory when it is unset.
- Loadout owns only `.githooks/loadout/post-checkout` and `.githooks/loadout/post-merge`. Initialization refreshes these files individually and preserves all other project hook scripts.
- Register one guarded forwarding call per event, labeled `# Loadout hook`, unless that current call already exists somewhere in the configured hooks directory.
- Preserve existing shell hook bodies and arguments. Place the call before the body so an existing `exit` or `exec` cannot bypass it.
- Preserve older scripts and integrations without migration or cleanup. An older integration may cause a second harmless `sync --auto` call.
- Git may point directly to the Loadout script directory; that configuration needs no forwarding calls.
- Report non-shell hooks that need dispatcher integration without rewriting them.

## Architecture

- `ConfigureGitHooksUseCase` resolves configuration, invokes registration, and saves the current Loadout scripts.
- `RegisterGitHooksUseCase` decides which callouts are missing, plans shell-hook edits, and saves only required changes.
- `GitHooksRepository` exposes directory resolution and script loading/saving. Its file-backed adapter performs file I/O without registration policy.
- `GitHookScript` is the canonical script model.

## Implementation

- [x] Move registration decisions out of the data adapter and into a domain use case.
- [x] Give Loadout scripts their own paths and remove whole-directory replacement and recursive deletion.
- [x] Express checkout and merge callout presence explicitly in BDD contexts, including both asymmetric missing-callout cases.
- [x] Cover existing scripts, dispatcher callouts, legacy integrations, repeated synchronization, and linked worktrees.
- [x] Document script ownership and the absence of automatic legacy migration.
- [x] Run final Gradle checks and refresh the development clone's registration.

## Validation

Run focused hook scenarios while iterating, then `./gradlew --offline --no-daemon check` using the existing caches. All automated tests use isolated temporary repositories.

After checks pass, run the built CLI's `init` in the development clone. Verify that both legacy and current callouts remain, unrelated scripts are preserved, and a second initialization leaves registered hooks unchanged.

Completed validation: the full Gradle check passed 1,025 host tests, lint, and cross-target compilation. Both legacy project scripts retained their original hashes after initialization. Each registered hook contains one current callout and its preserved legacy callout; a second initialization left registered files' contents and modification times unchanged.
