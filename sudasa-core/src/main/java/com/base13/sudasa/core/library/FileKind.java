package com.base13.sudasa.core.library;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import com.base13.sudasa.core.knowledge.KnowledgeBase;

/** The kinds of files that open inside SuDasa. */
public enum FileKind {
    PDF, MARKDOWN, HTML;

    /** Null for a file that SuDasa can't show. */
    public static FileKind of(Path file) {
        String name = file.getFileName() == null ? "" : file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".pdf") ? PDF : name.matches(".*\\.(md|markdown)") ? MARKDOWN : name.matches(".*\\.html?") ? HTML : null;
    }

    public record Entry(Path path, boolean folder) { }

    /** The start page of the folder if it has one, its folders, then the other files that open inside SuDasa. Blocks. */
    public static List<Entry> list(Path folder) throws IOException {
        return KnowledgeBase.list(folder).stream().map(p -> new Entry(p, Files.isDirectory(p))).filter(e -> e.folder() || of(e.path()) != null)
                .sorted(java.util.Comparator.comparing(e -> e.folder() || !e.path().getFileName().toString().matches("(?i)index\\.html?"))).toList();
    }
}
