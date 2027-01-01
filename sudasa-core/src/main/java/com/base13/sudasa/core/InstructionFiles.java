package com.base13.sudasa.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** CLAUDE.md, AGENTS.md and one SKILL.md per subject, kept as ordinary files the user can edit. */
public final class InstructionFiles {

    public record Entry(String label, Path file) {
        @Override public String toString() { return label; }
    }

    private static final List<String> DEFAULTS = List.of("CLAUDE.md", "AGENTS.md",
            "skills/law/SKILL.md", "skills/technology/SKILL.md", "skills/economics/SKILL.md");

    private final Path root;

    public InstructionFiles(Path root) { this.root = root; }

    /** Writes the starter files on first run only, so a file the user deletes does not come back. */
    public void createDefaults() throws IOException {
        Path marker = root.resolve(".created");
        if (Files.exists(marker)) return;
        for (String name : DEFAULTS) {
            Path file = root.resolve(name);
            if (Files.exists(file)) continue;
            try (InputStream in = InstructionFiles.class.getResourceAsStream("defaults/" + name.replace('/', '_'))) {
                DocumentStore.writeText(file, new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        DocumentStore.writeText(marker, "");
    }

    public List<Entry> list() throws IOException {
        List<Entry> entries = new ArrayList<>();
        for (String name : List.of("CLAUDE.md", "AGENTS.md")) entries.add(new Entry(name, root.resolve(name)));
        Path skills = root.resolve("skills");
        if (Files.isDirectory(skills)) {
            try (Stream<Path> dirs = Files.list(skills)) {
                dirs.map(d -> d.resolve("SKILL.md")).filter(Files::isRegularFile).sorted()
                        .forEach(f -> entries.add(new Entry("Skill: " + f.getParent().getFileName(), f)));
            }
        }
        return entries;
    }

    /** Where the skill for a subject is, or would be. */
    public Path skill(String subject) { return root.resolve("skills").resolve(DocumentStore.slug(subject)).resolve("SKILL.md"); }

    /** The general rules: CLAUDE.md for Claude, AGENTS.md for other models. */
    public Path general(boolean claude) { return root.resolve(claude ? "CLAUDE.md" : "AGENTS.md"); }

    public Entry addSkill(String subject) throws IOException {
        if (subject.isBlank()) throw new IllegalArgumentException("Please enter a subject.");
        String slug = DocumentStore.slug(subject);
        Path file = root.resolve("skills").resolve(slug).resolve("SKILL.md");
        if (Files.exists(file)) throw new IllegalArgumentException("There is already a skill called " + slug + ".");
        String title = subject.replaceAll("\\s+", " ").strip();
        DocumentStore.writeText(file, """
                ---
                name: %s
                description: How to teach and research this subject.
                ---

                # %s

                - Emphasise:
                - Preferred sources:
                - Depth and style:
                - How to cite:
                """.formatted(slug, title));
        return new Entry("Skill: " + slug, file);
    }
}
