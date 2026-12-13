# Docx bookmark replacement edge cases

## Context

Issue #226 recorded edge cases exposed by the `DocxDocumentCreatorTest` added for
#225. The creator fills `.docx` templates by replacing `@Bookmark` values in
paragraphs, tables, headers and footers, and also supports hyperlink parts and
HTML through `altChunk`.

The findings are now separate issues: the HTML/`altChunk` hang was fixed in #230,
the null and empty behaviour in #247, the hyperlink in #245, the multi-line value
in #246, and #248 remains open.

The tests use synthetic templates. The deployment templates are not in the
repository, so this investigation does not establish which of these paths
production templates actually use.

## Method

The behavior was reproduced with synthetic Apache POI templates and
`DocxDocumentCreator.fill`. Scenarios that could hang were run in a separate
process bounded by an operating-system timeout, so a non-returning cursor loop
could not block the rest of the investigation. No production template, customer
data or external document directory was used.

## Findings

### 1. HTML `altChunk` insertion can hang or fail

Fixed in #230: the cursor loop described below was replaced by typed insertion
into the owning body, header/footer or table cell, and the table-cell path no
longer fails. The description stays as the record of what was observed.

`DocxDocumentCreator.setParagraphText(XWPFParagraph, BookmarkHtmlValue)` creates
an `XmlCursor` at the paragraph, moves to its end and loops until it finds a
`START` token. The code assumes that a following paragraph or `sectPr` always
exists.

Observed results:

| Template shape | Result |
|---|---|
| HTML bookmark in the last body paragraph, no `sectPr` | The call did not return; the bounded process was killed by its timeout. |
| HTML bookmark in the last body paragraph, with `sectPr` | Returned. |
| HTML bookmark followed by another body paragraph | Returned. |
| HTML bookmark in the last header paragraph, no following element | Did not return. |
| HTML bookmark in a header paragraph followed by another paragraph | Returned. |
| HTML bookmark in the last footer paragraph | Did not return. |
| HTML bookmark in a 1x1 table cell | Did not return. |
| HTML bookmark in the first cell of a 1x2 table | Threw `ClassCastException`: `XmlAnyTypeImpl cannot be cast to CTAltChunk`. |

The table result shows a second problem beyond the loop: when the next `START`
token belongs to the table structure, the cursor can create an object outside
the `altChunk` schema and the cast fails.

A minimal reproduction is a document whose only body element is a paragraph with
an `isHtml` bookmark and its placeholder. A `DocumentForm` field annotated with
`@Bookmark(value = "...", isHtml = true)` then calls `fill` and does not return.
Adding a `sectPr` after the paragraph, or another paragraph, makes the same call
return. The header, footer and table cases above use the same mechanism with a
different XML parent.

### Controlled reproduction details

The probe was a temporary JUnit class, `DocxHtmlHangProbeTest`, kept outside the
committed test suite. It built each template with Apache POI, called
`DocxDocumentCreator.fill` and wrote the result. Each scenario ran in its own
Maven process so a non-returning loop could be killed:

```bash
timeout -k 5s 30s mvn -q -DargLine=-Dapi.version=1.43 \
  -Dtest=DocxHtmlHangProbeTest#<method> test
```

An exit code of `124` meant the process did not finish before the timeout; `0`
meant it returned; `1` reported a test failure such as the `ClassCastException`.
The environment was OpenJDK 25.0.5.1, Maven 3.9.9, Apache POI 5.5.1 and Linux.

The core template shape was:

```java
XWPFDocument doc = new XWPFDocument();
XWPFParagraph paragraph = doc.createParagraph();
CTBookmark start = paragraph.getCTP().addNewBookmarkStart();
start.setName("html");
start.setId(BigInteger.ONE);
paragraph.createRun().setText("PLACEHOLDER");
paragraph.getCTP().addNewBookmarkEnd().setId(BigInteger.ONE);
// Optional: add another paragraph or a sectPr after this one.
byte[] template = write(doc);

DocumentForm form = new DocumentForm() {
    @Override public byte[] getByteArray() { return template; }
    @Bookmark(value = "html", isHtml = true)
    public String html = "<p>probe</p>";
};

try (DocxDocumentCreator creator = new DocxDocumentCreator("")) {
    creator.fill(form); // did not return for the last-paragraph/no-sectPr case
    creator.toByteArray();
}
```

**Impact:** a document-generation request can block a request thread instead of
failing or completing. `ProductDocumentService` supplies two plain-text
bookmarks and does not construct `isHtml` values. Deployment templates and the
actual label/product data were not inspected, so production exposure is unknown.

**Intended contract:** insertion must not depend on an incidental following
`START` token. It should either insert the `altChunk` at a valid body-level
position or reject a template shape it cannot support with a controlled error.
It must not hang.

### 2. Hyperlink text is not clickable

A `BookmarkValue` containing a hyperlink part produces the expected text and a
package relationship, but the text run is inserted outside the `w:hyperlink`
element. The generated XML contains a plain run followed by an empty
`<w:hyperlink r:id="..."/>`, so the link text is not clickable.

**Decision (#245): a hyperlink part is a real hyperlink.** The replacement moves
the `w:hyperlink` element, which keeps the run inside it and the text clickable.
Covered by
`DocxDocumentCreatorTest#createsAClickableHyperlinkInsideTheHyperlinkElement`.

### 3. Multi-line values keep only the last line

`BookmarkValue.fromString` splits text on line breaks and creates multiple
paragraph parts. `setParagraphText` inserts each part before the same
`bookmarkEnd`; inserting the next part removes the previous run, so only the last
line remains. The tests confirm that the first line is lost.

**Decision (#246): the lines stay in the paragraph, separated by a line break.**
Turning them into new paragraphs would reflow the template, so the replacement
inserts a `w:br` between the lines instead. Covered by
`DocxDocumentCreatorTest#keepsBothLinesOfAMultiLineValueSeparatedByABreak`.

### 4. Null and empty values leave the placeholder

When a bookmark maps to `null` or an empty value, the bookmark marker is removed
but the template placeholder run remains. The document then contains a
placeholder that looks like unfilled content.

**Decision (#247): no text means no placeholder.** The placeholder run is removed
together with the bookmark marker, which is what a table cell already did. An
unmatched bookmark keeps both, so a gap is still traceable. Covered by
`DocxDocumentCreatorTest#removesPlaceholderForNullOrEmptyValuesAndKeepsUnmatchedBookmarks`.

### 5. A table cell replaces only its first bookmark

`replaceBookmarksCell` returns after the first bookmark it finds in a cell. The
cell's existing paragraphs are removed and replaced with that value, so any
second bookmark and its placeholder disappear.

**Intended contract:** either replace every bookmark in the cell or explicitly
document and validate that a cell may contain only one bookmark.

## Recommended follow-up

1. **Hang first:** replace the cursor loop with schema-safe insertion, or reject
   unsupported template shapes before touching the document. Add bounded
   regression tests that fail instead of hanging.
2. **Hyperlink:** build a real hyperlink run inside the `w:hyperlink` element,
   or remove the unused path.
3. **Multi-line:** define paragraph/line-break behavior and test the first line,
   not only the last.
4. **Null/empty:** choose whether to remove the placeholder and encode that
   decision in tests.
5. **Table cell:** support multiple bookmarks or validate the one-bookmark
   restriction.

The fixes should be separate issues/PRs. This investigation makes no production
change and does not add a hanging test to the normal suite.

## Limitations

- The templates are synthetic; deployment templates were not available for
  inspection.
- `ProductDocumentService` builds only plain-text bookmark values and no HTML or
  hyperlink values. Label titles and product names are Java strings, which does
  not prove they never contain line breaks. Deployment templates and data were
  not inspected, so none of the observed paths is confirmed in production.
- The controlled probes establish the synthetic behavior and the code path, not
  a production incident.

## Related work

- `agstack/inatrace-backend#225` — unit coverage that exposed the findings.
- `agstack/inatrace-backend#226` — this investigation.
- `agstack/inatrace-backend#80` — closed; endpoint-level label instructions
  coverage.
- `DocxDocumentCreator`, `DocxDocumentCreatorTest`, `DocumentGeneratorEngine`
  and `ProductDocumentService`.
- `docs/stability/dependency-updates-151.md` records that the deployment label
  templates are external and were not committed.
