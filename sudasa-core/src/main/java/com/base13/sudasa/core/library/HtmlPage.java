package com.base13.sudasa.core.library;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A web page on the user's computer, shown and edited without running it. Everything outside its body stays as it was written. */
public final class HtmlPage {

    private static final Pattern BODY = Pattern.compile("<body\\b(?:[^>\"']|\"[^\"]*\"|'[^']*')*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEAD = Pattern.compile("<head\\b[^>]*>|<html\\b[^>]*>|<!doctype[^>]*>", Pattern.CASE_INSENSITIVE);

    private HtmlPage() { }

    /** The page with a rule in front that stops scripts and everything from the internet. Pictures and styles beside it still work. */
    public static String closedOff(String source, String folderAddress) {
        String rule = "<meta charset=\"utf-8\"><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; form-action 'none'; img-src file: data:; "
                + "style-src file: 'unsafe-inline'; font-src file: data:\"><base href=\"" + folderAddress.replace("\"", "%22") + "\">";
        int at = 0;
        Matcher m = HEAD.matcher(source);
        // The last of doctype, html and head, as long as the body has not started.
        Matcher body = BODY.matcher(source);
        int end = body.find() ? body.start() : source.length();
        while (m.find() && m.start() < end) {
            at = m.end();
            if (m.group().toLowerCase(java.util.Locale.ROOT).startsWith("<head")) break;
        }
        // A page can also send the reader on by itself. That would reach the internet, so it is left out of what is shown.
        return source.substring(0, at) + rule + source.substring(at).replaceAll("(?i)<meta\\b[^>]*http-equiv\\s*=\\s*[\"']?refresh[^>]*>", "");
    }

    /** The source with the inside of its body replaced. A source without a body tag is only that inside. */
    public static String withBody(String source, String inside) {
        Matcher m = BODY.matcher(source);
        if (!m.find()) {
            int head = source.toLowerCase(java.util.Locale.ROOT).indexOf("</head>");
            return head < 0 ? inside : source.substring(0, head + 7) + "\n<body>" + inside + "</body>\n</html>\n";
        }
        int close = source.toLowerCase(java.util.Locale.ROOT).lastIndexOf("</body");
        String before = source.substring(m.end(), close < m.end() ? source.length() : close);
        // What follows the body ends up at its end when a page is read, so only the line ends that were there are kept.
        return source.substring(0, m.end()) + inside.stripTrailing() + before.substring(before.stripTrailing().length()) + (close < m.end() ? "" : source.substring(close));
    }
}
