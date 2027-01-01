package com.base13.sudasa.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Backups are ordinary zip files with the database, the documents and the instruction files. */
public final class BackupService {

    private static final String DATABASE = "sudasa.db";
    private static final List<String> FOLDERS = List.of("documents", "instructions");

    private final AppPaths paths;

    public BackupService(AppPaths paths) { this.paths = paths; }

    public Path backup(Database db, Path folder) throws IOException, SQLException {
        Files.createDirectories(folder);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss-SSS"));
        Path target = folder.resolve("sudasa-backup_" + stamp + ".zip");
        Path partial = folder.resolve(target.getFileName() + ".part");
        Path work = Files.createTempDirectory(paths.home(), ".backup-");
        try {
            Path copy = work.resolve(DATABASE);
            db.copyTo(copy);
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(partial))) {
                add(zip, DATABASE, copy);
                for (String name : FOLDERS) {
                    Path root = paths.home().resolve(name);
                    Files.walkFileTree(root, new SimpleFileVisitor<>() {
                        @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                            if (attrs.isRegularFile() && !file.toString().endsWith(".tmp")) {
                                add(zip, name + "/" + root.relativize(file).toString().replace('\\', '/'), file);
                            }
                            return FileVisitResult.CONTINUE;
                        }
                    });
                }
            }
            Files.move(partial, target);
            return target;
        } finally {
            Files.deleteIfExists(partial);
            deleteTree(work);
        }
    }

    /**
     * Unpacks and checks a backup without touching current data. The result goes to {@link #apply}.
     */
    public Path prepareRestore(Path zipFile) throws IOException, SQLException {
        Path staged = Files.createTempDirectory(paths.home(), ".restore-");
        try {
            try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(zipFile))) {
                for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                    String name = entry.getName();
                    Path target = staged.resolve(name).normalize();
                    boolean known = name.equals(DATABASE) || FOLDERS.stream().anyMatch(f -> target.startsWith(staged.resolve(f)));
                    if (!target.startsWith(staged) || !known) throw new IOException("This is not a SuDasa backup: unexpected entry " + name);
                    if (entry.isDirectory()) continue;
                    Files.createDirectories(target.getParent());
                    try (OutputStream out = Files.newOutputStream(target)) { ((InputStream) zip).transferTo(out); }
                }
            }
            if (!Files.isRegularFile(staged.resolve(DATABASE))) throw new IOException("This file is not a SuDasa backup.");
            for (String folder : FOLDERS) Files.createDirectories(staged.resolve(folder));
            try (Database check = new Database(staged.resolve(DATABASE))) {
                String result = check.query("PRAGMA integrity_check", r -> r.getString(1)).getFirst();
                if (!"ok".equals(result)) throw new IOException("The database in this backup is damaged.");
            }
            return staged;
        } catch (IOException | SQLException | RuntimeException e) {
            deleteTree(staged);
            throw e;
        }
    }

    /** Swaps prepared data in. The database must be closed. If a swap fails, the current data is put back. */
    public void apply(Path staged) throws IOException {
        Path old = Files.createTempDirectory(paths.home(), ".replaced-");
        List<String> names = List.of(DATABASE, "documents", "instructions");
        try {
            for (String name : names) {
                if (Files.exists(paths.home().resolve(name))) Files.move(paths.home().resolve(name), old.resolve(name));
                Files.move(staged.resolve(name), paths.home().resolve(name));
            }
        } catch (IOException e) {
            for (String name : names) {
                if (!Files.exists(old.resolve(name))) continue;
                deleteTree(paths.home().resolve(name));
                Files.move(old.resolve(name), paths.home().resolve(name), StandardCopyOption.REPLACE_EXISTING);
            }
            throw e;
        }
        deleteTree(old);
        deleteTree(staged);
    }

    private static void add(ZipOutputStream zip, String name, Path file) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        Files.copy(file, zip);
        zip.closeEntry();
    }

    static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) return;
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                if (e != null) throw e;
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
