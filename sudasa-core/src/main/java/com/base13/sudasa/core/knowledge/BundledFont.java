package com.base13.sudasa.core.knowledge;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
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
 * take more than a minute, and only matters for drawing pages, not for reading their text.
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

    @Override public FontMapping<TrueTypeFont> getTrueTypeFont(String name, PDFontDescriptor d) { return new FontMapping<>(font, true); }
    @Override public FontMapping<FontBoxFont> getFontBoxFont(String name, PDFontDescriptor d) { return new FontMapping<>(font, true); }
    @Override public CIDFontMapping getCIDFont(String name, PDFontDescriptor d, PDCIDSystemInfo i) { return new CIDFontMapping(null, font, true); }
}
