package sudasa.core;

import java.util.List;
import java.util.stream.Stream;

public final class ModuleRegistry {
    /** Key for activities the user adds. */
    public static final String CUSTOM = "custom";

    private record Basic(String id, String title, String view, List<Folder> initialFolders) implements ActivityModule { }

    private static final List<ActivityModule> STANDARD = List.of(
            new Basic("news", "News", null, plain("Daily Briefings", "World", "India", "Technology",
                    "Law & Governance", "Saved Articles")),
            new Basic("plans", "Plans", "plans.all", List.of(
                    new ActivityModule.Folder("Annual", "plans.year"), new ActivityModule.Folder("Monthly", "plans.month"),
                    new ActivityModule.Folder("Weekly", "plans.week"), new ActivityModule.Folder("Daily", "plans.day"))),
            new Basic("studies", "Studies & Research", "studies.topic", List.of(
                    new ActivityModule.Folder("Subjects", "studies.subjects"), new ActivityModule.Folder("Subjects/Law", "studies.topic"),
                    new ActivityModule.Folder("Subjects/Technology", "studies.topic"), new ActivityModule.Folder("Subjects/Economics", "studies.topic"),
                    new ActivityModule.Folder("Research Notes", null), new ActivityModule.Folder("Questions", "studies.questions"))),
            new Basic("social", "Social Media Posts", null, plain("Blogs", "LinkedIn", "Instagram", "YouTube")));

    private ModuleRegistry() { }

    private static List<ActivityModule.Folder> plain(String... paths) {
        return Stream.of(paths).map(p -> new ActivityModule.Folder(p, null)).toList();
    }

    public static List<ActivityModule> standard() { return STANDARD; }
}
