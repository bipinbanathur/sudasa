package com.base13.sudasa.core.knowledge;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

/** Reads the text of a document, keeping track of the page, slide or heading it came from. */
final class TextExtractor {

    static { org.apache.pdfbox.pdmodel.font.FontMappers.set(new BundledFont()); }

    /** {@code place} is what the user can look up, such as "page 12"; either field may be empty. */
    record Section(String place, String heading, String text) { }

    /** A reason the user can understand. */
    static final class UnreadableException extends IOException {
        private static final long serialVersionUID = 1L;
        UnreadableException(String reason) { super(reason); }
    }

    static final Set<String> TYPES = Set.of("pdf", "docx", "doc", "pptx", "txt", "md", "markdown", "html", "htm");
    private static final long MAX_XML = 200_000_000;

    private TextExtractor() { }

    static String type(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    static List<Section> extract(Path file) throws IOException {
        return switch (type(file)) {
            case "pdf" -> pdf(file);
            case "docx" -> docx(file);
            case "doc" -> doc(file);
            case "pptx" -> pptx(file);
            case "html", "htm" -> html(file);
            case "md", "markdown" -> markdown(text(file));
            default -> List.of(new Section("", "", text(file)));
        };
    }

    private static List<Section> pdf(Path file) throws IOException {
        try (PDDocument document = Loader.loadPDF(file.toFile())) {
            List<Section> sections = new ArrayList<>();
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setParagraphEnd("\n\n");
            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                sections.add(new Section("page " + page, "", stripper.getText(document)));
            }
            return sections;
        } catch (InvalidPasswordException e) {
            throw new UnreadableException("It is protected with a password.");
        }
    }

    private static List<Section> doc(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file); HWPFDocument document = new HWPFDocument(in); WordExtractor words = new WordExtractor(document)) {
            return List.of(new Section("", "", String.join("\n", words.getParagraphText())));
        }
    }

    private static List<Section> html(Path file) throws IOException {
        Element body = Jsoup.parse(file.toFile(), null).body();
        body.select("script, style, nav, noscript").remove();
        Sections out = new Sections();
        for (Element e : body.select("h1, h2, h3, h4, p, li, td, th, pre, blockquote, dt, dd, div")) {
            if (e.tagName().matches("h[1-4]")) out.heading(e.text());
            else {
                String own = e.tagName().equals("pre") ? e.wholeText() : e.ownText().isBlank() && e.childrenSize() > 0 && !e.tagName().equals("p") ? "" : inline(e);
                if (!own.isBlank()) out.line(own);
            }
        }
        return out.done();
    }

    /** An element's text without that of nested blocks, which are visited on their own. */
    private static String inline(Element e) {
        Element copy = e.clone();
        copy.select("h1, h2, h3, h4, p, li, td, th, pre, blockquote, dt, dd, div").stream().filter(c -> c != copy).forEach(Element::remove);
        return copy.text();
    }

    private static List<Section> markdown(String text) {
        Sections out = new Sections();
        boolean code = false;
        for (String line : text.split("\\R", -1)) {
            if (line.startsWith("```")) code = !code;
            if (!code && line.matches("#{1,6}\\s+.*")) out.heading(line.replaceFirst("#+\\s+", "").replaceFirst("\\s+#+$", ""));
            else out.line(line);
        }
        return out.done();
    }

    private static String text(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        if (bytes.length >= 2 && (bytes[0] == (byte) 0xFF && bytes[1] == (byte) 0xFE || bytes[0] == (byte) 0xFE && bytes[1] == (byte) 0xFF)) {
            return new String(bytes, StandardCharsets.UTF_16);
        }
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("windows-1252"));
        }
    }

    // Word and PowerPoint files are zip files of XML.

    private static List<Section> docx(Path file) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            Sections out = new Sections();
            word(zip, "word/document.xml", out);
            if (zip.getEntry("word/footnotes.xml") != null) {
                out.heading("Footnotes");
                word(zip, "word/footnotes.xml", out);
            }
            return out.done();
        }
    }

    private static void word(ZipFile zip, String entry, Sections out) throws IOException {
        StringBuilder line = new StringBuilder();
        boolean[] heading = {false};
        xml(zip, entry, new Xml() {
            @Override public void start(XMLStreamReader r) {
                switch (r.getLocalName()) {
                    case "p" -> heading[0] = false;
                    case "pStyle" -> {
                        String style = r.getAttributeValue(r.getNamespaceURI(), "val");
                        heading[0] = style != null && style.toLowerCase(Locale.ROOT).matches("(heading|title).*");
                    }
                    case "tab" -> line.append(' ');
                    case "br", "cr" -> line.append('\n');
                    default -> { }
                }
            }
            @Override public void text(String element, String text) { if (element.equals("t")) line.append(text); }
            @Override public void end(String element) {
                if (!element.equals("p")) return;
                if (heading[0] && !line.toString().isBlank()) out.heading(line.toString());
                else out.line(line.toString());
                line.setLength(0);
            }
        });
    }

    private static List<Section> pptx(Path file) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            Map<String, String> targets = new HashMap<>();
            xml(zip, "ppt/_rels/presentation.xml.rels", new Xml() {
                @Override public void start(XMLStreamReader r) {
                    if (r.getLocalName().equals("Relationship")) targets.put(r.getAttributeValue(null, "Id"), r.getAttributeValue(null, "Target"));
                }
            });
            List<String> slides = new ArrayList<>();
            xml(zip, "ppt/presentation.xml", new Xml() {
                @Override public void start(XMLStreamReader r) {
                    if (!r.getLocalName().equals("sldId")) return;
                    for (int i = 0; i < r.getAttributeCount(); i++) {
                        String target = targets.get(r.getAttributeValue(i));
                        if (r.getAttributePrefix(i) != null && !r.getAttributePrefix(i).isEmpty() && target != null) {
                            slides.add(target.startsWith("/") ? target.substring(1) : "ppt/" + target);
                        }
                    }
                }
            });
            List<Section> sections = new ArrayList<>();
            for (int i = 0; i < slides.size(); i++) {
                StringBuilder text = new StringBuilder(drawing(zip, slides.get(i)));
                String rels = slides.get(i).replaceFirst("slides/", "slides/_rels/") + ".rels";
                String[] notes = {null};
                if (zip.getEntry(rels) != null) xml(zip, rels, new Xml() {
                    @Override public void start(XMLStreamReader r) {
                        String target = r.getLocalName().equals("Relationship") ? r.getAttributeValue(null, "Target") : null;
                        if (target != null && target.contains("notesSlide")) notes[0] = "ppt/" + target.replaceFirst("^(\\.\\./|/ppt/)", "");
                    }
                });
                if (notes[0] != null && zip.getEntry(notes[0]) != null) text.append("\n").append(drawing(zip, notes[0]));
                sections.add(new Section("slide " + (i + 1), "", text.toString()));
            }
            return sections;
        }
    }

    private static String drawing(ZipFile zip, String entry) throws IOException {
        StringBuilder text = new StringBuilder();
        xml(zip, entry, new Xml() {
            @Override public void text(String element, String t) { if (element.equals("t")) text.append(t); }
            @Override public void end(String element) { if (element.equals("p") || element.equals("br")) text.append('\n'); }
        });
        return text.toString();
    }

    private interface Xml {
        default void start(XMLStreamReader reader) { }
        default void text(String element, String text) { }
        default void end(String element) { }
    }

    private static void xml(ZipFile zip, String name, Xml handler) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) throw new UnreadableException("Part of the file is missing.");
        if (entry.getSize() > MAX_XML) throw new UnreadableException("It is too large to read.");
        XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_COALESCING, true);
        try (InputStream in = zip.getInputStream(entry)) {
            XMLStreamReader reader = factory.createXMLStreamReader(in);
            String element = "";
            int fallback = 0; // The same text again, for older programs.
            while (reader.hasNext()) {
                switch (reader.next()) {
                    case XMLStreamConstants.START_ELEMENT -> {
                        element = reader.getLocalName();
                        if (element.equals("Fallback")) fallback++;
                        if (fallback == 0) handler.start(reader);
                    }
                    case XMLStreamConstants.CHARACTERS -> { if (fallback == 0) handler.text(element, reader.getText()); }
                    case XMLStreamConstants.END_ELEMENT -> {
                        if (fallback == 0) handler.end(reader.getLocalName());
                        if (reader.getLocalName().equals("Fallback")) fallback--;
                        element = "";
                    }
                    default -> { }
                }
            }
        } catch (XMLStreamException e) {
            throw new UnreadableException("The file is damaged.");
        }
    }

    /** Collects lines under the latest heading. */
    private static final class Sections {
        private final List<Section> list = new ArrayList<>();
        private final StringBuilder text = new StringBuilder();
        private String heading = "";

        void heading(String next) {
            flush();
            heading = next.strip();
        }

        void line(String line) { text.append(line).append('\n'); }

        private void flush() {
            if (!text.toString().isBlank() || !heading.isEmpty()) list.add(new Section("", heading, text.toString()));
            text.setLength(0);
        }

        List<Section> done() {
            flush();
            return list;
        }
    }
}
