package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The summary viewer renders full Markdown, keeps tasks tickable, and never lets the summary run its own code. */
public class SummaryHtmlTest {
    private static SummaryHtml.Page render(String markdown) {
        return SummaryHtml.render(markdown.split("\\R", -1), true, line -> null);
    }

    @Test
    public void rendersCommonMarkdown() {
        String html = render("## Key Points\n\n- **Bold** and *italic* and ~~gone~~\n  - nested\n1. first\n\n"
            + "> quoted\n\n| Who | What |\n|---|---|\n| Ana | Budget |\n\n`code` and [site](https://example.com)\n\n---\n").html;
        assertTrue(html, html.contains("<h2>Key Points</h2>"));
        assertTrue(html, html.contains("<strong>Bold</strong>"));
        assertTrue(html, html.contains("<em>italic</em>"));
        assertTrue(html, html.contains("<del>gone</del>"));
        assertTrue(html, html.contains("<ul>\n<li>nested</li>"));
        assertTrue(html, html.contains("<ol>"));
        assertTrue(html, html.contains("<blockquote>"));
        assertTrue(html, html.contains("<th>Who</th>"));
        assertTrue(html, html.contains("<td>Budget</td>"));
        assertTrue(html, html.contains("<code>code</code>"));
        assertTrue(html, html.contains("href=\"https://example.com\">site</a>"));
        assertTrue(html, html.contains("<hr />"));
    }

    @Test
    public void rawHtmlAndScriptLinksAreInert() {
        String html = render("<script>alert(1)</script>\n\n<img src=x onerror=alert(1)>\n\n"
            + "[click](javascript:alert(1)) <b onclick=\"x()\">hi</b>\n").html;
        assertFalse(html, html.contains("<script"));
        assertFalse(html, html.contains("<img"));
        assertFalse(html, html.contains("<b "));
        assertFalse(html, html.contains("href=\"javascript"));
        assertTrue(html, html.contains("&lt;script&gt;"));
    }

    @Test
    public void mermaidBlocksBecomeDiagrams() {
        String mindMap = "mindmap\n  root((Budget))\n    Travel\n      Cut <b>flights</b>\n";
        SummaryHtml.Page page = render("## Diagram\n\n```mermaid\n" + mindMap + "```\n\n```java\nint x;\n```\n");
        assertEquals(1, page.diagrams.size());
        assertEquals(mindMap, page.diagrams.get(0));
        assertTrue(page.html, page.html.contains("<figure class=\"diagram\" data-index=\"0\"><pre class=\"mermaid-source\">"
            + "mindmap\n  root((Budget))\n    Travel\n      Cut &lt;b&gt;flights&lt;/b&gt;\n</pre>"));
        assertTrue(page.html, page.html.contains("href=\"fieldnotes:diagram/0\""));
        assertTrue(page.html, page.html.contains("<pre><code class=\"language-java\">int x;\n</code></pre>"));
        assertTrue(SummaryHtml.page(page, false).contains("<script src=\"mermaid.min.js\"></script>"));
    }

    @Test
    public void pagesWithoutDiagramsSkipMermaid() {
        String page = SummaryHtml.page(render("Just text."), false);
        assertFalse(page, page.contains("mermaid.min.js"));
        assertTrue(page, page.contains("<script src=\"summary.js\"></script>"));
        assertTrue(page, page.contains("default-src 'none'"));
        assertTrue(page, page.contains("user-scalable=no"));
        assertTrue(SummaryHtml.page(render("x"), true).contains("<body class=\"full\">"));
    }

    @Test
    public void tasksCarryTheirLineNumbers() {
        String[] lines = ("## Action Items\n\n- [ ] **Ana:** Send the budget <!-- fieldnotes-source:abc-1/3 -->\n"
            + "- [x] Book the room\n- not a task\n1. [ ] Numbered task\n").split("\\R", -1);
        String html = SummaryHtml.render(lines, true, line -> line == 2 ? "0:42 · View source" : null).html;
        assertTrue(html, html.contains("<input type=\"checkbox\" data-line=\"2\" aria-label=\"Done\" />"));
        assertTrue(html, html.contains("<input type=\"checkbox\" data-line=\"3\" aria-label=\"Done\" checked=\"\" />"));
        assertTrue(html, html.contains("data-line=\"5\""));
        assertTrue(html, html.contains("href=\"fieldnotes:share/2\""));
        assertTrue(html, html.contains("href=\"fieldnotes:source/2\">0:42 · View source</a>"));
        assertFalse(html, html.contains("fieldnotes:source/3"));
        assertFalse(html, html.contains("fieldnotes-source"));
        assertFalse(html, html.contains("[ ]"));
        assertTrue(html, html.contains("<li>not a task</li>"));
        assertEquals("Ana: Send the budget", SummaryHtml.taskText(lines[2]));
        assertEquals("- [x] **Ana:** Send the budget <!-- fieldnotes-source:abc-1/3 -->",
            SummaryHtml.setChecked(lines[2], true));
        assertEquals("- [ ] Book the room", SummaryHtml.setChecked(lines[3], false));
    }

    @Test
    public void tasksAreLockedWhileASummaryRuns() {
        String html = SummaryHtml.render(new String[] {"- [ ] Call the vet"}, false, line -> null).html;
        assertTrue(html, html.contains("disabled=\"\""));
    }

    @Test
    public void onlyThePagesOwnActionsAreAccepted() {
        SummaryHtml.Action toggle = SummaryHtml.Action.parse("fieldnotes:toggle/12/1");
        assertEquals("toggle", toggle.verb);
        assertEquals(12, toggle.index);
        assertTrue(toggle.on);
        assertFalse(SummaryHtml.Action.parse("fieldnotes:toggle/3/0").on);
        assertEquals("share", SummaryHtml.Action.parse("fieldnotes:share/4").verb);
        assertEquals(2, SummaryHtml.Action.parse("fieldnotes:diagram/2").index);
        assertNull(SummaryHtml.Action.parse("fieldnotes:toggle/3"));
        assertNull(SummaryHtml.Action.parse("fieldnotes:share/4/1"));
        assertNull(SummaryHtml.Action.parse("fieldnotes:delete/1"));
        assertNull(SummaryHtml.Action.parse("https://example.com"));
        assertNull(SummaryHtml.Action.parse(null));
    }

    @Test
    public void viewerLoadsOnlyItsOwnAssets() {
        assertTrue(SummaryViewer.allowed("file:///android_asset/viewer/mermaid.min.js"));
        assertFalse(SummaryViewer.allowed("file:///android_asset/viewer/../speech-model.zip"));
        assertFalse(SummaryViewer.allowed("file:///data/data/com.jeff.fieldnotes/files/notes"));
        assertFalse(SummaryViewer.allowed("https://example.com/x.png"));
        assertFalse(SummaryViewer.allowed("content://com.android.contacts/"));
    }

    @Test
    public void mindMapPromptOutputRenders() {
        String summary = "---\ntitle: \"Mind Map - Moving house\"\ncreated: 2026-12-01\ntags:\n  - mind-map\n---\n"
            + "# Mind Map - Moving house\n\n## Center\n\nMoving to Denver\n\n## Map\n\n- **Money**\n  - Deposit\n"
            + "- **Timing**\n  - Lease ends May\n\n## Diagram\n\n```mermaid\nmindmap\n  root((Moving to Denver))\n"
            + "    Money\n      Deposit\n    Timing\n      Lease ends May\n```\n";
        String[] lines = SummaryMarkdown.body(summary).replaceFirst("^# [^\\r\\n]+\\R", "").split("\\R", -1);
        SummaryHtml.Page page = SummaryHtml.render(lines, true, line -> null);
        assertEquals(1, page.diagrams.size());
        assertTrue(page.diagrams.get(0).startsWith("mindmap\n  root((Moving to Denver))"));
        assertFalse(page.html, page.html.contains("Mind Map - Moving house"));
        assertTrue(page.html, page.html.contains("<strong>Money</strong>"));
    }
}
