package sudasa.core;

import java.util.List;

public final class ModuleRegistry {
    /** Key for activities the user adds. */
    public static final String CUSTOM = "custom";

    private record Basic(String id, String title, List<String> initialFolders) implements ActivityModule { }

    private static final List<ActivityModule> STANDARD = List.of(
            new Basic("news", "News", List.of("Daily Briefings", "World", "India", "Technology",
                    "Law & Governance", "Saved Articles")),
            new Basic("plans", "Plans", List.of("Annual", "Monthly", "Weekly", "Daily")),
            new Basic("studies", "Studies & Research", List.of("Subjects/Law", "Subjects/Technology",
                    "Subjects/Economics", "Research Notes", "Questions")),
            new Basic("social", "Social Media Posts", List.of("Blogs", "LinkedIn", "Instagram", "YouTube")));

    private ModuleRegistry() { }

    public static List<ActivityModule> standard() { return STANDARD; }
}
