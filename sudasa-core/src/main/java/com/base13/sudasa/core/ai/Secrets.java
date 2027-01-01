package com.base13.sudasa.core.ai;

import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Crypt32Util;
import com.sun.jna.platform.win32.Win32Exception;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Keys for AI services. On Windows they are encrypted by Windows for the signed-in user, so the files are useless
 * elsewhere, and they are never part of a backup. On other systems only environment variables are used.
 */
public final class Secrets {

    private final Path folder;

    public Secrets(Path folder) { this.folder = folder; }

    public static boolean canSave() { return Platform.isWindows(); }

    public void save(String name, String value) throws IOException {
        String clean = value.strip();
        if (!clean.matches("[\\x21-\\x7e]{10,500}")) throw new IllegalArgumentException("That doesn't look like a key. Copy it again, without spaces.");
        if (!canSave()) throw new IOException("Keys can be saved only on Windows. Set " + variable(name) + " instead.");
        try {
            Files.write(file(name), Crypt32Util.cryptProtectData(clean.getBytes(StandardCharsets.UTF_8)));
        } catch (Win32Exception e) {
            throw new IOException("Windows could not encrypt the key.", e);
        }
    }

    public void delete(String name) throws IOException { Files.deleteIfExists(file(name)); }

    public boolean has(String name) { return Files.exists(file(name)) || fromEnvironment(name) != null; }

    public Optional<String> read(String name) throws IOException {
        if (canSave() && Files.exists(file(name))) {
            try {
                return Optional.of(new String(Crypt32Util.cryptUnprotectData(Files.readAllBytes(file(name))), StandardCharsets.UTF_8));
            } catch (Win32Exception e) {
                throw new IOException("Windows could not read the saved key. Enter it again in Settings, under AI.", e);
            }
        }
        return Optional.ofNullable(fromEnvironment(name));
    }

    private Path file(String name) { return folder.resolve(name + ".key"); }

    private static String variable(String name) { return name.equals("claude") ? "ANTHROPIC_API_KEY" : "OPENAI_API_KEY"; }

    private static String fromEnvironment(String name) {
        String value = System.getenv(variable(name));
        return value == null || value.isBlank() ? null : value.strip();
    }
}
