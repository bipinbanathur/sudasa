package com.base13.sudasa.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Markdown files on disk. Saves never leave a half-written file and never overwrite an outside edit silently. */
public final class DocumentStore {

    private final Path root;

    public DocumentStore(Path root) { this.root = root.toAbsolutePath().normalize(); }

    public Path resolve(String relative) {
        Path path = root.resolve(relative).normalize();
        if (!path.startsWith(root)) throw new IllegalArgumentException("Path is outside the documents folder: " + relative);
        return path;
    }

    public String read(String relative) throws IOException { return readText(resolve(relative)); }

    /** Decodes leniently, so a file written in another encoding opens instead of failing. */
    public static String readText(Path file) throws IOException {
        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    public void write(String relative, String text) throws IOException { writeText(resolve(relative), text); }

    /**
     * Saves {@code text}. If the file no longer holds {@code expected}, another program changed it:
     * that version is kept beside it, and the path of the kept copy is returned. Otherwise returns null.
     */
    public static Path saveChecked(Path file, String expected, String text) throws IOException {
        Path kept = null;
        if (Files.exists(file) && !readText(file).equals(expected)) {
            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
            String name = file.getFileName().toString();
            int dot = name.lastIndexOf('.');
            kept = file.resolveSibling(name.substring(0, dot < 0 ? name.length() : dot) + " (outside edit " + stamp + ").md");
            Files.copy(file, kept);
        }
        writeText(file, text);
        return kept;
    }

    public static void writeText(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), ".save-", ".tmp");
        try {
            Files.writeString(temp, text);
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** A readable, Windows-safe file name part. */
    public static String slug(String title) {
        String s = title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}\\p{N}]+", "-").replaceAll("^-+|-+$", "");
        if (s.length() > 50) s = s.substring(0, 50).replaceAll("[-\\p{Cs}]+$", "");
        return s.isEmpty() ? "untitled" : s;
    }
}
