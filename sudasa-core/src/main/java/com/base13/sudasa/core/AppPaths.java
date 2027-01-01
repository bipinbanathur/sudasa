package com.base13.sudasa.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Where SuDasa keeps the user's data. Everything lives under one folder, outside the installation. */
public record AppPaths(Path home) {

    /**
     * The sudasa.home property, then SUDASA_HOME, then a SuDasa folder in the user's home.
     * Documents is avoided on purpose: Windows often redirects it to OneDrive, and data must stay local.
     */
    public static AppPaths resolve() {
        String configured = System.getProperty("sudasa.home", System.getenv("SUDASA_HOME"));
        Path home = configured == null || configured.isBlank()
                ? Path.of(System.getProperty("user.home"), "SuDasa")
                : Path.of(configured);
        return new AppPaths(home.toAbsolutePath().normalize());
    }

    public Path database() { return home.resolve("sudasa.db"); }
    public Path documents() { return home.resolve("documents"); }
    public Path instructions() { return home.resolve("instructions"); }
    public Path backups() { return home.resolve("backups"); }
    /** What was read from the knowledge base. It can always be rebuilt, so it isn't backed up. */
    public Path index() { return home.resolve("index"); }
    public Path secrets() { return home.resolve("secrets"); }
    public Path logs() { return home.resolve("logs"); }
    public Path lockFile() { return home.resolve("sudasa.lock"); }

    public void create() throws IOException {
        for (Path dir : new Path[] {documents(), instructions(), backups(), logs(), index(), secrets()}) {
            Files.createDirectories(dir);
        }
    }
}
