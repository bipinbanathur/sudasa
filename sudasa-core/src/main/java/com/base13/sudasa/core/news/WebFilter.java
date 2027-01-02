package com.base13.sudasa.core.news;

import java.net.URI;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Tells adverts and trackers on websites from the rest by their address. */
public final class WebFilter {

    /** Companies that only deliver adverts or follow readers around. Addresses below these count too. */
    private static final Set<String> HOSTS = Set.of(
            "doubleclick.net", "googlesyndication.com", "googleadservices.com", "googletagservices.com", "google-analytics.com", "googletagmanager.com", "adtrafficquality.google", "2mdn.net",
            "amazon-adsystem.com", "taboola.com", "taboolasyndication.com", "outbrain.com", "outbrainimg.com", "mgid.com", "revcontent.com", "colombiaonline.com", "adnxs.com", "adnxs-simple.com",
            "adsrvr.org", "adform.net", "adroll.com", "advertising.com", "adcolony.com", "admixer.net", "adskeeper.com", "adsterra.com", "adtelligent.com", "adventori.com", "affinity.com",
            "aniview.com", "appnexus.com", "bidswitch.net", "bidvertiser.com", "casalemedia.com", "contextweb.com", "criteo.com", "criteo.net", "dable.io", "demdex.net", "districtm.io",
            "emxdgt.com", "everesttech.net", "exelator.com", "exoclick.com", "gumgum.com", "id5-sync.com", "imrworldwide.com", "indexww.com", "infolinks.com", "inmobi.com", "izooto.com",
            "jubnaadserve.com", "krxd.net", "lijit.com", "liveintent.com", "magnite.com", "media.net", "moatads.com", "momagic.com", "onesignal.com", "openx.net", "popads.net", "popcash.net",
            "propellerads.com", "pubmatic.com", "pushengage.com", "quantserve.com", "quantcount.com", "rlcdn.com", "rubiconproject.com", "scorecardresearch.com", "sharethrough.com",
            "smartadserver.com", "sonobi.com", "sovrn.com", "spotxchange.com", "teads.tv", "themoneytizer.com", "tribalfusion.com", "triplelift.com", "truvidplayer.com", "undertone.com",
            "unibots.in", "vdo.ai", "webengage.com", "webpushr.com", "yieldmo.com", "zedo.com", "chartbeat.com", "chartbeat.net", "hotjar.com", "clarity.ms", "adgebra.in", "adgebra.co.in",
            "connect.facebook.net", "ads-twitter.com", "ads.linkedin.com", "clevertap-prod.com", "clmbtech.com", "vidgyor.com", "vidcrunch.com", "adpushup.com", "ezoic.net", "ezodn.com", "servedbyadbutler.com");

    private static final Pattern NAME = Pattern.compile("(ads?|adserver|adservice|advert|adverts|pagead\\d*|banners?)\\d*");
    private static final Pattern PATH = Pattern.compile("/(pagead|adserver|adserve|advertisements?|prebid[^/]*|gampad|googleads?)(/|\\.js|$)|/(gpt|adsbygoogle|prebid[\\w.-]*)\\.js$");

    private WebFilter() { }

    /** True if the address delivers adverts, or only reports what the reader does. */
    public static boolean advert(String address) {
        String host;
        String path;
        try {
            URI uri = URI.create(address.replaceAll("[?#].*", "").replaceAll("[^\\x21-\\x7e]|[\\[\\]{}|\\\\^`\"<>]", "_"));
            if (uri.getHost() == null) return false;
            host = uri.getHost().toLowerCase(Locale.ROOT);
            path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return false;
        }
        for (String part = host; part.contains("."); part = part.substring(part.indexOf('.') + 1)) if (HOSTS.contains(part)) return true;
        int dot = host.indexOf('.');
        return host.indexOf('.', dot + 1) > 0 && NAME.matcher(host.substring(0, dot)).matches() || PATH.matcher(path).find();
    }

    /** True if both addresses belong to the same website, judged by the end of their names. */
    public static boolean sameSite(String one, String other) {
        String a = site(one);
        return !a.isEmpty() && a.equals(site(other));
    }

    private static String site(String address) {
        try {
            String host = URI.create(address.replaceAll("[?#].*", "")).getHost();
            if (host == null) return "";
            if (host.matches("[\\d.]+")) return host;
            String[] parts = host.toLowerCase(Locale.ROOT).split("\\.");
            // Two letters at the end, after a short part, are a country ending such as co.in.
            int keep = parts.length > 2 && parts[parts.length - 1].length() == 2 && parts[parts.length - 2].length() <= 3 ? 3 : 2;
            return String.join(".", java.util.Arrays.copyOfRange(parts, Math.max(0, parts.length - keep), parts.length));
        } catch (IllegalArgumentException e) {
            return "";
        }
    }
}
