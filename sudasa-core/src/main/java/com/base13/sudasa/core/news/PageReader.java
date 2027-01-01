package com.base13.sudasa.core.news;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/** Finds the text of a report in a publisher's page, leaving out menus, advertisements and links to other reports. */
final class PageReader {

    /** {@code text} is plain paragraphs separated by an empty line. {@code partly} when the publisher keeps the rest for subscribers. */
    record Page(String text, boolean partly) { }

    private static final int ENOUGH = 250;
    private static final int MOST = 60_000;
    private static final String CLUTTER = "script, style, noscript, nav, aside, footer, header, form, figure, iframe, button, svg, template, [hidden], [aria-hidden=true], "
            + "[class*=related], [class*=newsletter], [class*=advert], [class*=social], [class*=share], [class*=comment], [class*=promo], [class*=also-read]";

    private PageReader() { }

    /** Null when the page has no text that can be recognised. */
    static Page read(Document page) {
        String published = "";
        boolean open = true;
        for (Element script : page.select("script[type=application/ld+json]")) {
            try {
                for (JsonNode n : articles(new ObjectMapper().readTree(script.data()), new ArrayList<>())) {
                    if (n.path("isAccessibleForFree").asText("true").equalsIgnoreCase("false")) open = false;
                    String body = n.path("articleBody").asText("");
                    if (body.length() > published.length()) published = body;
                }
            } catch (java.io.IOException e) {
                // Not every page writes this correctly. The visible text is used then.
            }
        }
        String shown = visible(page);
        // What a publisher keeps for subscribers is not taken from the page's hidden data.
        String best = open && published.length() > shown.length() * 1.3 ? paragraphs(published) : shown;
        if (best.length() < ENOUGH) return null;
        return new Page(best.length() <= MOST ? best : best.substring(0, MOST) + "…", !open);
    }

    private static List<JsonNode> articles(JsonNode n, List<JsonNode> into) {
        if (n.isArray()) n.forEach(c -> articles(c, into));
        else if (n.isObject()) {
            if (n.path("@type").toString().matches(".*(Article|Posting|Report).*")) into.add(n);
            if (n.has("@graph")) articles(n.get("@graph"), into);
        }
        return into;
    }

    /** HTML as plain paragraphs. */
    static String paragraphs(String text) {
        String plain = org.jsoup.Jsoup.parse(text.replaceAll("(?i)<br\\s*/?>|</p>", "\n").replace("\n", "\u0001")).text().replace('\u0001', '\n');
        return plain.lines().map(String::strip).filter(l -> !l.isEmpty()).reduce((a, b) -> a + "\n\n" + b).orElse("");
    }

    private static String visible(Document page) {
        Element body = page.body().clone();
        body.select(CLUTTER).stream().filter(e -> e != body && !e.hasAttr("itemprop") && e.select("p").size() < 8).forEach(Element::remove);
        Element best = body.select("[itemprop=articleBody]").first();
        if (best == null || best.text().length() < ENOUGH) {
            // The element whose own paragraphs hold the most text, counting those one level further in by half.
            Map<Element, Double> score = new HashMap<>();
            for (Element p : body.select("p")) {
                String text = p.text();
                if (text.length() < 40 || p.select("a").text().length() > text.length() / 2) continue;
                Element in = p.parent();
                score.merge(in, (double) text.length(), Double::sum);
                if (in.parent() != null && in != body) score.merge(in.parent(), text.length() / 2.0, Double::sum);
            }
            best = score.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
        }
        if (best == null) return "";
        List<String> parts = new ArrayList<>();
        for (Element e : best.select("p, h2, h3, h4, li, blockquote")) {
            if (e.parents().stream().anyMatch(a -> a.tagName().matches("p|li|blockquote"))) continue;
            String text = e.text().strip();
            boolean link = !e.select("a").isEmpty() && e.select("a").text().length() > text.length() * 0.7;
            if (text.isEmpty() || link || parts.contains(text)) continue;
            parts.add(text);
        }
        String text = String.join("\n\n", parts);
        return text.isEmpty() && best.hasAttr("itemprop") ? best.text() : text;
    }
}
