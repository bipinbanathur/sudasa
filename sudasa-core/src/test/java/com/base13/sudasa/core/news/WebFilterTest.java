package com.base13.sudasa.core.news;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class WebFilterTest {

    @Test void advertsAreToldFromNews() {
        for (String s : new String[] {"https://securepubads.g.doubleclick.net/tag/js/gpt.js", "https://cdn.taboola.com/libtrc/x/loader.js?a=1", "https://ads.example.com/b.png", "https://ad2.example.co.in/",
                "https://example.com/pagead/js/x.js", "https://example.com/static/prebid7.2.js", "https://www.google-analytics.com/collect?v=1|2"}) assertTrue(WebFilter.advert(s), s);
        for (String s : new String[] {"https://www.manoramaonline.com/news/latest-news.html", "https://adani.example.com/", "https://www.thehindu.com/news/national/kerala/", "https://ads.com/", "https://example.com/business/advertising-industry-grows",
                "https://example.com/നാട്/വാർത്ത?q=[1]", "not an address", "about:blank"}) assertFalse(WebFilter.advert(s), s);
    }

    @Test void sameWebsite() {
        assertTrue(WebFilter.sameSite("https://www.thehindu.com/a", "https://epaper.thehindu.com/b"));
        assertTrue(WebFilter.sameSite("https://a.example.co.in/", "https://b.example.co.in/"));
        assertFalse(WebFilter.sameSite("https://one.co.in/", "https://two.co.in/"));
        assertFalse(WebFilter.sameSite("", ""));
    }
}
