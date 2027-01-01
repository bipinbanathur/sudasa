# Working on SuDasa

- Read ARCHITECTURE.md first. Java 25 or later, JavaFX 27, Maven.
- `mvn test` runs the core tests. On Linux, window tests: `xvfb-run -a mvn test -Dsudasa.ui.tests=true` (add `-Dsudasa.ui.shots=DIR` for screenshots).
- Core features must work offline. Nothing may leave the computer without the user choosing it.
- Keep rules in `sudasa-core` with tests; keep long work off the JavaFX thread.
- Write messages in the app in plain words, without technical terms.
- This repository is public: never commit personal data, keys or the user's documents.
- The `defaults/CLAUDE.md` inside `sudasa-core` is a file for the app's users, not instructions for development.
