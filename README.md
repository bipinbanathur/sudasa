# SuDasa

A personal secretary for the desktop: news, plans, studies and social media posts in one window.
It is a Java desktop application that keeps its data on your computer.

## What works now

- Activity tree with News, Plans, Studies & Research and Social Media Posts. Add, rename, move, reorder, delete and restore your own activities and documents.
- Markdown reader and writer with tabs, read, split and write views, autosave, tables, checklists and links between items.
- Plans for the year, month, week and day: goals, projects, milestones, tasks and subtasks with categories, status, priority, dates, repeats, progress, comments, notes and history. Home shows what is overdue and due today.
- Search across all plans, titles and documents.
- Settings for appearance, knowledge base folders, CLAUDE.md, AGENTS.md and subject skills, output folders, and backup and restore.

Next: Studies and Research, then News and Social Media Posts. No AI service is called yet.

## Run it

You need JDK 25 or later and Maven. GitHub builds with JDK 27.

- Build `SuDasa.exe`: `powershell -File packaging\package.ps1`, then open `dist\SuDasa\SuDasa.exe`. Every push also builds it on GitHub, under Actions.
- Run the tests: `mvn test`. To include the window tests, which open windows on the screen: `mvn test -Dsudasa.ui.tests=true`

## Your data

Everything is in the `SuDasa` folder in your user folder: `sudasa.db`, `documents`, `instructions`, `backups` and `logs`.
Set `SUDASA_HOME` to use another folder. To move to a new computer, use Settings, Backup.
