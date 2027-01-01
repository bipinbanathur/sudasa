# Architecture

One desktop application in two Maven modules:

- `sudasa-core`: data and rules, no user interface. SQLite (`Database`), the tree (`Workspace`), files (`DocumentStore`), `PlanService` (plans), `Settings`, `InstructionFiles`, `BackupService`, `MarkdownRenderer`. `AppContext` opens them together.
- `sudasa-app`: the JavaFX window.

Decisions:

- **Documents are ordinary Markdown files**; the database holds only their place in the tree. Files can be edited elsewhere, and a save never overwrites an outside edit without keeping it.
- **Built-in activities** are listed in `ModuleRegistry`. Adding one there puts it in the tree.
- **Built-in pages** open from tree items through `node.view`, such as `plans.year`, so a renamed item still works.
- **What a plan view shows** is decided only in `PlanService.Snapshot.inPeriod`.
- **Schema changes** are appended to `Database.MIGRATIONS`. Released entries never change.
- **The preview is closed off**: raw HTML is shown as text, and the page can't run scripts or load from the internet.
- **JavaFX stays level with the newest Java.** Java 26 dropped `jdk.jsobject`, which JavaFX 21 took from the JDK; newer JavaFX brings its own.
- **All dependencies must be real Java modules**, because jlink can't package automatic ones.
- **Data is kept in the user folder, not Documents**, which Windows often syncs to OneDrive.
