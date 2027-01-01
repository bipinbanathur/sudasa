package com.base13.sudasa.core.news;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;

/** What a news feed (RSS, RSS 1.0 or Atom) says. Reads loosely, because many feeds are not quite correct. */
record Feed(String title, List<Item> items) {

    /**
     * {@code published} is null when the feed gives no usable time. {@code publisher} is set when the feed gathers reports of others.
     * {@code full} is the whole report, when the feed brings it along.
     */
    record Item(String title, String url, String summary, String author, Instant published, String publisher, String full) { }

    private static final int MAX_ITEMS = 200;
    private static final int MAX_SUMMARY = 700;

    /** Returns null if this is not a feed. */
    static Feed read(InputStream in, String charset, String address) throws IOException {
        Document xml = Jsoup.parse(in, charset, address, Parser.xmlParser());
        Element root = xml.children().stream().filter(e -> List.of("rss", "feed", "rdf:rdf").contains(e.tagName().toLowerCase(Locale.ROOT))).findFirst().orElse(null);
        if (root == null) return null;
        Element channel = child(root, "channel");
        List<Item> items = new ArrayList<>();
        for (Element e : root.select("item, entry")) {
            if (items.size() == MAX_ITEMS) break;
            String title = plain(text(e, "title"));
            String url = link(e, address);
            if (title.isEmpty() || url == null) continue;
            String summary = plain(first(text(e, "description"), text(e, "summary"), text(e, "media:description"), text(e, "content:encoded"), text(e, "content")));
            if (summary.equals(title)) summary = "";
            if (summary.length() > MAX_SUMMARY) summary = summary.substring(0, Math.max(MAX_SUMMARY / 2, summary.lastIndexOf(' ', MAX_SUMMARY))) + "…";
            Element author = child(e, "author");
            String by = first(text(e, "dc:creator"), author == null ? "" : first(text(author, "name"), author.text()));
            items.add(new Item(cut(title, 300), url, summary, cut(plain(by), 200),
                    time(first(text(e, "pubdate"), text(e, "published"), text(e, "dc:date"), text(e, "updated"))),
                    cut(plain(first(text(e, "news:source"), text(e, "source"))), 100), full(first(text(e, "content:encoded"), text(e, "content")), summary)));
        }
        return new Feed(cut(plain(text(channel == null ? root : channel, "title")), 100), items);
    }

    /** Only text that is clearly more than the summary counts as the whole report. */
    private static String full(String html, String summary) {
        String text = PageReader.paragraphs(html);
        return text.length() > 800 && text.length() > summary.length() * 1.5 ? text.substring(0, Math.min(text.length(), 60_000)) : "";
    }

    private static Element child(Element parent, String tag) {
        return parent.children().stream().filter(c -> c.tagName().equalsIgnoreCase(tag)).findFirst().orElse(null);
    }

    private static String text(Element parent, String tag) {
        Element e = child(parent, tag);
        return e == null ? "" : e.wholeText().strip();
    }

    private static String first(String... options) {
        for (String s : options) if (!s.isBlank()) return s;
        return "";
    }

    /** Titles and summaries often hold HTML, sometimes escaped twice. */
    private static String plain(String text) { return Jsoup.parse(Jsoup.parse(text).text()).text().replaceAll("\\s+", " ").strip(); }

    private static String cut(String text, int length) { return text.length() <= length ? text : text.substring(0, length - 1) + "…"; }

    private static String link(Element item, String address) {
        String link = "";
        for (Element e : item.children()) {
            if (!e.tagName().equalsIgnoreCase("link")) continue;
            if (e.attr("href").isBlank()) link = first(link, e.text());
            else if (e.attr("rel").isEmpty() || e.attr("rel").equals("alternate")) link = first(link, e.attr("href"));
        }
        Element guid = child(item, "guid");
        if (link.isBlank() && guid != null && !guid.attr("isPermaLink").equals("false")) link = guid.text();
        return webAddress(link, address);
    }

    /** A complete web address without its tracking part, or null if it isn't one. */
    static String webAddress(String link, String base) {
        if (link.isBlank()) return null;
        try {
            URI uri = URI.create(base).resolve(link.strip().replace(" ", "%20"));
            if (uri.getHost() == null || !uri.getScheme().matches("(?i)https?")) return null;
            // Bing News links pass through its own counter; the publisher's address is inside.
            if (uri.getHost().endsWith("bing.com") && String.valueOf(uri.getPath()).endsWith("apiclick.aspx")) {
                java.util.regex.Matcher inner = java.util.regex.Pattern.compile("(?:^|&)url=([^&]+)").matcher(String.valueOf(uri.getRawQuery()));
                if (inner.find()) return webAddress(java.net.URLDecoder.decode(inner.group(1), java.nio.charset.StandardCharsets.UTF_8), base);
            }
            return uri.toString().replaceAll("#.*$", "").replaceAll("(?<=[?&])(utm_[a-z]+|at_[a-z]+)=[^&]*&?", "").replaceAll("[?&]$", "");
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static Instant time(String text) {
        if (text.isBlank()) return null;
        // Java expects one-digit days and known zone names; feeds also write "IST" and "EST".
        String t = text.strip().replaceAll("\\s+", " ").replaceAll("\\bIST$", "+0530").replaceAll("\\b(UT|UTC|Z)$", "GMT")
                .replaceAll("\\bEST$", "-0500").replaceAll("\\bEDT$", "-0400").replaceAll("\\bPST$", "-0800").replaceAll("\\bPDT$", "-0700")
                .replaceAll("\\bBST$", "+0100").replaceFirst("^[A-Za-z]{3,9}, ?", "");
        for (String pattern : List.of("d MMM yyyy HH:mm:ss Z", "d MMM yyyy HH:mm:ss z", "d MMM yyyy HH:mm:ss xxx", "d MMM yyyy HH:mm Z", "d MMM yyyy HH:mm z")) {
            try {
                return ZonedDateTime.parse(t, DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH)).toInstant();
            } catch (DateTimeException e) {
                // Try the next way of writing a time.
            }
        }
        try {
            return OffsetDateTime.parse(text.strip()).toInstant();
        } catch (DateTimeException e) {
            // Not complete; try without the offset.
        }
        try {
            return LocalDateTime.parse(text.strip().replace(' ', 'T')).toInstant(ZoneOffset.UTC);
        } catch (DateTimeException e) {
            // Perhaps only a date.
        }
        try {
            return LocalDate.parse(text.strip()).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeException e) {
            return null;
        }
    }
}
