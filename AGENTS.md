# AGENTS

Add repo-specific instructions above or below the managed facts block. Keep manual guidance outside the generated markers.

<!-- BEGIN app-wabbit-dev managed facts -->
## Generated Facts

- Workspace config source of truth: `root.clj` at the workspace root.
- Use `dev where` from this repo to confirm the inferred workspace, repo, and project context.
- Canonical repo target: `kotlin-lang-html`. Useful entrypoints: `dev project show kotlin-lang-html`, `dev build kotlin-lang-html`, `dev check kotlin-lang-html`.
- Setup-managed files are regenerated with `dev setup kotlin-lang-html`; avoid hand-editing stamped generated files.
- Sanctioned override files in this repo: `build.extra.gradle.kts`, `settings.local.gradle.kts`.
- Review `kotlin-conventions.md` before editing Kotlin code in this repo.
- Configured project types: `kotlin/kmp`. Docs: `dokka`.
<!-- END app-wabbit-dev managed facts -->
