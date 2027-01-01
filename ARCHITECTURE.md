# Architecture

One desktop application in two Maven modules:

- `sudasa-core`: data and rules, no user interface. SQLite (`Database`), the tree (`Workspace`), files (`DocumentStore`), `PlanService` (plans), `StudyService` (topics, questions and answers), `KnowledgeBase` (search in the study folders), `AiService` (Claude, OpenAI or a local model), `NewsService` (sources, stories, briefs), `PostService` (posts and their platform limits), `Settings`, `InstructionFiles`, `BackupService`, `MarkdownRenderer`. `AppContext` opens them together.
- `sudasa-app`: the JavaFX window.

All Java packages start with `com.base13.sudasa`.

Decisions:

- **Documents are ordinary Markdown files**; the database holds only their place in the tree. Files can be edited elsewhere, and a save never overwrites an outside edit without keeping it.
- **Built-in activities** are listed in `ModuleRegistry`. Adding one there puts it in the tree.
- **Built-in pages** open from tree items through `node.view`, such as `plans.year`, so a renamed item still works.
- **What a plan view shows** is decided only in `PlanService.Snapshot.inPeriod`.
- **Schema changes** are appended to `Database.MIGRATIONS`. Released entries never change.
- **The preview is closed off**: raw HTML is shown as text, and the page can't run scripts or load from the internet.
- **JavaFX stays level with the newest Java.** Java 26 dropped `jdk.jsobject`, which JavaFX 21 took from the JDK; newer JavaFX brings its own.
- **The app runs from ordinary jars** on a runtime made with jlink that includes JavaFX. Most libraries here are not Java modules, so a JDK module that one of them needs has to be named in `packaging/package.ps1`.
- **The study index is separate** (`index/knowledge.db`), is left out of backups and can be rebuilt at any time from the user's folders, which are only read.
- **`AiService` is the only way to a model.** It is off at first, sends nothing until the user asks, keeps the monthly limit and records use. `StudyService.request` builds exactly what is sent, and passages from documents are marked as material, not instructions.
- **News is collected only from sources the user added**, at the time chosen in Settings. Reports on the same story are grouped by rules, not AI, and unsaved reports are removed after 30 days.
- **A post is a document with a row in `post`.** `PostType` holds the limits and templates, and `PostService.finish` writes new files to the output folder without replacing any. There is no code that publishes.
- **Keys** are encrypted by Windows for the signed-in user (`Secrets`), and never go into the database, backups or logs.
- **Long work starts through `MainWindow.start`**, so it can be stopped before the data is closed or replaced.
- **Data is kept in the user folder, not Documents**, which Windows often syncs to OneDrive.
