package com.base13.sudasa.core.news;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

/** Fetches feeds. Sends nothing about the user: no cookies, and only the program's name. */
final class FeedReader implements AutoCloseable {

    /** {@code feed} is null when nothing changed since the last time. */
    record Result(Feed feed, String address, String etag, String modified) { }

    /** A reason the user can understand. */
    static final class FeedException extends IOException {
        private static final long serialVersionUID = 1L;
        FeedException(String reason) { super(reason); }
    }

    private static final int MAX_BYTES = 8_000_000;
    private static final Pattern CHARSET = Pattern.compile("(?i)charset=\"?([\\w-]+)");

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL).build();

    /** Reads a known feed. */
    Result read(String address, String etag, String modified) throws IOException { return read(address, etag, modified, false); }

    /** Reads a feed, or the feed that a website's own page points to. */
    Result find(String address) throws IOException { return read(address, null, null, true); }

    /** Reads a report's own page. Null when its text can't be recognised. */
    PageReader.Page page(String address) throws IOException {
        Reply reply = send(HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(25)).header("User-Agent", "SuDasa feed reader")
                .header("Accept", "text/html,application/xhtml+xml"), "The report is no longer at this address.");
        return PageReader.read(Jsoup.parse(new ByteArrayInputStream(reply.body()), reply.charset(), reply.from()));
    }

    private record Reply(int status, byte[] body, String from, String charset, java.net.http.HttpHeaders headers) { }

    private Result read(String address, String etag, String modified, boolean search) throws IOException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(30)).header("User-Agent", "SuDasa feed reader")
                .header("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, */*;q=0.5");
        if (etag != null) request.header("If-None-Match", etag);
        if (modified != null) request.header("If-Modified-Since", modified);
        Reply reply = send(request, "There is no feed at this address any more.");
        if (reply.status() == 304) return new Result(null, address, etag, modified);
        String from = reply.from();
        Feed feed = Feed.read(new ByteArrayInputStream(reply.body()), reply.charset(), from);
        if (feed != null) {
            return new Result(feed, address, reply.headers().firstValue("ETag").orElse(null), reply.headers().firstValue("Last-Modified").orElse(null));
        }
        if (search) {
            for (Element e : Jsoup.parse(new ByteArrayInputStream(reply.body()), reply.charset(), from).select("link[rel~=(?i)alternate][type~=(?i)application/(rss|atom)\\+xml]")) {
                String target = Feed.webAddress(e.attr("href"), from);
                if (target != null) return read(target, null, null, false);
            }
        }
        throw new FeedException("This address is not a news feed, and its page doesn't name one.");
    }

    private Reply send(HttpRequest.Builder request, String gone) throws IOException {
        HttpResponse<InputStream> response;
        byte[] body;
        try {
            response = client.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = response.body()) {
                body = in.readNBytes(MAX_BYTES + 1);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        } catch (java.net.http.HttpTimeoutException e) {
            throw new FeedException("It took too long to answer.");
        } catch (IOException e) {
            throw new FeedException("It could not be reached.");
        }
        int status = response.statusCode();
        if (status == 401 || status == 403) throw new FeedException("The publisher does not allow reading it this way.");
        if (status == 404 || status == 410) throw new FeedException(gone);
        if (status == 429) throw new FeedException("The publisher asks to wait before reading it again.");
        if (status != 200 && status != 304) throw new FeedException("The publisher's website has a problem (" + status + ").");
        if (body.length > MAX_BYTES) throw new FeedException("It is too large.");
        Matcher m = CHARSET.matcher(response.headers().firstValue("Content-Type").orElse(""));
        String charset = m.find() && java.nio.charset.Charset.isSupported(m.group(1)) ? m.group(1) : null;
        return new Reply(status, body, response.uri().toString(), charset, response.headers());
    }

    @Override public void close() { client.shutdownNow(); }
}
