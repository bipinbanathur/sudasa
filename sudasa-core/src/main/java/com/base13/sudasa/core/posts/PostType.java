package com.base13.sudasa.core.posts;

import java.util.Arrays;
import java.util.List;
import com.base13.sudasa.core.Settings.Platform;

/** What can be written for each platform: a starting structure, the platform's limits, and how AI should write it. */
public enum PostType {
    ARTICLE(Platform.BLOGS, "Article", 0, 0, 0, """
            > Hint: One or two sentences on what the reader will learn and why it matters.

            ## Background

            ## Main point

            ## What it means

            ## Sources
            """, "a blog article with a clear opening, short sections with headings, and a list of sources at the end"),
    LINKEDIN_POST(Platform.LINKEDIN, "Post", 3000, 0, 0, """
            > Hint: Open with one strong line. Only the first two or three lines show before "see more".

            > Hint: Three to five short paragraphs, one idea each.

            > Hint: End with a question or what you want the reader to do, then up to three hashtags.
            """, "a LinkedIn post of 120 to 250 words: a strong first line, short paragraphs, a professional but personal tone, one closing question and up to three hashtags. No headings, no bold"),
    LINKEDIN_ARTICLE(Platform.LINKEDIN, "Long article", 0, 100, 0, """
            > Hint: Start with the problem your readers face.

            ## What changed

            ## Why it matters

            ## What to do next

            ## Sources
            """, "a LinkedIn article for professionals: a title of at most 100 characters, short sections with headings, practical advice, and sources at the end"),
    INSTAGRAM_CAPTION(Platform.INSTAGRAM, "Caption", 2200, 0, 5, """
            > Hint: The first 125 characters show without tapping. Say the main thing there.

            > Hint: Keep it short. Use at most five hashtags.
            """, "an Instagram caption: the main thing in the first 125 characters, simple words, line breaks between thoughts, and three to five hashtags at the end. No headings"),
    INSTAGRAM_CAROUSEL(Platform.INSTAGRAM, "Carousel", 0, 0, 0, """
            ## Slide 1

            > Hint: A short title that makes people swipe.

            ## Slide 2

            ## Slide 3

            ## Slide 4

            ## Last slide

            > Hint: The one thing to remember, and what to do next.

            ## Caption
            """, "an Instagram carousel outline: six to eight slides, each under its own heading \"Slide 1\" and so on, with at most 25 words and a short note on what the picture shows, then a caption with at most five hashtags"),
    INSTAGRAM_REEL(Platform.INSTAGRAM, "Reel script", 0, 0, 0, """
            ## First 3 seconds

            ## Main part

            ## Ending

            ## Caption
            """, "a script for an Instagram reel of 30 to 60 seconds: the opening line, what is said and shown with times, the ending, and a caption with at most five hashtags"),
    YOUTUBE_SCRIPT(Platform.YOUTUBE, "Video script", 0, 100, 0, """
            ## Opening

            > Hint: Say within 15 seconds what the viewer will get.

            ## Part 1

            ## Part 2

            ## Part 3

            ## Summary and next step
            """, "a YouTube video script: a title of at most 100 characters, an opening that says what the viewer will get, parts with headings, what to show on screen in brackets, and a short summary"),
    YOUTUBE_DESCRIPTION(Platform.YOUTUBE, "Video description", 5000, 100, 0, """
            > Hint: The first two lines show in search. Say what the video covers.

            **In this video**

            - 0:00 Introduction

            **Sources**
            """, "a YouTube video description: a title of at most 100 characters, two lines that say what the video covers, a list of parts with times to fill in, and the sources");

    private final Platform platform;
    private final String label;
    private final int maxText;
    private final int maxTitle;
    private final int maxHashtags;
    private final String template;
    private final String instruction;

    PostType(Platform platform, String label, int maxText, int maxTitle, int maxHashtags, String template, String instruction) {
        this.platform = platform;
        this.label = label;
        this.maxText = maxText;
        this.maxTitle = maxTitle;
        this.maxHashtags = maxHashtags;
        this.template = template;
        this.instruction = instruction;
    }

    public Platform platform() { return platform; }
    public String label() { return label; }
    /** Most characters the platform accepts, or 0 for no limit that matters. */
    public int maxText() { return maxText; }
    public int maxTitle() { return maxTitle; }
    public int maxHashtags() { return maxHashtags; }
    public String template() { return template; }
    String instruction() { return instruction; }
    @Override public String toString() { return platform.label() + ": " + label; }

    public static List<PostType> of(Platform platform) { return Arrays.stream(values()).filter(t -> t.platform == platform).toList(); }
}
