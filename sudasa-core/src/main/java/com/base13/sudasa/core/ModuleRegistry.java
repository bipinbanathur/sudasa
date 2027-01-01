package com.base13.sudasa.core;

import java.util.List;

public final class ModuleRegistry {
    /** Key for activities the user adds. */
    public static final String CUSTOM = "custom";

    private record Basic(String id, String title, String view, List<Folder> initialFolders) implements ActivityModule { }

    private static final List<ActivityModule> STANDARD = List.of(
            new Basic("news", "News", "news.all", List.of(
                    new ActivityModule.Folder("Daily Briefings", "news.briefs"), new ActivityModule.Folder("World", "news.topic"),
                    new ActivityModule.Folder("India", "news.topic"), new ActivityModule.Folder("Technology", "news.topic"),
                    new ActivityModule.Folder("Law & Governance", "news.topic"), new ActivityModule.Folder("Saved Articles", "news.saved"))),
            new Basic("plans", "Plans", "plans.all", List.of(
                    new ActivityModule.Folder("Annual", "plans.year"), new ActivityModule.Folder("Monthly", "plans.month"),
                    new ActivityModule.Folder("Weekly", "plans.week"), new ActivityModule.Folder("Daily", "plans.day"))),
            new Basic("studies", "Studies & Research", "studies.topic", List.of(
                    new ActivityModule.Folder("Subjects", "studies.subjects"), new ActivityModule.Folder("Subjects/Law", "studies.topic"),
                    new ActivityModule.Folder("Subjects/Technology", "studies.topic"), new ActivityModule.Folder("Subjects/Economics", "studies.topic"),
                    new ActivityModule.Folder("Research Notes", null), new ActivityModule.Folder("Questions", "studies.questions"))),
            new Basic("social", "Social Media Posts", "social.all", List.of(
                    new ActivityModule.Folder("Blogs", "social.BLOGS"), new ActivityModule.Folder("LinkedIn", "social.LINKEDIN"),
                    new ActivityModule.Folder("Instagram", "social.INSTAGRAM"), new ActivityModule.Folder("YouTube", "social.YOUTUBE"))));

    private ModuleRegistry() { }

    public static List<ActivityModule> standard() { return STANDARD; }
}
