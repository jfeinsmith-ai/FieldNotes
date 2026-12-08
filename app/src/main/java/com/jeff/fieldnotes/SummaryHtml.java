package com.jeff.fieldnotes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.commonmark.Extension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.ListItem;
import org.commonmark.node.Node;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SourceSpan;
import org.commonmark.node.Text;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.NodeRenderer;
import org.commonmark.renderer.html.HtmlNodeRendererContext;
import org.commonmark.renderer.html.HtmlRenderer;
import org.commonmark.renderer.html.HtmlWriter;

/**
 * Turns a summary's Markdown into the page the summary viewer shows. Raw HTML in the Markdown is escaped, so the
 * only scripts on the page are the app's own viewer assets. Checklist items, their Share buttons, links to the
 * transcript and Mermaid diagrams become links with the fieldnotes: scheme, which the viewer handles natively.
 */
final class SummaryHtml {
    /** The scheme of every in-page action. The viewer allows no other navigation inside the page. */
    static final String SCHEME = "fieldnotes";
    private static final Pattern TASK = Pattern.compile("\\A\\[([ xX])\\](?:\\h+|\\z)");
    private static final Pattern TASK_LINE = Pattern.compile("^\\h*(?:[-*+]|\\d+[.)])\\h+\\[[ xX]\\]\\h*(.*)$");
    private static final List<Extension> EXTENSIONS =
        Arrays.asList(TablesExtension.create(), StrikethroughExtension.create());
    private static final Parser PARSER = Parser.builder().extensions(EXTENSIONS)
        .includeSourceSpans(IncludeSourceSpans.BLOCKS).build();

    /** A rendered summary: its page and the source of each diagram, in page order. */
    static final class Page {
        final String html;
        final List<String> diagrams;

        Page(String html, List<String> diagrams) {
            this.html = html;
            this.diagrams = Collections.unmodifiableList(diagrams);
        }

        boolean hasDiagrams() {
            return !diagrams.isEmpty();
        }
    }

    private SummaryHtml() {}

    /**
     * The summary body as a page. {@code lines} are the body's lines as saved, without frontmatter or H1; a checkbox
     * carries the index of its line so a tap can change that line. {@code sourceLabel} gives the "View source" label
     * for a task line, or null when it has none. Tasks can't be ticked while {@code tasksEnabled} is false.
     */
    static Page render(String[] lines, boolean tasksEnabled, IntFunction<String> sourceLabel) {
        String[] visible = new String[lines.length];
        for (int i = 0; i < lines.length; i++) visible[i] = TranscriptCommitments.forExport(lines[i]);
        Node document = PARSER.parse(String.join("\n", visible));
        Map<ListItem, Task> tasks = new IdentityHashMap<>();
        document.accept(new AbstractVisitor() {
            @Override
            public void visit(ListItem item) {
                Task task = Task.of(item);
                if (task != null) tasks.put(item, task);
                visitChildren(item);
            }
        });
        List<String> diagrams = new ArrayList<>();
        HtmlRenderer renderer = HtmlRenderer.builder().extensions(EXTENSIONS).escapeHtml(true).sanitizeUrls(true)
            .nodeRendererFactory(context -> new Renderer(context, tasks, diagrams, tasksEnabled, sourceLabel))
            .build();
        return new Page(renderer.render(document), diagrams);
    }

    /** The full page for the summary viewer, which loads it with the viewer assets folder as its base. */
    static String page(Page body, boolean fullScreen) {
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html>\n<html lang=\"en\"><head><meta charset=\"utf-8\">\n")
            // No network, no inline script, no frames, no forms: only the app's own files and inline diagram styles.
            .append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; ")
            .append("script-src file:; style-src file: 'unsafe-inline'; img-src data:; font-src data:; ")
            .append("form-action 'none'; frame-src 'none'; base-uri 'none'\">\n")
            // The page zooms itself: full screen has its own pinch, drag and +/- controls for diagrams.
            .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, user-scalable=no\">\n")
            .append("<link rel=\"stylesheet\" href=\"summary.css\">\n</head>\n<body class=\"")
            .append(fullScreen ? "full" : "inline").append("\">\n")
            .append(body.html);
        if (body.hasDiagrams()) html.append("<script src=\"mermaid.min.js\"></script>\n");
        html.append("<script src=\"summary.js\"></script>\n</body></html>\n");
        return html.toString();
    }

    /** One diagram as a page of its own, for the full-screen view. */
    static Page diagram(String source) {
        StringBuilder html = new StringBuilder();
        diagramHtml(html, 0, source);
        return new Page(html.toString(), List.of(source));
    }

    /** The task text of a checklist line, without its marker, source note or Markdown emphasis, for sharing. */
    static String taskText(String line) {
        Matcher task = TASK_LINE.matcher(TranscriptCommitments.forExport(line));
        String text = task.matches() ? task.group(1) : line;
        return text.replaceAll("\\*\\*([^*]+)\\*\\*", "$1").replaceAll("(?<!\\*)\\*([^*]+)\\*(?!\\*)", "$1")
            .replaceAll("~~([^~]+)~~", "$1").replaceAll("`([^`]+)`", "$1").strip();
    }

    /** The line with its checkbox set to {@code checked}. */
    static String setChecked(String line, boolean checked) {
        return line.replaceFirst("\\[[ xX]\\]", checked ? "[x]" : "[ ]");
    }

    private static final Pattern ACTION =
        Pattern.compile("\\A" + SCHEME + ":(toggle|share|source|diagram)/(\\d{1,6})(?:/([01]))?\\z");

    /** A tapped action: its verb (toggle, share, source or diagram), its line or diagram number, and for toggle the new state. */
    static final class Action {
        final String verb;
        final int index;
        final boolean on;

        private Action(String verb, int index, boolean on) {
            this.verb = verb;
            this.index = index;
            this.on = on;
        }

        /** The action a fieldnotes: link stands for, or null when the link isn't one the page makes. */
        static Action parse(String url) {
            Matcher action = ACTION.matcher(url == null ? "" : url);
            if (!action.matches()) return null;
            boolean toggle = action.group(1).equals("toggle");
            if (toggle != (action.group(3) != null)) return null;
            return new Action(action.group(1), Integer.parseInt(action.group(2)), "1".equals(action.group(3)));
        }
    }

    private static final class Task {
        final int line;
        final boolean checked;

        private Task(int line, boolean checked) {
            this.line = line;
            this.checked = checked;
        }

        /** A list item that starts with [ ] or [x]; the box is removed from the item's text. */
        static Task of(ListItem item) {
            if (!(item.getFirstChild() instanceof Paragraph)) return null;
            Node first = item.getFirstChild().getFirstChild();
            if (!(first instanceof Text) || item.getSourceSpans().isEmpty()) return null;
            Text text = (Text) first;
            Matcher box = TASK.matcher(text.getLiteral());
            if (!box.find()) return null;
            text.setLiteral(text.getLiteral().substring(box.end()));
            SourceSpan span = item.getSourceSpans().get(0);
            return new Task(span.getLineIndex(), !box.group(1).equals(" "));
        }
    }

    private static void diagramHtml(StringBuilder out, int index, String source) {
        out.append("<figure class=\"diagram\" data-index=\"").append(index).append("\">")
            .append("<pre class=\"mermaid-source\">").append(escape(source)).append("</pre>")
            .append("<a class=\"diagram-open\" href=\"").append(SCHEME).append(":diagram/").append(index)
            .append("\">Open full screen</a></figure>\n");
    }

    static String escape(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            switch (c) {
                case '&': out.append("&amp;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                case '\'': out.append("&#39;"); break;
                default: out.append(c);
            }
        }
        return out.toString();
    }

    private static final class Renderer implements NodeRenderer {
        private final HtmlNodeRendererContext context;
        private final HtmlWriter html;
        private final Map<ListItem, Task> tasks;
        private final List<String> diagrams;
        private final boolean tasksEnabled;
        private final IntFunction<String> sourceLabel;

        Renderer(HtmlNodeRendererContext context, Map<ListItem, Task> tasks, List<String> diagrams,
                 boolean tasksEnabled, IntFunction<String> sourceLabel) {
            this.context = context;
            this.html = context.getWriter();
            this.tasks = tasks;
            this.diagrams = diagrams;
            this.tasksEnabled = tasksEnabled;
            this.sourceLabel = sourceLabel;
        }

        @Override
        public Set<Class<? extends Node>> getNodeTypes() {
            return Set.of(ListItem.class, FencedCodeBlock.class);
        }

        @Override
        public void render(Node node) {
            if (node instanceof FencedCodeBlock) code((FencedCodeBlock) node);
            else item((ListItem) node);
        }

        private void code(FencedCodeBlock block) {
            String info = block.getInfo() == null ? "" : block.getInfo().strip();
            String language = info.split("\\s+", 2)[0];
            html.line();
            if (language.equalsIgnoreCase("mermaid")) {
                StringBuilder out = new StringBuilder();
                diagramHtml(out, diagrams.size(), block.getLiteral());
                diagrams.add(block.getLiteral());
                html.raw(out.toString());
            } else {
                Map<String, String> attributes = new LinkedHashMap<>();
                if (!language.isEmpty()) attributes.put("class", "language-" + language);
                html.tag("pre");
                html.tag("code", attributes);
                html.text(block.getLiteral());
                html.tag("/code");
                html.tag("/pre");
            }
            html.line();
        }

        private void item(ListItem item) {
            Task task = tasks.get(item);
            html.tag("li", task == null ? Map.of() : Map.of("class", "task"));
            if (task != null) {
                Map<String, String> box = new LinkedHashMap<>();
                box.put("type", "checkbox");
                box.put("data-line", Integer.toString(task.line));
                box.put("aria-label", "Done");
                if (task.checked) box.put("checked", "");
                if (!tasksEnabled) box.put("disabled", "");
                html.tag("input", box, true);
            }
            for (Node child = item.getFirstChild(); child != null; child = child.getNext()) context.render(child);
            if (task != null) {
                html.raw("<span class=\"task-actions\"><a class=\"button\" href=\"" + SCHEME + ":share/" + task.line
                    + "\">Share</a>");
                String source = sourceLabel == null ? null : sourceLabel.apply(task.line);
                if (source != null) {
                    html.raw("<a class=\"button\" href=\"" + SCHEME + ":source/" + task.line + "\">"
                        + escape(source) + "</a>");
                }
                html.raw("</span>");
            }
            html.tag("/li");
            html.line();
        }
    }
}
