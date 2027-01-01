package com.base13.sudasa.core;

import java.util.List;
import java.util.regex.Pattern;
import org.commonmark.Extension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.task.list.items.TaskListItemsExtension;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.DefaultUrlSanitizer;
import org.commonmark.renderer.html.HtmlRenderer;

/** Markdown to HTML. Raw HTML is shown as text and unsafe links are dropped, because documents may hold web content. */
public final class MarkdownRenderer {

    /** Link scheme for other SuDasa items, for example sudasa:12. */
    public static final String LINK_SCHEME = "sudasa";

    /** Text from elsewhere, to be shown as it is and never as formatting. */
    public static String escape(String text) { return text.replaceAll("([\\\\`*_\\[\\]<>#|~])", "\\\\$1"); }

    private static final List<Extension> EXTENSIONS = List.of(TablesExtension.create(),
            StrikethroughExtension.create(), TaskListItemsExtension.create());

    private final Parser parser = Parser.builder().extensions(EXTENSIONS).build();
    private final HtmlRenderer renderer = HtmlRenderer.builder().extensions(EXTENSIONS).escapeHtml(true).sanitizeUrls(true)
            .urlSanitizer(new DefaultUrlSanitizer(List.of("http", "https", "mailto", "file", LINK_SCHEME))).build();

    /** Settings at the top of a skill file, between two --- lines. They are not part of the text. */
    private static final Pattern FRONT_MATTER = Pattern.compile("\\A---\\R(?:[\\w-]+:.*\\R)+---(?:\\R|\\z)");

    public String toHtml(String markdown) {
        return renderer.render(parser.parse(FRONT_MATTER.matcher(markdown).replaceFirst("")));
    }
}
