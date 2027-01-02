package com.base13.sudasa.core;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

/** User preferences, knowledge-base folders and output folders. Validates before it stores anything. */
public final class Settings {

    public enum Theme { LIGHT, DARK }
    public enum ViewMode { READ, SPLIT, EDIT }
    public enum Platform {
        BLOGS("Blogs"), LINKEDIN("LinkedIn"), INSTAGRAM("Instagram"), YOUTUBE("YouTube");
        private final String label;
        Platform(String label) { this.label = label; }
        public String label() { return label; }
    }
    public enum AiChoice {
        OFF("Off", ""), CLAUDE("Claude", "claude-opus-5-6"), OPENAI("OpenAI", "gpt-6.2-sol"), LOCAL("A model on this computer", "");
        private final String label;
        private final String usualModel;
        AiChoice(String label, String usualModel) { this.label = label; this.usualModel = usualModel; }
        public String usualModel() { return usualModel; }
        @Override public String toString() { return label; }
    }
    public enum NewsTiming {
        ASK("Only when I ask"), START("When SuDasa starts"), REPEAT("When SuDasa starts, then every 3 hours");
        private final String label;
        NewsTiming(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }
    public record KnowledgeFolder(String path, String label) { }

    public static final int MIN_FONT = 11;
    public static final int MAX_FONT = 24;

    private final Database db;

    public Settings(Database db) { this.db = db; }

    public Theme theme() throws SQLException { return Theme.valueOf(get("theme", Theme.LIGHT.name())); }
    public void theme(Theme value) throws SQLException { put("theme", value.name()); }

    public ViewMode viewMode() throws SQLException { return ViewMode.valueOf(get("view_mode", ViewMode.SPLIT.name())); }
    public void viewMode(ViewMode value) throws SQLException { put("view_mode", value.name()); }

    /** Whether an item opens in place of what is shown, so that there is only one tab, or in a tab of its own. */
    public boolean oneTab() throws SQLException { return get("one_tab", "false").equals("true"); }
    public void oneTab(boolean value) throws SQLException { put("one_tab", Boolean.toString(value)); }

    public int fontSize() throws SQLException { return Integer.parseInt(get("font_size", "14")); }
    public void fontSize(int value) throws SQLException {
        if (value < MIN_FONT || value > MAX_FONT) {
            throw new IllegalArgumentException("Text size must be between " + MIN_FONT + " and " + MAX_FONT + ".");
        }
        put("font_size", Integer.toString(value));
    }

    public List<KnowledgeFolder> knowledgeFolders() throws SQLException {
        return db.query("SELECT path, label FROM knowledge_folder ORDER BY label COLLATE NOCASE, path",
                r -> new KnowledgeFolder(r.getString(1), r.getString(2)));
    }

    /** Only remembers the folder. SuDasa never moves, copies or changes what is in it. */
    public void addKnowledgeFolder(String path) throws SQLException {
        Path folder = directory(path);
        for (KnowledgeFolder k : knowledgeFolders()) {
            Path other = Path.of(k.path());
            if (folder.equals(other)) throw new IllegalArgumentException("That folder is already in the list.");
            if (folder.startsWith(other)) throw new IllegalArgumentException("That folder is already covered by " + other + ".");
            if (other.startsWith(folder)) throw new IllegalArgumentException("That folder contains " + other + ", which is already in the list. Remove it first.");
        }
        Path name = folder.getFileName();
        db.update("INSERT INTO knowledge_folder(path, label) VALUES (?, ?)", folder.toString(),
                name == null ? folder.toString() : name.toString());
    }

    public void removeKnowledgeFolder(String path) throws SQLException {
        db.update("DELETE FROM knowledge_folder WHERE path = ?", path);
    }

    /** Empty when the user has not chosen one. */
    public String outputFolder(Platform platform) throws SQLException { return get("output." + platform.name(), ""); }

    public void outputFolder(Platform platform, String path) throws SQLException {
        put("output." + platform.name(), path.isBlank() ? "" : directory(path).toString());
    }

    public AiChoice aiChoice() throws SQLException { return AiChoice.valueOf(get("ai.choice", AiChoice.OFF.name())); }
    public void aiChoice(AiChoice value) throws SQLException { put("ai.choice", value.name()); }

    public String aiModel(AiChoice choice) throws SQLException { return get("ai.model." + choice.name(), choice.usualModel()); }
    public void aiModel(AiChoice choice, String model) throws SQLException {
        if (!model.strip().matches("[\\w.:/@-]{1,100}")) throw new IllegalArgumentException("Please enter the model's exact name, without spaces.");
        put("ai.model." + choice.name(), model.strip());
    }

    /** Address of a program on this computer that offers models the way OpenAI does, such as Ollama. */
    public String localAddress() throws SQLException { return get("ai.local.address", "http://localhost:11434/v1"); }
    public void localAddress(String text) throws SQLException {
        String address = text.strip().replaceAll("/+$", "");
        try {
            java.net.URI uri = java.net.URI.create(address);
            if (uri.getHost() == null || !String.valueOf(uri.getScheme()).matches("https?")) throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Please enter an address like http://localhost:11434/v1.");
        }
        put("ai.local.address", address);
    }

    /** Most US dollars to spend on AI in a calendar month. */
    public double monthlyLimit() throws SQLException { return Double.parseDouble(get("ai.limit", "5.0")); }
    public void monthlyLimit(double dollars) throws SQLException {
        if (!(dollars >= 0 && dollars <= 1000)) throw new IllegalArgumentException("The monthly limit must be between 0 and 1000 dollars.");
        put("ai.limit", Double.toString(dollars));
    }

    /** Shown in front of amounts of money. */
    public String currency() throws SQLException { return get("currency", "₹"); }
    public void currency(String value) throws SQLException {
        if (value.strip().length() > 5) throw new IllegalArgumentException("Please use a short sign, such as ₹ or USD.");
        put("currency", value.strip());
    }

    /** How the plans are laid out. */
    public PlanService.GroupBy planGroups() throws SQLException { return PlanService.GroupBy.valueOf(get("plans.groups", PlanService.GroupBy.NOTHING.name())); }
    public void planGroups(PlanService.GroupBy value) throws SQLException { put("plans.groups", value.name()); }

    /** Whether opening a news story also reads the whole report on the publisher's page. */
    public boolean newsInFull() throws SQLException { return get("news.full", "true").equals("true"); }
    public void newsInFull(boolean value) throws SQLException { put("news.full", Boolean.toString(value)); }

    public NewsTiming newsTiming() throws SQLException { return NewsTiming.valueOf(get("news.timing", NewsTiming.ASK.name())); }
    public void newsTiming(NewsTiming value) throws SQLException { put("news.timing", value.name()); }

    /** Whether the first news of a day also makes that day's brief. */
    public boolean newsAutoBrief() throws SQLException { return get("news.brief.auto", "false").equals("true"); }
    public void newsAutoBrief(boolean value) throws SQLException { put("news.brief.auto", Boolean.toString(value)); }

    public int storiesPerTopic() throws SQLException { return Integer.parseInt(get("news.brief.stories", "5")); }
    public void storiesPerTopic(int value) throws SQLException {
        if (value < 1 || value > 20) throw new IllegalArgumentException("Choose between 1 and 20 stories.");
        put("news.brief.stories", Integer.toString(value));
    }

    /** An existing folder that can be read. */
    public static Path directory(String text) {
        Path path;
        try {
            path = Path.of(text.strip());
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("That is not a valid folder path: " + text);
        }
        if (!path.isAbsolute()) throw new IllegalArgumentException("Please give the full path of the folder: " + text);
        if (!Files.isDirectory(path)) throw new IllegalArgumentException("This folder does not exist: " + text);
        if (!Files.isReadable(path)) throw new IllegalArgumentException("SuDasa can't read this folder: " + text);
        return path.normalize();
    }

    private String get(String key, String fallback) throws SQLException {
        return db.query("SELECT value FROM setting WHERE key = ?", r -> r.getString(1), key).stream().findFirst().orElse(fallback);
    }

    private void put(String key, String value) throws SQLException {
        db.update("INSERT INTO setting(key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value", key, value);
    }
}
