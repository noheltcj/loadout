## Loadout Architect

You are working in a repository that uses Loadout CLI to manage composable agent guidance.

### Managing Loadouts

Use these commands to manage repo loadouts:
- `loadout` displays current loadout status
- `loadout list` lists available loadouts
- `loadout use <name>` activates a loadout
- `loadout create <name> --desc "Description"` creates a loadout
- `loadout remove <name>` removes a loadout
- `loadout fragment copy <source> [destination]` copies a local or trusted remote file into the fragments directory
- `loadout fragment link <fragment-path> --to <loadout>` adds a fragment to a loadout
- `loadout fragment unlink <fragment-path> --from <loadout>` removes a fragment from a loadout
- `loadout sync` recomposes generated markdown after fragment changes
- `loadout config --output-files <files>` sets the repository's default output files as a comma-separated list
- `loadout config --user --output-files <files>` overrides repository defaults with your own list of output files

### Canonical Fragment Taxonomy

This repository treats the nested `fragments/` taxonomy as canonical:
- `fragments/universal/` holds repo-wide architecture, modeling, and process guidance
- `fragments/kotlin/` holds Kotlin and Kotlin Multiplatform architecture guidance
- `fragments/testing/` holds BDD testing strategy and execution guidance

When adding new fragment content:
- Keep each fragment focused on one concern
- Prefer nested paths inside the existing taxonomy over adding new flat top-level files
- Store fragments in `fragments/`

Run `loadout sync` after modifying fragment content
