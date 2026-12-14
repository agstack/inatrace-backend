package com.abelium.inatrace.tools.documents;

import org.apache.poi.ooxml.POIXMLDocumentPart;
import org.apache.poi.openxml4j.opc.PackagePart;
import org.apache.poi.wp.usermodel.HeaderFooterType;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFFooter;
import org.apache.poi.xwpf.usermodel.XWPFHeader;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTAltChunk;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBookmark;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Characterization tests for {@link DocxDocumentCreator}. The templates are
 * synthetic; deployment-provided templates are not exercised here. Known edge
 * cases that pin current behavior are tracked in #248.
 */
class DocxDocumentCreatorTest {

    private static final String PLACEHOLDER = "TEMPLATE-PLACEHOLDER";

    @TempDir
    Path temporaryDirectory;

    @Test
    void replacesBookmarkInParagraphAndRemovesBookmarkMarker() throws Exception {
        byte[] template = template(doc -> {
            XWPFParagraph paragraph = doc.createParagraph();
            textRun(paragraph, "Caption: ");
            bookmark(paragraph, "name", 1);
            textRun(paragraph, " after");
        });
        SimpleForm form = new SimpleForm(template);
        form.name = "Acme Coffee";

        byte[] result = fill(form);

        try (XWPFDocument doc = read(result)) {
            XWPFParagraph paragraph = doc.getParagraphs().get(0);
            assertEquals("Caption: Acme Coffee after", paragraph.getText());
            assertTrue(paragraph.getCTP().getBookmarkStartList().isEmpty());
        }
    }

    @Test
    void replacesMultipleBookmarksInSeparateParagraphsAndPreservesUnmatchedOnes() throws Exception {
        byte[] template = template(doc -> {
            XWPFParagraph first = doc.createParagraph();
            bookmark(first, "first", 1);
            XWPFParagraph second = doc.createParagraph();
            bookmark(second, "second", 2);
            XWPFParagraph third = doc.createParagraph();
            textRun(third, "Keep ");
            bookmark(third, "unmatched", 3);
            textRun(third, " untouched");
        });
        SimpleForm form = new SimpleForm(template);
        form.first = "One";
        form.second = "Two";

        byte[] result = fill(form);

        try (XWPFDocument doc = read(result)) {
            assertEquals("One", doc.getParagraphs().get(0).getText());
            assertEquals("Two", doc.getParagraphs().get(1).getText());
            assertEquals("Keep " + PLACEHOLDER + " untouched", doc.getParagraphs().get(2).getText());
            assertEquals("unmatched", doc.getParagraphs().get(2).getCTP().getBookmarkStartList().get(0).getName());
        }
    }

    @Test
    void replacesMultipleBookmarksInTheSameParagraph() throws Exception {
        byte[] template = template(doc -> {
            XWPFParagraph paragraph = doc.createParagraph();
            textRun(paragraph, "A=");
            bookmark(paragraph, "first", 1);
            textRun(paragraph, "; B=");
            bookmark(paragraph, "second", 2);
            textRun(paragraph, "; end");
        });
        SimpleForm form = new SimpleForm(template);
        form.first = "1";
        form.second = "2";

        byte[] result = fill(form);

        try (XWPFDocument doc = read(result)) {
            assertEquals("A=1; B=2; end", doc.getParagraphs().get(0).getText());
            assertTrue(doc.getParagraphs().get(0).getCTP().getBookmarkStartList().isEmpty());
        }
    }

    @Test
    void replacesBookmarksInTablesHeadersAndFooters() throws Exception {
        byte[] template = template(doc -> {
            XWPFTable bodyTable = doc.createTable(1, 2);
            bookmark(cellParagraph(bodyTable.getRow(0).getCell(0)), "body_table", 1);

            XWPFHeader header = doc.createHeader(HeaderFooterType.DEFAULT);
            XWPFParagraph headerParagraph = header.createParagraph();
            bookmark(headerParagraph, "header_text", 2);
            XWPFTable headerTable = header.createTable(1, 1);
            bookmark(cellParagraph(headerTable.getRow(0).getCell(0)), "header_table", 3);

            XWPFFooter footer = doc.createFooter(HeaderFooterType.DEFAULT);
            XWPFParagraph footerParagraph = footer.createParagraph();
            bookmark(footerParagraph, "footer_text", 4);
            XWPFTable footerTable = footer.createTable(1, 1);
            bookmark(cellParagraph(footerTable.getRow(0).getCell(0)), "footer_table", 5);
        });
        SimpleForm form = new SimpleForm(template);
        form.bodyTable = "body table";
        form.headerText = "header text";
        form.headerTable = "header table";
        form.footerText = "footer text";
        form.footerTable = "footer table";

        byte[] result = fill(form);

        try (XWPFDocument doc = read(result)) {
            assertEquals("body table", doc.getTables().get(0).getRow(0).getCell(0).getText());
            XWPFHeader header = doc.getHeaderList().get(0);
            assertEquals("header text", header.getParagraphs().get(0).getText());
            assertEquals("header table", header.getTables().get(0).getRow(0).getCell(0).getText());
            XWPFFooter footer = doc.getFooterList().get(0);
            assertEquals("footer text", footer.getParagraphs().get(0).getText());
            assertEquals("footer table", footer.getTables().get(0).getRow(0).getCell(0).getText());
        }
    }

    @Test
    void replacesOnlyTheFirstBookmarkInATableCellCurrentBehaviour() throws Exception {
        byte[] template = template(doc -> {
            XWPFTable table = doc.createTable(1, 1);
            XWPFTableCell cell = table.getRow(0).getCell(0);
            bookmark(cellParagraph(cell), "cellFirst", 1);
            bookmark(cell.addParagraph(), "cellSecond", 2);
        });
        SimpleForm form = new SimpleForm(template);
        form.cellFirst = "first";
        form.cellSecond = "second";

        byte[] result = fill(form);

        try (XWPFDocument doc = read(result)) {
            // Current behaviour: replacing a table cell returns after the first
            // bookmark, so the second bookmark and its placeholder disappear.
            // See #226 for the investigation.
            assertEquals("first", doc.getTables().get(0).getRow(0).getCell(0).getText());
        }
    }

    @Test
    void replacesRepeatableAndInheritedBookmarks() throws Exception {
        byte[] template = template(doc -> {
            bookmark(doc.createParagraph(), "base", 1);
            bookmark(doc.createParagraph(), "first", 2);
            bookmark(doc.createParagraph(), "second", 3);
        });
        RepeatableForm form = new RepeatableForm(template);
        form.base = "base value";
        form.both = "both value";

        byte[] result = fill(form);

        try (XWPFDocument doc = read(result)) {
            assertEquals("base value", doc.getParagraphs().get(0).getText());
            assertEquals("both value", doc.getParagraphs().get(1).getText());
            assertEquals("both value", doc.getParagraphs().get(2).getText());
        }
    }

    @Test
    void replacesBookmarkFromProvidesBookmarkValue() throws Exception {
        byte[] template = template(doc -> bookmark(doc.createParagraph(), "rich", 1));
        RichForm form = new RichForm(template);

        byte[] result = fill(form);

        try (XWPFDocument doc = read(result)) {
            assertEquals("rich value", doc.getParagraphs().get(0).getText());
        }
    }

    @Test
    void removesPlaceholderForNullOrEmptyValuesAndKeepsUnmatchedBookmarks() throws Exception {
        byte[] template = template(doc -> {
            bookmark(doc.createParagraph(), "nullValue", 1);
            bookmark(doc.createParagraph(), "emptyValue", 2);
            bookmark(doc.createParagraph(), "missingValue", 3);
        });
        SimpleForm form = new SimpleForm(template);
        form.nullValue = null;
        form.emptyValue = "";

        byte[] result = fill(form);

        try (XWPFDocument doc = read(result)) {
            // A null or empty value removes the placeholder together with the marker
            // (#247). An unmatched bookmark keeps both, so the gap is still traceable.
            assertEquals("", doc.getParagraphs().get(0).getText());
            assertEquals("", doc.getParagraphs().get(1).getText());
            assertTrue(doc.getParagraphs().get(0).getRuns().isEmpty());
            assertTrue(doc.getParagraphs().get(1).getRuns().isEmpty());
            assertTrue(doc.getParagraphs().get(0).getCTP().getBookmarkStartList().isEmpty());
            assertTrue(doc.getParagraphs().get(1).getCTP().getBookmarkStartList().isEmpty());
            assertEquals(PLACEHOLDER, doc.getParagraphs().get(2).getText());
            assertEquals("missingValue",
                    doc.getParagraphs().get(2).getCTP().getBookmarkStartList().get(0).getName());
        }
    }

    @Test
    void preservesAccentsAndSpecialCharactersInSingleLineText() throws Exception {
        byte[] template = template(doc -> bookmark(doc.createParagraph(), "text", 1));
        SimpleForm form = new SimpleForm(template);
        form.text = "Ação & café <tag> \"quote\"";

        byte[] result = fill(form);

        try (XWPFDocument doc = read(result)) {
            assertEquals("Ação & café <tag> \"quote\"", doc.getParagraphs().get(0).getText());
        }
    }

    @Test
    void keepsBothLinesOfAMultiLineValueSeparatedByABreak() throws Exception {
        byte[] template = template(doc -> bookmark(doc.createParagraph(), "text", 1));
        SimpleForm form = new SimpleForm(template);
        form.text = "Ação\n segunda linha & <tag> \"quote\"";

        byte[] result = fill(form);

        try (XWPFDocument doc = read(result)) {
            XWPFParagraph paragraph = doc.getParagraphs().get(0);
            // #246: both lines stay in the paragraph, separated by a line break, instead
            // of the second insertion removing the first line.
            var runs = paragraph.getCTP().getRList();
            assertEquals(3, runs.size());
            assertEquals("Ação", runs.get(0).getTArray(0).getStringValue());
            assertEquals(1, runs.get(1).sizeOfBrArray());
            assertEquals(" segunda linha & <tag> \"quote\"",
                    runs.get(2).getTArray(0).getStringValue());
        }
    }

    @Test
    void inheritsFontFamilyAndSizeFromTheTemplateRun() throws Exception {
        byte[] template = template(doc -> {
            XWPFParagraph paragraph = doc.createParagraph();
            styledRun(paragraph, "Caption: ", "Calibri", 12);
            bookmark(paragraph, "name", 1);
        });
        SimpleForm form = new SimpleForm(template);
        form.name = "Styled value";

        byte[] result = fill(form);

        try (XWPFDocument doc = read(result)) {
            XWPFRun valueRun = doc.getParagraphs().get(0).getRuns().stream()
                    .filter(run -> "Styled value".equals(run.text()))
                    .findFirst()
                    .orElseThrow();
            assertEquals("Calibri", valueRun.getFontFamily());
            assertEquals(12, valueRun.getFontSize());
        }
    }

    @Test
    void createsAClickableHyperlinkInsideTheHyperlinkElement() throws Exception {
        byte[] template = template(doc -> bookmark(doc.createParagraph(), "link", 1));
        HyperlinkForm form = new HyperlinkForm(template);

        byte[] result = fill(form);

        try (XWPFDocument doc = read(result)) {
            XWPFParagraph paragraph = doc.getParagraphs().get(0);
            // #245: the run stays inside the w:hyperlink element, so the text is a
            // real hyperlink; the relationship is still carried by the document part.
            var links = paragraph.getCTP().getHyperlinkList();
            assertEquals(1, links.size());
            assertEquals(1, links.get(0).sizeOfRArray());
            assertEquals("Open", links.get(0).getRArray(0).getTArray(0).getStringValue());
            assertTrue(paragraph.getCTP().getRList().isEmpty());
            assertEquals("https://example.test/path",
                    doc.getHyperlinkByID(links.get(0).getId()).getURL());
        }
    }

    @Test
    void createsHtmlAltChunkWithExpectedPart() throws Exception {
        byte[] result = fillInSubprocess("supported-following");

        try (XWPFDocument doc = read(result)) {
            var chunks = doc.getDocument().getBody().getAltChunkList();
            assertEquals(2, chunks.size());
            assertFalse(chunks.get(0).getId().equals(chunks.get(1).getId()));
            assertHtmlChunk(doc, chunks.get(0), "<p><b>first</b></p>");
            assertHtmlChunk(doc, chunks.get(1), "<p><i>second</i></p>");
        }
    }

    @Test
    void createsBodyHtmlAltChunkWithoutFollowingBlock() throws Exception {
        byte[] result = fillInSubprocess("body-no-section");

        try (XWPFDocument doc = read(result)) {
            var chunks = doc.getDocument().getBody().getAltChunkList();
            assertEquals(1, chunks.size());
            assertHtmlChunk(doc, chunks.get(0), "<p>body only</p>");
        }
    }

    @Test
    void createsBodyHtmlAltChunkBeforeSection() throws Exception {
        byte[] result = fillInSubprocess("body-section");

        try (XWPFDocument doc = read(result)) {
            var chunks = doc.getDocument().getBody().getAltChunkList();
            assertEquals(1, chunks.size());
            assertHtmlChunk(doc, chunks.get(0), "<p>before section</p>");
        }
    }

    @Test
    void createsHeaderAndFooterHtmlAltChunksAtEnd() throws Exception {
        byte[] result = fillInSubprocess("header-footer");

        try (XWPFDocument doc = read(result)) {
            var header = doc.getHeaderList().get(0);
            var headerChunks = header._getHdrFtr().getAltChunkList();
            assertEquals(1, headerChunks.size());
            assertHtmlChunk(header, headerChunks.get(0), "<p>header html</p>");

            var footer = doc.getFooterList().get(0);
            var footerChunks = footer._getHdrFtr().getAltChunkList();
            assertEquals(1, footerChunks.size());
            assertHtmlChunk(footer, footerChunks.get(0), "<p>footer html</p>");
        }
    }

    @Test
    void createsHtmlAltChunksInHeaderAndFooterTableCells() throws Exception {
        byte[] result = fillInSubprocess("header-footer-table");

        try (XWPFDocument doc = read(result)) {
            var header = doc.getHeaderList().get(0);
            var headerChunks = header.getTables().get(0).getRow(0).getCell(0)
                    .getCTTc().getAltChunkList();
            assertEquals(1, headerChunks.size());
            assertHtmlChunk(header, headerChunks.get(0), "<p>header table html</p>");

            var footer = doc.getFooterList().get(0);
            var footerChunks = footer.getTables().get(0).getRow(0).getCell(0)
                    .getCTTc().getAltChunkList();
            assertEquals(1, footerChunks.size());
            assertHtmlChunk(footer, footerChunks.get(0), "<p>footer table html</p>");
        }
    }

    @Test
    void createsHtmlAltChunkInSingleCellTable() throws Exception {
        byte[] result = fillInSubprocess("table-single");

        try (XWPFDocument doc = read(result)) {
            var cell = doc.getTables().get(0).getRow(0).getCell(0);
            var chunks = cell.getCTTc().getAltChunkList();
            assertEquals(1, chunks.size());
            assertHtmlChunk(doc, chunks.get(0), "<p>single cell</p>");
        }
    }

    @Test
    void createsHtmlAltChunkInTableWithFollowingCell() throws Exception {
        byte[] result = fillInSubprocess("table-following");

        try (XWPFDocument doc = read(result)) {
            var row = doc.getTables().get(0).getRow(0);
            var chunks = row.getCell(0).getCTTc().getAltChunkList();
            assertEquals(1, chunks.size());
            assertHtmlChunk(doc, chunks.get(0), "<p>first cell</p>");
            assertEquals("next cell", row.getCell(1).getText());
        }
    }

    @Test
    void keepsMultipleHtmlAltChunksInOrder() throws Exception {
        byte[] result = fillInSubprocess("multiple-inline");

        try (XWPFDocument doc = read(result)) {
            var chunks = doc.getDocument().getBody().getAltChunkList();
            assertEquals(2, chunks.size());
            assertHtmlChunk(doc, chunks.get(0), "<p>first html</p>");
            assertHtmlChunk(doc, chunks.get(1), "<p>second html</p>");
        }
    }

    @Test
    void fillsTemplateProvidedAsBytesAndAsPath() throws Exception {
        byte[] template = template(doc -> bookmark(doc.createParagraph(), "name", 1));
        SimpleForm bytesForm = new SimpleForm(template);
        bytesForm.name = "From bytes";
        try (XWPFDocument doc = read(fill(bytesForm))) {
            assertEquals("From bytes", doc.getParagraphs().get(0).getText());
        }

        Path templateFile = temporaryDirectory.resolve("template.docx");
        Files.write(templateFile, template);
        PathForm pathForm = new PathForm(templateFile.getFileName().toString());
        pathForm.name = "From path";

        try (DocxDocumentCreator creator = new DocxDocumentCreator(temporaryDirectory.toString())) {
            creator.fill(pathForm);
            byte[] result = creator.toByteArray();
            try (XWPFDocument doc = read(result)) {
                assertEquals("From path", doc.getParagraphs().get(0).getText());
            }
        }
    }

    @Test
    void rejectsUnsupportedHtmlContainerWithoutChangingTheParagraph() throws Exception {
        try (XWPFDocument doc = new XWPFDocument()) {
            var footnote = doc.createFootnote();
            XWPFParagraph paragraph = footnote.createParagraph();
            paragraph.createRun().setText("keep");
            int runsBefore = paragraph.getRuns().size();

            var thrown = invokeHtmlReplacement(new DocxDocumentCreator(""), paragraph, null);
            assertInstanceOf(IllegalArgumentException.class, thrown.getCause());
            assertEquals("keep", paragraph.getText());
            assertEquals(runsBefore, paragraph.getRuns().size());
            assertEquals(0, footnote.getCTFtnEdn().getAltChunkList().size());
        }
    }

    @Test
    void keepsParagraphContentWhenHtmlRelationshipCreationFails() throws Exception {
        try (XWPFDocument doc = new XWPFDocument()) {
            XWPFParagraph paragraph = doc.createParagraph();
            paragraph.createRun().setText("keep");
            int runsBefore = paragraph.getRuns().size();

            // A null replacement forces a failure while resolving the relationship,
            // after the chunk was inserted and before the runs are removed. This
            // verifies content preservation for failures before relation creation;
            // rollback after relation creation is not asserted here.
            var thrown = invokeHtmlReplacement(new DocxDocumentCreator(""), paragraph, null);

            assertNotNull(thrown.getCause());
            assertEquals("keep", paragraph.getText());
            assertEquals(runsBefore, paragraph.getRuns().size());
            assertEquals(0, doc.getDocument().getBody().getAltChunkList().size());
        }
    }

    @Test
    void rejectsFormWithoutTemplateAndMissingTemplateFile() throws Exception {
        assertThrows(RuntimeException.class, () -> fill(new DocumentForm() {}));

        PathForm missingForm = new PathForm("missing.docx");
        missingForm.name = "never used";
        assertThrows(FileNotFoundException.class,
                () -> fill(missingForm, temporaryDirectory.toString()));
    }

    @Test
    void writesAndReadsTheSameDocumentThroughBothOutputMethods() throws Exception {
        byte[] template = template(doc -> bookmark(doc.createParagraph(), "name", 1));
        SimpleForm form = new SimpleForm(template);
        form.name = "Round trip";

        byte[] fromByteArray;
        byte[] fromStream;
        try (DocxDocumentCreator creator = new DocxDocumentCreator("")) {
            creator.fill(form);
            fromByteArray = creator.toByteArray();
            try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                creator.write(output);
                fromStream = output.toByteArray();
            }
        }

        try (XWPFDocument fromArray = read(fromByteArray);
             XWPFDocument fromOutput = read(fromStream)) {
            assertEquals("Round trip", fromArray.getParagraphs().get(0).getText());
            assertEquals("Round trip", fromOutput.getParagraphs().get(0).getText());
        }
    }

    @Test
    void preservesTemplatePictures() throws Exception {
        byte[] pixel = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAusB9Wl2n0sAAAAASUVORK5CYII=");
        byte[] template = template(doc -> {
            XWPFParagraph paragraph = doc.createParagraph();
            try (InputStream image = new ByteArrayInputStream(pixel)) {
                paragraph.createRun().addPicture(image, Document.PICTURE_TYPE_PNG, "pixel.png", 1, 1);
            }
            bookmark(doc.createParagraph(), "name", 1);
        });
        SimpleForm form = new SimpleForm(template);
        form.name = "With picture";

        byte[] result = fill(form);

        try (XWPFDocument doc = read(result)) {
            assertEquals(1, doc.getAllPictures().size());
            assertArrayEquals(pixel, doc.getAllPictures().get(0).getData());
        }
    }

    private static InvocationTargetException invokeHtmlReplacement(
            DocxDocumentCreator creator, XWPFParagraph paragraph, BookmarkHtmlValue replacement) throws Exception {
        var method = DocxDocumentCreator.class.getDeclaredMethod(
                "setParagraphText", XWPFParagraph.class, BookmarkHtmlValue.class);
        method.setAccessible(true);
        return assertThrows(InvocationTargetException.class,
                () -> method.invoke(creator, paragraph, replacement));
    }

    private static byte[] fill(DocumentForm form) throws Exception {
        return fill(form, "");
    }

    private static byte[] fill(DocumentForm form, String root) throws Exception {
        try (DocxDocumentCreator creator = new DocxDocumentCreator(root)) {
            creator.fill(form);
            return creator.toByteArray();
        }
    }

    private byte[] fillInSubprocess(String scenario) throws Exception {
        Path output = temporaryDirectory.resolve("probe-" + scenario + ".docx");
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classPath = System.getProperty(
                "surefire.test.class.path", System.getProperty("java.class.path"));
        Process process = new ProcessBuilder(
                java, "-cp", classPath, DocxHtmlProbe.class.getName(), scenario, output.toString())
                .redirectErrorStream(true)
                .start();
        boolean finished = process.waitFor(20, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
            throw new AssertionError("Docx HTML probe did not finish: " + scenario);
        }
        String log = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, process.exitValue(), scenario + " failed:\n" + log);
        return Files.readAllBytes(output);
    }

    private static XWPFDocument read(byte[] bytes) throws Exception {
        return new XWPFDocument(new ByteArrayInputStream(bytes));
    }

    private static void assertHtmlChunk(POIXMLDocumentPart owner, CTAltChunk chunk, String expectedHtml)
            throws Exception {
        var related = owner.getRelationById(chunk.getId());
        assertNotNull(related, "altChunk must resolve to a package relationship");
        PackagePart part = related.getPackagePart();
        assertTrue(part.getPartName().getName().matches("/word/htmlDoc\\d+\\.xhtml"),
                "unexpected XHTML part: " + part.getPartName());
        try (InputStream input = part.getInputStream()) {
            assertTrue(new String(input.readAllBytes(), StandardCharsets.UTF_8).contains(expectedHtml));
        }
    }

    private byte[] template(TemplateBuilder builder) throws Exception {
        try (XWPFDocument doc = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            doc.createStyles();
            builder.build(doc);
            doc.write(output);
            return output.toByteArray();
        }
    }

    private static void bookmark(XWPFParagraph paragraph, String name, long id) {
        CTBookmark start = paragraph.getCTP().addNewBookmarkStart();
        start.setName(name);
        start.setId(BigInteger.valueOf(id));
        textRun(paragraph, PLACEHOLDER);
        paragraph.getCTP().addNewBookmarkEnd().setId(BigInteger.valueOf(id));
    }

    private static XWPFParagraph cellParagraph(XWPFTableCell cell) {
        return cell.getParagraphs().isEmpty() ? cell.addParagraph() : cell.getParagraphs().get(0);
    }

    private static void textRun(XWPFParagraph paragraph, String text) {
        XWPFRun run = paragraph.createRun();
        run.setFontFamily("Calibri");
        run.setText(text);
    }

    private static void styledRun(XWPFParagraph paragraph, String text, String font, int size) {
        XWPFRun run = paragraph.createRun();
        run.setFontFamily(font);
        run.setFontSize(size);
        run.setText(text);
    }

    @FunctionalInterface
    private interface TemplateBuilder {
        void build(XWPFDocument document) throws Exception;
    }

    private static class SimpleForm implements DocumentForm {
        private final byte[] template;
        @Bookmark(value = "name")
        public String name;
        @Bookmark(value = "first")
        public String first;
        @Bookmark(value = "second")
        public String second;
        @Bookmark(value = "text")
        public String text;
        @Bookmark(value = "body_table")
        public String bodyTable;
        @Bookmark(value = "header_text")
        public String headerText;
        @Bookmark(value = "header_table")
        public String headerTable;
        @Bookmark(value = "footer_text")
        public String footerText;
        @Bookmark(value = "footer_table")
        public String footerTable;
        @Bookmark(value = "nullValue")
        public String nullValue;
        @Bookmark(value = "emptyValue")
        public String emptyValue;
        @Bookmark(value = "cellFirst")
        public String cellFirst;
        @Bookmark(value = "cellSecond")
        public String cellSecond;

        SimpleForm(byte[] template) {
            this.template = template;
        }

        @Override
        public byte[] getByteArray() {
            return template;
        }
    }

    private static class BaseForm implements DocumentForm {
        private final byte[] template;
        @Bookmark(value = "base")
        public String base;

        BaseForm(byte[] template) {
            this.template = template;
        }

        @Override
        public byte[] getByteArray() {
            return template;
        }
    }

    private static class RepeatableForm extends BaseForm {
        @Bookmarks({@Bookmark("first"), @Bookmark("second")})
        public String both;

        RepeatableForm(byte[] template) {
            super(template);
        }
    }

    private static class RichForm implements DocumentForm {
        private final byte[] template;
        @Bookmark(value = "rich")
        public RichValue rich = new RichValue();

        RichForm(byte[] template) {
            this.template = template;
        }

        @Override
        public byte[] getByteArray() {
            return template;
        }
    }

    public static class RichValue implements ProvidesBookmarkValue {
        @Override
        public BookmarkValue bookmarkValue() {
            BookmarkValue result = new BookmarkValue();
            result.addParagraph().addPart("rich value");
            return result;
        }
    }

    private static class PathForm implements DocumentForm {
        private final String path;
        @Bookmark(value = "name")
        public String name;

        PathForm(String path) {
            this.path = path;
        }

        @Override
        public String getTemplatePath() {
            return path;
        }
    }

    private static class HyperlinkForm implements DocumentForm {
        private final byte[] template;
        @Bookmark(value = "link", valueProvider = HyperlinkProvider.class)
        public String link = "unused";

        HyperlinkForm(byte[] template) {
            this.template = template;
        }

        @Override
        public byte[] getByteArray() {
            return template;
        }
    }

    public static class HyperlinkProvider implements BookmarkValueProvider {
        @Override
        public BookmarkValue bookmarkValue(Object value, String text) {
            BookmarkValue result = new BookmarkValue();
            result.addParagraph().addHyperlinkPart("https://example.test/path", "Open");
            return result;
        }
    }
}
