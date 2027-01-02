package com.base13.sudasa.core;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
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
        byte[] bytes = Files.readAllBytes(file);
        String text = new String(bytes, charset(bytes));
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    /** UTF-8 or UTF-16 if the bytes are that, otherwise what older Windows programs wrote. */
    static Charset charset(byte[] bytes) {
        if (bytes.length > 1 && (bytes[0] == (byte) 0xFF && bytes[1] == (byte) 0xFE)) return StandardCharsets.UTF_16LE;
        if (bytes.length > 1 && (bytes[0] == (byte) 0xFE && bytes[1] == (byte) 0xFF)) return StandardCharsets.UTF_16BE;
        try {
            StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes));
            return StandardCharsets.UTF_8;
        } catch (CharacterCodingException e) {
            return Charset.forName("windows-1252");
        }
    }

    private static String lines(String text) { return text.replace("\r\n", "\n").replace('\r', '\n'); }

    /** Whether two texts are the same apart from how their lines end. */
    public static boolean sameText(String a, String b) { return lines(a).equals(lines(b)); }

    public void write(String relative, String text) throws IOException { writeText(resolve(relative), text); }

    /**
     * Saves {@code text}. If the file no longer holds {@code expected}, another program changed it:
     * that version is kept beside it, and the path of the kept copy is returned. Otherwise returns null.
     * The file keeps its encoding and its kind of line ends.
     */
    public static Path saveChecked(Path file, String expected, String text) throws IOException {
        Path kept = null;
        if (Files.exists(file) && !sameText(readText(file), expected)) {
            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
            String name = file.getFileName().toString();
            int dot = name.lastIndexOf('.');
            kept = file.resolveSibling(name.substring(0, dot < 0 ? name.length() : dot) + " (outside edit " + stamp + ")" + (dot < 0 ? "" : name.substring(dot)));
            Files.copy(file, kept);
        }
        if (!Files.exists(file)) {
            writeText(file, text);
            return kept;
        }
        byte[] before = Files.readAllBytes(file);
        Charset charset = charset(before);
        String old = new String(before, charset);
        String now = old.contains("\r\n") ? lines(text).replace("\n", "\r\n") : text;
        if (!charset.newEncoder().canEncode(now)) {
            if (name(file).matches("(?i).*\\.html?")) now = entities(now, charset);
            else charset = StandardCharsets.UTF_8;
        }
        writeBytes(file, ((old.startsWith("\uFEFF") ? "\uFEFF" : "") + now).getBytes(charset));
        return kept;
    }

    private static String name(Path file) { return file.getFileName().toString(); }

    /** An HTML page says how it is encoded, so a character that doesn't fit is written as its number. */
    private static String entities(String html, Charset charset) {
        var encoder = charset.newEncoder();
        StringBuilder out = new StringBuilder();
        html.codePoints().forEach(c -> {
            String s = Character.toString(c);
            out.append(encoder.canEncode(s) ? s : "&#" + c + ";");
        });
        return out.toString();
    }

    public static void writeText(Path file, String text) throws IOException { writeBytes(file, text.getBytes(StandardCharsets.UTF_8)); }

    private static void writeBytes(Path file, byte[] bytes) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), ".save-", ".tmp");
        try {
            Files.write(temp, bytes);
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
