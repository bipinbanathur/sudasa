package com.base13.sudasa.core.knowledge;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import com.base13.sudasa.core.Database;
import com.base13.sudasa.core.IndexDatabase;

/** An index of the user's study folders, kept on this computer. The folders themselves are only ever read. */
public final class KnowledgeBase implements AutoCloseable {

    /** A piece of a document. {@code place} is a page or slide, when the document has them. */
    public record Passage(long id, Path file, String place, String heading, String text) {
        /** Such as "Evidence Act.pdf, page 12". */
        public String source() {
            String where = !place.isEmpty() ? place : heading.isEmpty() ? "" : "“" + heading + "”";
            return file.getFileName() + (where.isEmpty() ? "" : ", " + where);
        }
    }
    public record Problem(Path file, String reason) { }
    public record Totals(int documents, int passages) { }
    public record Summary(int added, int updated, int removed, int unreadable, List<Path> missingFolders, boolean stopped) { }

    @FunctionalInterface public interface Progress { void at(int done, int total, String file); }

    private record Known(long id, long size, long modified) { }
    private record Found(Path file, long size, long modified) { }

    private static final Logger LOG = Logger.getLogger(KnowledgeBase.class.getName());
    private static final int PASSAGE = 1400;
    private static final long MAX_FILE = 300_000_000;
    /** Words that say nothing about the subject of a question. */
    private static final Set<String> COMMON = Set.of(("a an and are as at be been but by can could did do does explain for from had has have how i if in "
            + "into is it its me my of on or our please say shall should so tell than that the their them then there these they this to "
            + "us was we were what when where which who whom why will with would you your").split(" "));

    private final Database db;

    public KnowledgeBase(Path indexFolder) throws SQLException { db = IndexDatabase.open(indexFolder.resolve("knowledge.db")); }

    /**
     * Brings the index up to date with the folders: new and changed files are read, missing ones are dropped.
     * A folder that can't be reached, such as an unplugged drive, keeps what was indexed.
     * Stops early, keeping what is done, when the thread is interrupted.
     */
    public Summary update(List<Path> folders, Progress progress) throws SQLException {
        List<Path> missing = folders.stream().filter(f -> !Files.isDirectory(f)).toList();
        Map<String, Found> found = new LinkedHashMap<>();
        for (Path folder : folders) if (!missing.contains(folder)) scan(folder, found);
        boolean stopped = Thread.currentThread().isInterrupted();

        Map<String, Known> known = new HashMap<>();
        db.query("SELECT id, path, size, modified FROM doc", r -> known.put(r.getString(2), new Known(r.getLong(1), r.getLong(3), r.getLong(4))));
        int removed = 0;
        if (!stopped) {
            for (var entry : known.entrySet()) {
                Path path = Path.of(entry.getKey());
                if (found.containsKey(entry.getKey()) || missing.stream().anyMatch(path::startsWith)) continue;
                db.update("DELETE FROM doc WHERE id = ?", entry.getValue().id());
                removed++;
            }
        }
        List<Found> changed = found.values().stream().filter(f -> {
            Known k = known.get(f.file().toString());
            return k == null || k.size() != f.size() || k.modified() != f.modified();
        }).toList();
        int added = 0;
        int updated = 0;
        int unreadable = 0;
        for (int i = 0; i < changed.size() && !stopped; i++) {
            Found f = changed.get(i);
            progress.at(i, changed.size(), f.file().getFileName().toString());
            try {
                if (!read(f)) unreadable++;
                if (known.containsKey(f.file().toString())) updated++;
                else added++;
            } catch (InterruptedIOException e) {
                stopped = true;
            }
            stopped |= Thread.currentThread().isInterrupted();
        }
        return new Summary(added, updated, removed, unreadable, missing, stopped);
    }

    private static void scan(Path folder, Map<String, Found> into) {
        try {
            Files.walkFileTree(folder, new SimpleFileVisitor<>() {
                @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) {
                    if (Thread.currentThread().isInterrupted()) return FileVisitResult.TERMINATE;
                    return !dir.equals(folder) && dir.getFileName().toString().startsWith(".") ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes a) {
                    String name = file.getFileName().toString();
                    // ~$ files are Word's markers for documents that are open.
                    if (a.isRegularFile() && !name.startsWith(".") && !name.startsWith("~$") && TextExtractor.TYPES.contains(TextExtractor.type(file))) {
                        into.put(file.toString(), new Found(file, a.size(), a.lastModifiedTime().toMillis()));
                    }
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFileFailed(Path file, IOException e) {
                    LOG.log(Level.WARNING, "A folder or file could not be listed", e);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            LOG.log(Level.WARNING, "A folder could not be scanned", e);
        }
    }

    private boolean read(Found f) throws SQLException, InterruptedIOException {
        List<Passage> passages = new ArrayList<>();
        String problem = null;
        try {
            if (f.size() > MAX_FILE) throw new TextExtractor.UnreadableException("It is larger than 300 MB.");
            for (TextExtractor.Section s : TextExtractor.extract(f.file())) {
                for (String part : split(s.text())) passages.add(new Passage(0, f.file(), s.place(), s.heading(), part));
            }
            if (passages.isEmpty()) problem = "No text was found. It may be a scan.";
        } catch (InterruptedIOException e) {
            throw e;
        } catch (IOException | RuntimeException | StackOverflowError | OutOfMemoryError e) {
            LOG.warning("A document could not be read: " + e.getClass().getSimpleName());
            problem = e instanceof TextExtractor.UnreadableException ? e.getMessage() : "The file is damaged or of an unknown kind.";
        }
        String reason = problem;
        db.transaction(() -> {
            db.update("DELETE FROM doc WHERE path = ?", f.file().toString());
            long id = db.insert("INSERT INTO doc(path, size, modified, problem) VALUES (?,?,?,?)", f.file().toString(), f.size(), f.modified(), reason);
            for (Passage p : passages) {
                db.update("INSERT INTO passage(doc_id, place, heading, text, name) VALUES (?,?,?,?,?)", id, p.place(), p.heading(), p.text(), baseName(f.file()));
            }
            return null;
        });
        return reason == null;
    }

    private static String baseName(Path file) {
        String name = file.getFileName().toString();
        return name.substring(0, name.lastIndexOf('.'));
    }

    /** Cuts text into passages at paragraph ends where possible, else at sentence or word ends. */
    static List<String> split(String text) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String raw : text.split("\\R\\s*\\R|(?<=[.:;?!।])\\s*\\R")) {
            String paragraph = raw.replaceAll("[ \\t\\x0B\\f\\u00A0]+", " ").strip();
            while (!paragraph.isEmpty()) {
                if (current.length() + paragraph.length() + 1 <= PASSAGE) {
                    if (!current.isEmpty()) current.append('\n');
                    current.append(paragraph);
                    break;
                }
                if (current.length() > PASSAGE / 3) {
                    parts.add(current.toString());
                    current.setLength(0);
                    continue;
                }
                int room = PASSAGE - current.length() - 1;
                int cut = Math.max(paragraph.lastIndexOf(". ", room - 1), paragraph.lastIndexOf("। ", room - 1)) + 1;
                if (cut < room / 2) cut = paragraph.lastIndexOf(' ', room);
                if (cut < room / 2) cut = Character.isLowSurrogate(paragraph.charAt(room)) ? room - 1 : room;
                parts.add((current + (current.isEmpty() ? "" : "\n") + paragraph.substring(0, cut)).strip());
                current.setLength(0);
                paragraph = paragraph.substring(cut).strip();
            }
        }
        if (!current.isEmpty()) parts.add(current.toString());
        return parts;
    }

    /** The words of a question that matter, in lower case. */
    public static List<String> words(String question) {
        List<String> all = Arrays.stream(question.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{M}\\p{N}]+")).filter(w -> !w.isEmpty()).distinct().toList();
        List<String> useful = all.stream().filter(w -> !COMMON.contains(w)).toList();
        return useful.isEmpty() ? all : useful;
    }

    /**
     * Passages that fit the question, best first. Those with every word come before those with only some.
     * {@code folders} limits the search to some folders; with none, everything is searched.
     */
    public List<Passage> search(String question, List<Path> folders, int limit) throws SQLException {
        List<String> words = words(question);
        if (words.isEmpty()) return List.of();
        Map<Long, Passage> hits = new LinkedHashMap<>();
        for (String joiner : List.of(" AND ", " OR ")) {
            if (hits.size() >= limit) break;
            String match = words.stream().map(w -> '"' + w + '"').collect(Collectors.joining(joiner));
            List<Object> values = new ArrayList<>(List.of(match));
            for (Path folder : folders) {
                String prefix = folder.toString().endsWith(java.io.File.separator) ? folder.toString() : folder + java.io.File.separator;
                values.add(prefix.length());
                values.add(prefix);
            }
            values.add(limit);
            String where = folders.isEmpty() ? "" : "AND (" + String.join(" OR ", java.util.Collections.nCopies(folders.size(), "substr(d.path, 1, ?) = ?")) + ") ";
            for (Passage p : db.query("SELECT p.id, d.path, p.place, p.heading, p.text FROM passage_text t JOIN passage p ON p.id = t.rowid "
                    + "JOIN doc d ON d.id = p.doc_id WHERE passage_text MATCH ? " + where
                    + "ORDER BY bm25(passage_text, 1.0, 3.0, 2.0) LIMIT ?",
                    r -> new Passage(r.getLong(1), Path.of(r.getString(2)), r.getString(3), r.getString(4), r.getString(5)),
                    values.toArray())) {
                if (hits.size() < limit) hits.putIfAbsent(p.id(), p);
            }
        }
        return List.copyOf(hits.values());
    }

    /** Whether a file of this kind can be read and searched. */
    public static boolean readable(Path file) { return TextExtractor.TYPES.contains(TextExtractor.type(file)); }

    /** A part of a document in reading order, starting at passage {@code from}. Empty when it has not been read yet or has no text. */
    public List<Passage> read(Path file, int from, int count) throws SQLException {
        return db.query("SELECT p.id, d.path, p.place, p.heading, p.text FROM passage p JOIN doc d ON d.id = p.doc_id WHERE d.path = ? ORDER BY p.id LIMIT ? OFFSET ?",
                r -> new Passage(r.getLong(1), Path.of(r.getString(2)), r.getString(3), r.getString(4), r.getString(5)), file.toString(), count, from);
    }

    public int length(Path file) throws SQLException {
        return db.query("SELECT COUNT(*) FROM passage p JOIN doc d ON d.id = p.doc_id WHERE d.path = ?", r -> r.getInt(1), file.toString()).getFirst();
    }

    /** Why a document has no text, or null. */
    public String problem(Path file) throws SQLException {
        return db.query("SELECT problem FROM doc WHERE path = ?", r -> String.valueOf(r.getString(1)), file.toString()).stream().filter(p -> !p.equals("null")).findFirst().orElse(null);
    }

    /** Folders and files directly in a folder, folders first. Hidden ones are left out. */
    public static List<Path> list(Path folder) throws IOException {
        try (var all = Files.list(folder)) {
            return all.filter(p -> !p.getFileName().toString().startsWith(".") && !p.getFileName().toString().startsWith("~$"))
                    .sorted(java.util.Comparator.comparing((Path p) -> !Files.isDirectory(p)).thenComparing(p -> p.getFileName().toString(), String.CASE_INSENSITIVE_ORDER)).toList();
        }
    }

    /** The registered folders and the folders up to two levels inside them that hold indexed documents. */
    public List<Path> folders(List<Path> roots) throws SQLException {
        Set<Path> result = new TreeSet<>(roots);
        for (String text : db.query("SELECT path FROM doc", r -> r.getString(1))) {
            Path file = Path.of(text);
            for (Path root : roots) {
                if (!file.startsWith(root)) continue;
                Path inside = root.relativize(file);
                Path folder = root;
                for (int i = 0; i < Math.min(2, inside.getNameCount() - 1); i++) {
                    folder = folder.resolve(inside.getName(i));
                    result.add(folder);
                }
            }
        }
        return List.copyOf(result);
    }

    public Totals totals() throws SQLException {
        return db.query("SELECT (SELECT COUNT(*) FROM doc WHERE problem IS NULL), (SELECT COUNT(*) FROM passage)",
                r -> new Totals(r.getInt(1), r.getInt(2))).getFirst();
    }

    /** Documents that could not be read, with the reason. */
    public List<Problem> problems() throws SQLException {
        return db.query("SELECT path, problem FROM doc WHERE problem IS NOT NULL ORDER BY path", r -> new Problem(Path.of(r.getString(1)), r.getString(2)));
    }

    @Override public void close() throws SQLException { db.close(); }
}
