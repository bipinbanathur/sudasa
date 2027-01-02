package com.base13.sudasa.core.library;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.base13.sudasa.core.AppContext;
import com.base13.sudasa.core.AppPaths;

class LibraryTest {

    @TempDir Path temp;

    @Test void categoriesPointToFolders() throws Exception {
        Path acts = Files.createDirectories(temp.resolve("Acts").resolve("Central"));
        Files.writeString(temp.resolve("Acts/a.PDF"), "");
        Files.writeString(temp.resolve("Acts/b.htm"), "");
        Files.writeString(temp.resolve("Acts/c.docx"), "");
        Files.writeString(temp.resolve("Acts/Index.html"), "");
        try (AppContext app = new AppContext(new AppPaths(temp.resolve("home")))) {
            var made = app.reference().save(new ReferenceService.Category(0, "", acts.getParent()));
            assertEquals("Acts", made.name());
            assertThrows(IllegalArgumentException.class, () -> app.reference().save(new ReferenceService.Category(0, "acts", acts)));
            assertThrows(IllegalArgumentException.class, () -> app.reference().save(new ReferenceService.Category(0, "x", temp.resolve("missing"))));
            app.reference().save(new ReferenceService.Category(made.id(), "Laws", acts.getParent()));
            assertTrue(app.indexedFolders().contains(acts.getParent()));
            assertFalse(app.studyFolders().contains(acts.getParent()));
            assertEquals(List.of("Index.html", "Central", "a.PDF", "b.htm"), FileKind.list(acts.getParent()).stream().map(e -> e.path().getFileName().toString()).toList());
            app.reference().remove(app.reference().categories().getFirst());
            assertTrue(app.reference().categories().isEmpty() && Files.isDirectory(acts));
        }
    }

    @Test void aPageIsClosedOffAndOnlyItsBodyChanges() {
        String page = "<!DOCTYPE html>\n<html lang=\"en\"><head><title>T</title><script>x()</script></head>\n<body class=\"a>b\"><p>Old</p><script>y()</script></body></html>\n";
        String shown = HtmlPage.closedOff(page, "file:///C:/My%20notes/");
        assertTrue(shown.indexOf("Content-Security-Policy") < shown.indexOf("<title>"));
        assertTrue(shown.indexOf("<head>") < shown.indexOf("Content-Security-Policy"));
        assertEquals(page.replace("Old", "New"), HtmlPage.withBody(page, "<p>New</p><script>y()</script>"));
        assertEquals("<p>New</p>", HtmlPage.withBody("<p>Old</p>", "<p>New</p>"));
        assertTrue(HtmlPage.closedOff("<p>Only</p>", "file:///x/").endsWith("<p>Only</p>"));
    }
}
