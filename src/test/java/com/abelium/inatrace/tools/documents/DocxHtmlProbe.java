package com.abelium.inatrace.tools.documents;

import org.apache.poi.wp.usermodel.HeaderFooterType;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFFooter;
import org.apache.poi.xwpf.usermodel.XWPFHeader;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBookmark;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Test-only subprocess entry point for HTML bookmark scenarios. It is not a
 * JUnit test; {@code DocxDocumentCreatorTest} launches it with a hard timeout so
 * a regression in the old cursor loop cannot hang the test JVM.
 */
public final class DocxHtmlProbe {

    private static final Map<String, Scenario> SCENARIOS = Map.of(
            "supported-following", new Scenario("<p><b>first</b></p>", "<p><i>second</i></p>",
                    DocxHtmlProbe::supportedFollowing),
            "body-no-section", new Scenario("<p>body only</p>", null,
                    DocxHtmlProbe::bodyWithoutSection),
            "body-section", new Scenario("<p>before section</p>", null,
                    DocxHtmlProbe::bodyWithSection),
            "header-footer", new Scenario("<p>header html</p>", "<p>footer html</p>",
                    DocxHtmlProbe::headerAndFooter),
            "header-footer-table", new Scenario("<p>header table html</p>", "<p>footer table html</p>",
                    DocxHtmlProbe::headerFooterTables),
            "table-single", new Scenario("<p>single cell</p>", null,
                    DocxHtmlProbe::singleCellTable),
            "table-following", new Scenario("<p>first cell</p>", null,
                    DocxHtmlProbe::tableWithFollowingCell),
            "multiple-inline", new Scenario("<p>first html</p>", "<p>second html</p>",
                    DocxHtmlProbe::multipleInline));

    private DocxHtmlProbe() {
    }

    public static void main(String[] args) throws Exception {
        String scenarioName = args[0];
        Path output = Path.of(args[1]);
        Scenario scenario = SCENARIOS.get(scenarioName);
        if (scenario == null) {
            throw new IllegalArgumentException("Unknown scenario: " + scenarioName);
        }

        XWPFDocument document = new XWPFDocument();
        document.createStyles();
        byte[] template = scenario.build(document);
        document.close();

        ProbeForm form = new ProbeForm(template);
        form.htmlOne = scenario.htmlOne;
        form.htmlTwo = scenario.htmlTwo;
        byte[] result;
        try (DocxDocumentCreator creator = new DocxDocumentCreator("")) {
            creator.fill(form);
            result = creator.toByteArray();
        }
        Files.write(output, result);
    }

    private static byte[] supportedFollowing(XWPFDocument document) throws Exception {
        bookmark(document.createParagraph(), "htmlOne", 1);
        bookmark(document.createParagraph(), "htmlTwo", 2);
        document.createParagraph().createRun().setText("end");
        return write(document);
    }

    private static byte[] bodyWithoutSection(XWPFDocument document) throws Exception {
        bookmark(document.createParagraph(), "htmlOne", 1);
        return write(document);
    }

    private static byte[] bodyWithSection(XWPFDocument document) throws Exception {
        bookmark(document.createParagraph(), "htmlOne", 1);
        document.getDocument().getBody().addNewSectPr();
        return write(document);
    }

    private static byte[] headerAndFooter(XWPFDocument document) throws Exception {
        bookmark(document.createHeader(HeaderFooterType.DEFAULT).createParagraph(), "htmlOne", 1);
        bookmark(document.createFooter(HeaderFooterType.DEFAULT).createParagraph(), "htmlTwo", 2);
        return write(document);
    }

    private static byte[] headerFooterTables(XWPFDocument document) throws Exception {
        XWPFHeader header = document.createHeader(HeaderFooterType.DEFAULT);
        XWPFTable headerTable = header.createTable(1, 1);
        bookmark(cellParagraph(headerTable.getRow(0).getCell(0)), "htmlOne", 1);

        XWPFFooter footer = document.createFooter(HeaderFooterType.DEFAULT);
        XWPFTable footerTable = footer.createTable(1, 1);
        bookmark(cellParagraph(footerTable.getRow(0).getCell(0)), "htmlTwo", 2);
        return write(document);
    }

    private static byte[] singleCellTable(XWPFDocument document) throws Exception {
        XWPFTable table = document.createTable(1, 1);
        bookmark(cellParagraph(table.getRow(0).getCell(0)), "htmlOne", 1);
        return write(document);
    }

    private static byte[] tableWithFollowingCell(XWPFDocument document) throws Exception {
        XWPFTable table = document.createTable(1, 2);
        bookmark(cellParagraph(table.getRow(0).getCell(0)), "htmlOne", 1);
        table.getRow(0).getCell(1).getParagraphs().get(0).createRun().setText("next cell");
        return write(document);
    }

    private static byte[] multipleInline(XWPFDocument document) throws Exception {
        XWPFParagraph paragraph = document.createParagraph();
        bookmark(paragraph, "htmlOne", 1);
        bookmark(paragraph, "htmlTwo", 2);
        return write(document);
    }

    private static byte[] write(XWPFDocument document) throws Exception {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.write(output);
            return output.toByteArray();
        }
    }

    private static XWPFParagraph cellParagraph(XWPFTableCell cell) {
        return cell.getParagraphs().isEmpty() ? cell.addParagraph() : cell.getParagraphs().get(0);
    }

    private static void bookmark(XWPFParagraph paragraph, String name, long id) {
        CTBookmark start = paragraph.getCTP().addNewBookmarkStart();
        start.setName(name);
        start.setId(BigInteger.valueOf(id));
        paragraph.createRun().setText("PLACEHOLDER");
        paragraph.getCTP().addNewBookmarkEnd().setId(BigInteger.valueOf(id));
    }

    @FunctionalInterface
    private interface Builder {
        byte[] build(XWPFDocument document) throws Exception;
    }

    private static final class Scenario {
        private final String htmlOne;
        private final String htmlTwo;
        private final Builder builder;

        private Scenario(String htmlOne, String htmlTwo, Builder builder) {
            this.htmlOne = htmlOne;
            this.htmlTwo = htmlTwo;
            this.builder = builder;
        }

        private byte[] build(XWPFDocument document) throws Exception {
            return builder.build(document);
        }
    }

    private static class ProbeForm implements DocumentForm {
        private final byte[] template;
        @Bookmark(value = "htmlOne", isHtml = true)
        public String htmlOne;
        @Bookmark(value = "htmlTwo", isHtml = true)
        public String htmlTwo;

        ProbeForm(byte[] template) {
            this.template = template;
        }

        @Override
        public byte[] getByteArray() {
            return template;
        }
    }
}
