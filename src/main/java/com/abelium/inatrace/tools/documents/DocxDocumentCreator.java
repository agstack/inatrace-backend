package com.abelium.inatrace.tools.documents;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.poi.xwpf.usermodel.IBody;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.ISDTContents;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFFooter;
import org.apache.poi.xwpf.usermodel.XWPFHeader;
import org.apache.poi.xwpf.usermodel.XWPFHeaderFooter;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFSDT;
import org.apache.poi.xwpf.usermodel.XWPFSDTContent;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTAltChunk;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBookmark;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTP;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import com.abelium.inatrace.tools.documents.BookmarkValue.Paragraph;
import com.abelium.inatrace.tools.documents.BookmarkValue.Paragraph.Part;


public class DocxDocumentCreator implements Closeable {
    
    private String root;
    private XWPFDocument doc;
    
    public DocxDocumentCreator(String root) {
        this.root = root;
    }
    
    public XWPFDocument fill(DocumentForm form) throws FileNotFoundException, IOException {
        try (InputStream stream = form.getInputStream(root)) {
            doc = new XWPFDocument(stream);
            BookmarkMapGenerator generator = new BookmarkMapGenerator().addFromObject(doc, form);
            replaceBookmarks(doc, generator.get(), generator.getHtml());
        }
        return doc;
    }
    
    public void write(OutputStream stream) throws IOException {
        doc.write(stream);
    }
    
    public byte[] toByteArray() throws IOException {
        try (ByteArrayOutputStream stream = new ByteArrayOutputStream()) {
            write(stream);
            return stream.toByteArray();
        }
    }
    
    private void replaceBookmarks(XWPFDocument doc, Map<String, BookmarkValue> bookmarkMap, Map<String, BookmarkHtmlValue> htmlBookmarkMap) {
    	for (XWPFTable table : getDocumentTables(doc)) {
    		replaceBookmarksInTable(table, bookmarkMap, htmlBookmarkMap);
    	}
    	
    	for (XWPFParagraph paragraph : getDocumentParagraphs(doc)) {
    	    replaceBookmarksInParagraph(paragraph, bookmarkMap, htmlBookmarkMap);
    	}
    }
    
    @SuppressWarnings("unchecked")
    private List<XWPFTable> getDocumentTables(XWPFDocument doc) {
        List<XWPFTable> tables = new ArrayList<>();
        
        tables.addAll(doc.getTables());
        
        for (XWPFHeader header : doc.getHeaderList()) {
            tables.addAll(header.getTables());
            
            for (IBodyElement element : header.getBodyElements()) {
                if (element instanceof XWPFSDT) {
                    XWPFSDT xwpfsdt = (XWPFSDT)element;
                    if (xwpfsdt.getContent() instanceof XWPFSDTContent) {
                        XWPFSDTContent content = (XWPFSDTContent)xwpfsdt.getContent();
                        try {
                            Field field = content.getClass().getDeclaredField("bodyElements");
                            field.setAccessible(true);
                            for (ISDTContents c : (List<ISDTContents>)field.get(content)) {
                                if (c instanceof XWPFTable) {
                                    tables.add((XWPFTable)c);
                                }
                            }
                        } catch (Exception e) {
                        }
                    }
                }
            }
        }
        
        for (XWPFFooter footer : doc.getFooterList()) {
            tables.addAll(footer.getTables());
            
            for (IBodyElement element : footer.getBodyElements()) {
                if (element instanceof XWPFSDT) {
                    XWPFSDT xwpfsdt = (XWPFSDT)element;
                    if (xwpfsdt.getContent() instanceof XWPFSDTContent) {
                        XWPFSDTContent content = (XWPFSDTContent)xwpfsdt.getContent();
                        try {
                            Field field = content.getClass().getDeclaredField("bodyElements");
                            field.setAccessible(true);
                            for (ISDTContents c : (List<ISDTContents>)field.get(content)) {
                                if (c instanceof XWPFTable) {
                                    tables.add((XWPFTable)c);
                                }
                            }
                        } catch (Exception e) {
                        }
                    }
                }
            }
        }
        
        return tables;
    }
    
    @SuppressWarnings("unchecked")
    private List<XWPFParagraph> getDocumentParagraphs(XWPFDocument doc) {
        List<XWPFParagraph> paragraphs = new ArrayList<>();
        
        paragraphs.addAll(doc.getParagraphs());
        
        for (XWPFHeader header : doc.getHeaderList()) {
            paragraphs.addAll(header.getParagraphs());
            
            for (IBodyElement element : header.getBodyElements()) {
                if (element instanceof XWPFSDT) {
                    XWPFSDT xwpfsdt = (XWPFSDT)element;
                    if (xwpfsdt.getContent() instanceof XWPFSDTContent) {
                        XWPFSDTContent content = (XWPFSDTContent)xwpfsdt.getContent();
                        try {
                            Field field = content.getClass().getDeclaredField("bodyElements");
                            field.setAccessible(true);
                            for (ISDTContents c : (List<ISDTContents>)field.get(content)) {
                                if (c instanceof XWPFParagraph) {
                                    paragraphs.add((XWPFParagraph)c);
                                }
                            }
                        } catch (Exception e) {
                        }
                    }
                }
            }
        }
        
        for (XWPFFooter footer : doc.getFooterList()) {
            paragraphs.addAll(footer.getParagraphs());
            
            for (IBodyElement element : footer.getBodyElements()) {
                if (element instanceof XWPFSDT) {
                    XWPFSDT xwpfsdt = (XWPFSDT)element;
                    if (xwpfsdt.getContent() instanceof XWPFSDTContent) {
                        XWPFSDTContent content = (XWPFSDTContent)xwpfsdt.getContent();
                        try {
                            Field field = content.getClass().getDeclaredField("bodyElements");
                            field.setAccessible(true);
                            for (ISDTContents c : (List<ISDTContents>)field.get(content)) {
                                if (c instanceof XWPFParagraph) {
                                    paragraphs.add((XWPFParagraph)c);
                                }
                            }
                        } catch (Exception e) {
                        }
                    }
                }
            }
        }
        
        return paragraphs;
    }
    
    private void replaceBookmarksInParagraph(XWPFParagraph p, Map<String, BookmarkValue> bookmarkMap,
			Map<String, BookmarkHtmlValue> htmlBookmarkMap) {
    	
        Set<CTBookmark> bookmarks = new HashSet<>();
    	for (CTBookmark bookmark : p.getCTP().getBookmarkStartList()) {
			if (bookmarkMap.containsKey(bookmark.getName())) {
				BookmarkValue replacement = bookmarkMap.get(bookmark.getName());
				setParagraphText(p, replacement, bookmark);
				bookmarks.add(bookmark);
			}
			if (htmlBookmarkMap.containsKey(bookmark.getName())) {
				BookmarkHtmlValue replacement = htmlBookmarkMap.get(bookmark.getName());
				setParagraphText(p, replacement);
				// bookmarks.add(bookmark); // is this needed?
			}
    	}
    	for (CTBookmark bookmark : bookmarks) {
    	    p.getCTP().getDomNode().removeChild(bookmark.getDomNode());
    	}
	}

	private void setParagraphText(XWPFParagraph p, BookmarkValue replacement, CTBookmark bookmark) {
	    if (!hasText(replacement)) {
	        // A null or empty value must not leave the template placeholder behind:
	        // the bookmark marker is removed right after, so the document would keep
	        // text that looks unfilled and could no longer be traced back to a
	        // bookmark. Table cells already replace the whole cell content, so this
	        // keeps paragraphs consistent with them.
	        removePlaceholder(p, bookmark);
	        return;
	    }
	    // The template run carries the font the value must use, and removing the
	    // placeholder removes that run: read it before clearing the paragraph.
	    String templateFontFamily = firstFontFamily(p);
	    int templateFontSize = firstFontSize(p);
	    removePlaceholder(p, bookmark);
	    boolean firstLine = true;
	    for (Paragraph par : replacement.getParagraphs()) {
	        if (!firstLine) {
	            insertLineBreak(p, bookmark);
	        }
	        firstLine = false;
	        for (Part part : par.getParts()) {
	            XWPFRun run = part.createRun(p);
	            if (part.getFontFamily() == null && templateFontFamily != null) {
	                run.setFontFamily(templateFontFamily);
	            }
	            if (templateFontSize > 0) {
	                run.setFontSize(templateFontSize);
	            }
	            insertAtBookmark(p, bookmark, run);
	        }
	    }
	}

	/**
	 * Inserts the replacement of a part before the bookmark end. A hyperlink part
	 * creates its run inside a w:hyperlink that is appended to the end of the
	 * paragraph; moving the run alone would leave the element empty and the text
	 * unclickable (#245), so the element that owns it moves instead.
	 */
	private void insertAtBookmark(XWPFParagraph p, CTBookmark bookmark, XWPFRun run) {
	    Node insertion = run.getCTR().getDomNode();
	    Node owner = insertion.getParentNode();
	    if (owner != null && "hyperlink".equals(owner.getLocalName())) {
	        insertion = owner;
	    }
	    // Anchor on the bookmark end, not on the first sibling: the replacements and
	    // the line breaks already inserted sit between the bookmark start and it, and
	    // anchoring on the first sibling would reverse their order.
	    p.getCTP().getDomNode().insertBefore(insertion, bookmarkEnd(bookmark));
	}

	/**
	 * The bookmark end node that closes this bookmark, or {@code null} when the
	 * template has none: the caller then appends, which keeps the text in the
	 * paragraph.
	 */
	private Node bookmarkEnd(CTBookmark bookmark) {
	    Node node = bookmark.getDomNode().getNextSibling();
	    while (node != null && !node.getNodeName().contains("bookmarkEnd")) {
	        node = node.getNextSibling();
	    }
	    return node;
	}

	/**
	 * Keeps a multi-line value inside the paragraph: the lines stay together and the
	 * template keeps its shape, instead of the value turning into new paragraphs
	 * (#246).
	 */
	private void insertLineBreak(XWPFParagraph p, CTBookmark bookmark) {
	    XWPFRun lineBreak = p.createRun();
	    lineBreak.addBreak();
	    insertAtBookmark(p, bookmark, lineBreak);
	}

	/**
	 * The font family of the template run the bookmark sits in, or {@code null} when
	 * no run carries one.
	 */
	private String firstFontFamily(XWPFParagraph p) {
	    try {
	        for (XWPFRun r : p.getRuns()) {
	            if (r.getFontFamily() != null) {
	                return r.getFontFamily();
	            }
	        }
	    } catch (Exception e) {
	        // A run whose font cannot be read is skipped, as before.
	    }
	    return null;
	}

	/**
	 * The font size of the template run the bookmark sits in, or {@code -1} when no
	 * run carries one.
	 */
	private int firstFontSize(XWPFParagraph p) {
	    try {
	        for (XWPFRun r : p.getRuns()) {
	            if (r.getFontSize() > 0) {
	                return r.getFontSize();
	            }
	        }
	    } catch (Exception e) {
	        // Same as above.
	    }
	    return -1;
	}

	/**
	 * Whether the value carries any text to insert. A value built from an empty
	 * string has no parts at all, and {@code null} is passed by providers that have
	 * nothing to offer for the bookmark.
	 */
	private boolean hasText(BookmarkValue value) {
	    if (value == null) {
	        return false;
	    }
	    for (Paragraph par : value.getParagraphs()) {
	        for (Part part : par.getParts()) {
	            if (part.getValue() != null && !part.getValue().isEmpty()) {
	                return true;
	            }
	        }
	    }
	    return false;
	}

	/**
	 * Removes the template content between the bookmark start and its bookmark end,
	 * which is the placeholder run the replacement takes the place of. The marker
	 * itself is removed by the caller.
	 */
	private void removePlaceholder(XWPFParagraph p, CTBookmark bookmark) {
	    Node nextNode = bookmark.getDomNode().getNextSibling();
	    while (nextNode != null && !nextNode.getNodeName().contains("bookmarkEnd")) {
	        Node node = nextNode.getNextSibling();
	        p.getCTP().getDomNode().removeChild(nextNode);
	        nextNode = node;
	    }
	}

	private void setParagraphText(XWPFParagraph paragraph, BookmarkHtmlValue replacement) {
        CTAltChunk chunk = newAltChunk(paragraph);
        // Capture the DOM node before moving it: moving it through the DOM can
        // disconnect the XmlBeans wrapper, so the wrapper must not be used after
        // insertion.
        Node chunkNode = chunk.getDomNode();
        try {
            // Insert first and remove the placeholder only after every operation
            // that can fail. This keeps the paragraph intact if the template shape
            // is rejected or insertion fails.
            insertAfterParagraph(paragraph, chunkNode);
            String relationId = htmlRelationshipId(paragraph, replacement);
            setAltChunkId(chunkNode, relationId);
            removeRuns(paragraph);
        } catch (RuntimeException e) {
            removeNode(chunkNode);
            throw e;
        }
	}

    private String htmlRelationshipId(XWPFParagraph paragraph, BookmarkHtmlValue replacement) {
        var relation = paragraph.getPart().addRelation(null, new BookmarkHtmlRelation(), replacement);
        return relation.getRelationship().getId();
    }

    private void setAltChunkId(Node chunkNode, String relationId) {
        ((Element) chunkNode).setAttributeNS(
                "http://schemas.openxmlformats.org/officeDocument/2006/relationships",
                "r:id", relationId);
    }

    private void removeRuns(XWPFParagraph paragraph) {
        int n = paragraph.getRuns().size();
        for (int i = 0; i < n; i++) {
            paragraph.removeRun(0);
        }
    }

    private void removeOtherParagraphs(XWPFTableCell cell, XWPFParagraph keep) {
        var paragraphs = cell.getParagraphs();
        for (int i = paragraphs.size() - 1; i >= 0; i--) {
            if (paragraphs.get(i) != keep) {
                cell.removeParagraph(i);
            }
        }
    }

    /**
     * Creates an altChunk in the block container that owns the paragraph. The
     * previous cursor implementation searched for the next START token, which
     * does not exist at the end of a body/header/footer/cell and belongs to the
     * table structure in a cell.
     */
    private CTAltChunk newAltChunk(XWPFParagraph paragraph) {
        IBody body = paragraph.getBody();
        return switch (body.getPartType()) {
            case DOCUMENT -> ((XWPFDocument) body).getDocument().getBody().addNewAltChunk();
            case HEADER, FOOTER -> ((XWPFHeaderFooter) body)._getHdrFtr().addNewAltChunk();
            case TABLECELL -> ((XWPFTableCell) body).getCTTc().addNewAltChunk();
            default -> throw new IllegalArgumentException(
                    "HTML bookmark replacement is not supported for body type " + body.getPartType());
        };
    }

    /**
     * Moves the chunk next to the paragraph, before the next block (for example a
     * following paragraph, table or sectPr). Existing adjacent chunks stay first so
     * multiple HTML bookmarks keep their order.
     */
    private void insertAfterParagraph(XWPFParagraph paragraph, Node chunkNode) {
        Node paragraphNode = paragraph.getCTP().getDomNode();
        Node parent = paragraphNode.getParentNode();
        Node insertionPoint = paragraphNode.getNextSibling();
        while (insertionPoint != null && "altChunk".equals(insertionPoint.getLocalName())) {
            insertionPoint = insertionPoint.getNextSibling();
        }
        parent.insertBefore(chunkNode, insertionPoint);
    }

    private void removeNode(Node node) {
        if (node.getParentNode() != null) {
            node.getParentNode().removeChild(node);
        }
    }

	private void replaceBookmarksInTable(XWPFTable tbl, Map<String, BookmarkValue> bookmarkMap, Map<String, BookmarkHtmlValue> htmlBookmarkMap) {
        // Replace in a table
        for (XWPFTableRow row : tbl.getRows()) {
            for (XWPFTableCell cell : row.getTableCells()) {
                replaceBookmarksCell(cell, bookmarkMap, htmlBookmarkMap);
            }
        }
    }
    
    private void replaceBookmarksCell(XWPFTableCell cell, Map<String, BookmarkValue> bookmarkMap, Map<String, BookmarkHtmlValue> htmlBookmarkMap) {
        for (XWPFParagraph par : cell.getParagraphs()) {
            CTP ctp = par.getCTP();
            for (CTBookmark bookmark : ctp.getBookmarkStartList()) {
                if (bookmarkMap.containsKey(bookmark.getName())) {
                    BookmarkValue replacement = bookmarkMap.get(bookmark.getName());
                    setCellText(cell, replacement);
                    return;
                }
                if (htmlBookmarkMap.containsKey(bookmark.getName())) {
                    setParagraphText(par, htmlBookmarkMap.get(bookmark.getName()));
                    removeOtherParagraphs(cell, par);
                    return;
                }
            }
        }
    }

    private void setCellText(XWPFTableCell cell, BookmarkValue value) {
        int nPars = cell.getParagraphs().size();
        ParagraphAlignment para = nPars == 0 ? null : cell.getParagraphs().get(0).getAlignment();
        for (int ri = 0; ri < nPars; ri++) {
            cell.removeParagraph(0);
        }
        
        if (value != null) {
            for (BookmarkValue.Paragraph p : value.getParagraphs()) {
                XWPFParagraph par = cell.addParagraph();
                if (para != null) {
                    par.setAlignment(para);                    
                }
                
                for (BookmarkValue.Paragraph.Part text : p.getParts()) {
                    if (text.getValue() != null) {
                        XWPFRun run = text.createRun(par);
                        par.addRun(run);
                    }
                }
            }
        }
    }

    @Override
    public void close() throws IOException {
        if (doc != null) {
            doc.close();
        }
    }
}
