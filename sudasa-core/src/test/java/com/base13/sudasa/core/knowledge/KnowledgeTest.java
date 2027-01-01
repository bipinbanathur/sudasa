package com.base13.sudasa.core.knowledge;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KnowledgeTest {

    @TempDir Path temp;
    Path law;
    KnowledgeBase kb;

    @BeforeEach void open() throws Exception {
        law = Files.createDirectories(temp.resolve("kb/Law"));
        kb = new KnowledgeBase(Files.createDirectories(temp.resolve("index")));
    }

    @AfterEach void close() throws Exception { kb.close(); }

    KnowledgeBase.Summary update() throws Exception { return kb.update(List.of(temp.resolve("kb")), (d, t, f) -> { }); }

    Path sample(String name) throws Exception {
        try (InputStream in = getClass().getResourceAsStream(name)) {
            Path file = law.resolve(name);
            Files.copy(in, file);
            return file;
        }
    }

    static void pdf(Path file, String password, String... pages) throws Exception {
        try (PDDocument doc = new PDDocument()) {
            for (String text : pages) {
                PDPage page = new PDPage();
                doc.addPage(page);
                if (text.isEmpty()) continue;
                try (PDPageContentStream out = new PDPageContentStream(doc, page)) {
                    out.beginText();
                    out.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    out.newLineAtOffset(50, 700);
                    out.showText(text);
                    out.endText();
                }
            }
            if (password != null) doc.protect(new StandardProtectionPolicy("owner", password, new AccessPermission()));
            doc.save(file.toFile());
        }
    }

    @Test void readsEveryKindOfDocument() throws Exception {
        pdf(law.resolve("Evidence Act.pdf"), null, "Relevancy of facts", "A confession to a police officer is not proved");
        sample("s.docx");
        sample("s.doc");
        sample("s.pptx");
        Files.writeString(law.resolve("n.md"), "# Torts\nNegligence needs a duty of care.\n## Damages\nRemoteness limits damages.");
        Files.write(law.resolve("old.txt"), "Café owners’ liability".getBytes(Charset.forName("windows-1252")));
        Files.writeString(law.resolve("w.html"), "<h2>Contracts</h2><div><p>Consideration is <b>essential</b>.</p></div><script>secretword</script>");
        Files.writeString(law.resolve("ignored.xyz"), "nothing");
        assertEquals(7, update().added());
        assertEquals(List.of(), kb.problems());

        assertEquals("Evidence Act.pdf, page 2", kb.search("confession", List.of(), 5).getFirst().source());
        assertEquals(2, kb.search("hearsay admissible", List.of(), 9).size());
        assertEquals("s.docx, “Exceptions”", kb.search("dying declaration", List.of(), 9).stream()
                .filter(p -> p.file().endsWith("s.docx")).findFirst().orElseThrow().source());
        assertEquals("s.pptx, slide 2", kb.search("luxury goods", List.of(), 5).getFirst().source());
        assertEquals("Damages", kb.search("remoteness", List.of(), 5).getFirst().heading());
        assertTrue(kb.search("café liability", List.of(), 5).getFirst().text().contains("’"));
        assertEquals("Consideration is essential.", kb.search("consideration", List.of(), 5).getFirst().text());
        assertTrue(kb.search("secretword", List.of(), 5).isEmpty());
    }

    @Test void findsWordFormsHindiAndNaturalQuestions() throws Exception {
        Files.writeString(law.resolve("a.txt"), "Parliament may amend the Constitution.");
        Files.writeString(law.resolve("b.txt"), "संविधान की मूल संरचना को बदला नहीं जा सकता।");
        Files.writeString(law.resolve("c.txt"), "The parliament building has a library.");
        update();
        var hits = kb.search("What is the amendment power of Parliament?", List.of(), 5);
        assertTrue(hits.getFirst().file().endsWith("a.txt"));
        assertEquals(1, kb.search("मूल संरचना", List.of(), 5).size());
        assertTrue(kb.search("\"quoted* (odd) AND NEAR:", List.of(), 5).isEmpty());
        assertTrue(kb.search("?!", List.of(), 5).isEmpty());
    }

    @Test void updatesOnlyWhatChanged() throws Exception {
        Path a = Files.writeString(law.resolve("a.txt"), "estoppel");
        Path b = Files.writeString(law.resolve("b.txt"), "easement");
        assertEquals(2, update().added());
        assertEquals(new KnowledgeBase.Summary(0, 0, 0, 0, List.of(), false), update());
        Files.writeString(a, "estoppel replaced by laches");
        Files.delete(b);
        var s = update();
        assertEquals(1, s.updated());
        assertEquals(1, s.removed());
        assertEquals(1, kb.search("laches", List.of(), 5).size());
        assertTrue(kb.search("easement", List.of(), 5).isEmpty());
        assertEquals(new KnowledgeBase.Totals(1, 1), kb.totals());
    }

    @Test void aFolderThatIsAwayKeepsItsIndexAndARemovedOneDoesNot() throws Exception {
        Files.writeString(law.resolve("a.txt"), "estoppel");
        update();
        Path away = temp.resolve("away");
        Files.move(temp.resolve("kb"), away);
        assertEquals(List.of(temp.resolve("kb")), update().missingFolders());
        assertEquals(1, kb.search("estoppel", List.of(), 5).size());
        kb.update(List.of(), (d, t, f) -> { });
        assertTrue(kb.search("estoppel", List.of(), 5).isEmpty());
    }

    @Test void problemFilesAreReportedAndDoNotStopTheRest() throws Exception {
        pdf(law.resolve("locked.pdf"), "pw", "secret");
        pdf(law.resolve("scan.pdf"), null, "");
        Files.writeString(law.resolve("broken.pdf"), "not a pdf");
        Files.writeString(law.resolve("broken.docx"), "not a zip");
        Files.writeString(law.resolve("fine.txt"), "estoppel");
        var s = update();
        assertEquals(4, s.unreadable());
        assertEquals(4, kb.problems().size());
        assertTrue(kb.problems().stream().anyMatch(p -> p.reason().contains("password")));
        assertTrue(kb.problems().stream().anyMatch(p -> p.reason().contains("scan")));
        assertEquals(1, kb.search("estoppel", List.of(), 5).size());
    }

    @Test void searchCanBeLimitedToAFolder() throws Exception {
        Files.writeString(law.resolve("a.txt"), "market power");
        Path eco = Files.createDirectories(temp.resolve("kb/Law and Economics/Unit 1/Deep"));
        Files.writeString(eco.resolve("b.txt"), "market price");
        update();
        assertEquals(1, kb.search("market", List.of(law), 5).size());
        assertEquals(2, kb.search("market", List.of(), 5).size());
        assertEquals(List.of(temp.resolve("kb"), law, temp.resolve("kb/Law and Economics"), temp.resolve("kb/Law and Economics/Unit 1")),
                kb.folders(List.of(temp.resolve("kb"))));
    }

    @Test void longTextIsSplitWithoutLosingWords() {
        String sentence = "The court held that the power to amend is limited by the basic structure. ";
        List<String> parts = KnowledgeBase.split(sentence.repeat(100) + "\n\n" + "x".repeat(5000) + "\n\nEnd.");
        assertTrue(parts.stream().allMatch(p -> p.length() <= 1400));
        assertEquals((sentence.repeat(100) + "x".repeat(5000) + "End.").replaceAll("\\s", ""), String.join("", parts).replaceAll("\\s", ""));
    }

    @Test void aDamagedIndexIsRebuilt() throws Exception {
        kb.close();
        Files.writeString(temp.resolve("index/knowledge.db"), "garbage ".repeat(500));
        kb = new KnowledgeBase(temp.resolve("index"));
        assertEquals(0, kb.totals().documents());
    }

    @Test void stoppingKeepsWhatIsDone() throws Exception {
        for (int i = 0; i < 5; i++) Files.writeString(law.resolve(i + ".txt"), "estoppel " + i);
        var s = kb.update(List.of(temp.resolve("kb")), (done, total, f) -> { if (done == 2) Thread.currentThread().interrupt(); });
        assertTrue(Thread.interrupted());
        assertTrue(s.stopped());
        assertEquals(3, kb.totals().documents());
        assertEquals(2, update().added());
    }
}
