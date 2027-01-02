package com.base13.sudasa.core.knowledge;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.fontbox.FontBoxFont;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.font.CIDFontMapping;
import org.apache.pdfbox.pdmodel.font.FontMapper;
import org.apache.pdfbox.pdmodel.font.FontMapping;
import org.apache.pdfbox.pdmodel.font.PDCIDSystemInfo;
import org.apache.pdfbox.pdmodel.font.PDFontDescriptor;

/**
 * Stands in for fonts a PDF doesn't carry. PDFBox would otherwise read every font installed in Windows first, which can
 * take more than a minute. Only the usual fonts of Windows are looked up by their file, so that pages look right when they are shown.
 */
final class BundledFont implements FontMapper {

    private final TrueTypeFont font;

    BundledFont() {
        try (InputStream in = FontMapper.class.getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf")) {
            font = new TTFParser().parse(new RandomAccessReadBuffer(in));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private final Map<String, TrueTypeFont> windows = new ConcurrentHashMap<>();

    private TrueTypeFont font(String name, PDFontDescriptor d) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        String folder = System.getenv("WINDIR");
        if (folder == null) return font;
        boolean bold = n.contains("bold") || d != null && d.isForceBold();
        boolean italic = n.contains("italic") || n.contains("oblique") || d != null && d.isItalic();
        String family = n.contains("courier") || d != null && d.isFixedPitch() ? "cour" : n.contains("times") || n.contains("georgia") || d != null && d.isSerif() ? "times" : "arial";
        String file = family + (bold && italic ? "bi" : bold ? "bd" : italic ? "i" : "") + ".ttf";
        return windows.computeIfAbsent(file, f -> {
            try {
                return new TTFParser().parse(new RandomAccessReadBuffer(Files.readAllBytes(Path.of(folder, "Fonts", f))));
            } catch (IOException | RuntimeException e) {
                return font;
            }
        });
    }

    @Override public FontMapping<TrueTypeFont> getTrueTypeFont(String name, PDFontDescriptor d) { return new FontMapping<>(font(name, d), true); }
    @Override public FontMapping<FontBoxFont> getFontBoxFont(String name, PDFontDescriptor d) { return new FontMapping<>(font(name, d), true); }
    @Override public CIDFontMapping getCIDFont(String name, PDFontDescriptor d, PDCIDSystemInfo i) { return new CIDFontMapping(null, font, true); }
}
