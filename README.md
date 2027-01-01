# SuDasa

A personal secretary for the desktop: news, plans, studies and social media posts in one window.
It is a Java desktop application that keeps its data on your computer.

## What works now

- Activity tree with News, Plans, Studies & Research and Social Media Posts. Add, rename, move, reorder, delete and restore your own activities and documents.
- Markdown reader and writer with tabs, read, split and write views, autosave, tables, checklists and links between items.
- Daily, weekly, monthly and yearly plans, each in its own list, with the end date filled in from the plan. View them by category, goal, project, type, status or priority. They hold goals, projects, milestones, tasks and subtasks with categories, status, priority, dates, repeats, progress, comments, notes and history. Home shows what is overdue and due today.
- Studies: domains, sub-domains, topics and sub-topics, each linked to its own folders. Read and search your PDF, Word, PowerPoint, web page and text files there offline and without AI, and keep questions, answers and notes. Each can have its own teaching instructions.
- An optional teacher that explains a topic or a part of a document like an expert: Claude, OpenAI or a model on your computer. It is off until you turn it on, and you can see exactly what is sent. You can also copy the question into your own Claude or ChatGPT chat and paste the answer back.
- News: follow your own topics and places with your own tags, from the publishers you choose and, if you agree, Bing News. Stories are grouped, read in full where the publisher allows it, and keep the original links. AI can explain a story from all its reports when you ask. Make a daily brief, and save stories with your own notes and tags. Nothing is read until you add a source, and no AI is needed.
- Social media posts: drafts for blogs, LinkedIn, Instagram and YouTube, from scratch or from a news story, a study answer or a document. SuDasa checks the limits of each platform and saves finished posts in your own folders. It never publishes anything; you do that.
- Search across all plans, studies, news, titles and documents.
- Settings for appearance, whether an item opens in the same tab or a new one, knowledge base folders, CLAUDE.md, AGENTS.md and domain skills, output folders, and backup and restore.

Next: reminders and weekly reviews.

## Run it

You need JDK 25 or later and Maven. GitHub builds with JDK 27.

- Build `SuDasa.exe`: `powershell -File packaging\package.ps1`, then open `dist\SuDasa\SuDasa.exe`. Every push also builds it on GitHub, under Actions.
- Run the tests: `mvn test`. To include the window tests, which open windows on the screen: `mvn test -Dsudasa.ui.tests=true`

## Your data

Everything is in the `SuDasa` folder in your user folder: `sudasa.db`, `documents`, `instructions`, `index`, `secrets`, `backups` and `logs`. Your study folders stay where they are and are only read.
Set `SUDASA_HOME` to use another folder. To move to a new computer, use Settings, Backup.
