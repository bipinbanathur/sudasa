# Architecture

One desktop application in two Maven modules:

- `sudasa-core`: data and rules, no user interface. SQLite (`Database`), the tree (`Workspace`), files (`DocumentStore`), `PlanService` (projects, goals, tasks, contacts, expenses), `StudyService` (topics, questions and answers), `KnowledgeBase` (search in the study folders), `AiService` (Claude, OpenAI or a local model), `ReferenceService` (categories and their folders), `NewsService` (websites, sources, stories, briefs), `PostService` (posts and their platform limits), `Settings`, `InstructionFiles`, `BackupService`, `MarkdownRenderer`. `AppContext` opens them together.
- `sudasa-app`: the JavaFX window.

All Java packages start with `com.base13.sudasa`.

Decisions:

- **Documents are ordinary Markdown files**; the database holds only their place in the tree. Files can be edited elsewhere, and a save never overwrites an outside edit without keeping it.
- **Built-in activities** are listed in `ModuleRegistry`. Adding one there puts it in the tree.
- **Built-in pages** open from tree items through `node.view`, such as `plans.year`, so a renamed item still works. An item without a page shows what is inside it (`FolderPage`).
- **Tabs are chosen only through `MainWindow.choose`**, which also saves and closes the others when the user wants a single tab.
- **The tree also shows things that are not stored as items**: websites, projects, and the user's folders and files. They are `Node.virtual` nodes with a negative id, made in `NavigationTree` and opened in `MainWindow.openVirtual`. Folders are read each time they are opened. Only PDF, Markdown and HTML are listed (`FileKind`).
- **Files in linked folders are changed only through `FilePage`**, when the user types. Encoding and line ends stay as they were, and the first change puts a copy in `backups`. An HTML file is shown by `HtmlPage.closedOff` without scripts or internet; only what is inside `body` is written back.
- **`SafeBrowser` is the only place that shows websites.** `EdgeSurface` draws them on Windows with WebView2, called through JNA, because the JavaFX browser can't join the letters of Indian scripts. `FxSurface` (the JavaFX browser) is used where Edge is missing or fails. `clean.js` runs in every page on both: it removes video, sound, frames, adverts and what covers the page. In Edge, `WebFilter` in the core also refuses addresses of adverts and trackers before they are asked for, and new windows, downloads and permissions are refused. In the JavaFX browser a frame is removed as soon as it appears, but its address may already have been asked for. Cookies go to a private profile in a temporary folder.
- `edge/WebView2Loader.dll` is Microsoft's own signed file from the NuGet package Microsoft.Web.WebView2; its licence is next to it.
- The tree hides what has its own place on a page: the periods (Dashboard), plan notes (project page), and research notes and questions (domain page). `NavigationTree.elsewhere` decides.
- **Projects, goals and tasks are all `PlanItem`s.** A task points to its goal and contact in `Details`, and `PlanService` makes sure both belong to the same project. Money is in hundredths. An amount entered on an item is used instead of the sum of what is inside it.
- **What a plan view shows** is decided only in `PlanService.Snapshot.inPeriod`: a view shows only plans of its own period. `Snapshot.arrange` groups them by category, goal, project and so on.
- **Domains, sub-domains, topics and sub-topics** are ordinary tree folders with a level in `study_topic`. Their linked folders are in `study_folder`; `StudyService.scope` decides which apply, and `AppContext.studyFolders` lists all that are indexed.
- **Reading in Learning uses no AI.** `StudyReader` shows folders and the indexed text. Only "Learn with AI" and "Ask the teacher" go through `AiService`.
- **Schema changes** are appended to `Database.MIGRATIONS`. Released entries never change.
- **The preview is closed off**: raw HTML is shown as text, and the page can't run scripts or load from the internet.
- **JavaFX stays level with the newest Java.** Java 26 dropped `jdk.jsobject`, which JavaFX 21 took from the JDK; newer JavaFX brings its own.
- **The app runs from ordinary jars** on a runtime made with jlink that includes JavaFX. Most libraries here are not Java modules, so a JDK module that one of them needs has to be named in `packaging/package.ps1`.
- **The study index is separate** (`index/knowledge.db`), is left out of backups and can be rebuilt at any time from the user's folders, which it only reads.
- **`AiService` is the only way to a model.** It is off at first, sends nothing until the user asks, keeps the monthly limit and records use. `StudyService.request` builds exactly what is sent, and passages from documents are marked as material, not instructions.
- **News is collected only from sources the user added**, at the time chosen in Settings. Reports on the same story are grouped by rules, not AI, and unsaved reports are removed after 30 days.
- **A story is read in full** from the publisher's own page by `PageReader` when the user opens it, if Settings allows it. It never takes text that the publisher marks as for subscribers only; the reason is shown instead.
- **Topics and places are matched by the user's words** (`NewsService.matches`), not AI. Bing News is added for a topic only after the user agrees, because it receives those words.
- **A post is a document with a row in `post`.** `PostType` holds the limits and templates, and `PostService.finish` writes new files to the output folder without replacing any. There is no code that publishes.
- **Keys** are encrypted by Windows for the signed-in user (`Secrets`), and never go into the database, backups or logs.
- **Long work starts through `MainWindow.start`**, so it can be stopped before the data is closed or replaced.
- **Data is kept in the user folder, not Documents**, which Windows often syncs to OneDrive.
