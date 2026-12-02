package com.jeff.fieldnotes;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Markdown helpers shared by every template, so each rule is written once. */
final class Markdown {
    /** YAML frontmatter at the very start of a document; group 1 is its content. */
    static final Pattern FRONTMATTER = Pattern.compile("\\A---\\h*\\R(.*?)\\R---\\h*(?:\\R|\\z)", Pattern.DOTALL);
    /** A checklist item with a list marker: group 1 is the box, group 2 the task text. */
    static final Pattern CHECKBOX = Pattern.compile("^(?:[-*+]|\\d+[.)])\\h+\\[([ xX])\\]\\h*(.*)$");
    /** A checklist item whose list marker may be missing, as small models sometimes write it. */
    static final Pattern LOOSE_CHECKBOX = Pattern.compile("^(?:(?:[-*+]|\\d+[.)])\\h+)?\\[([ xX])\\]\\h*(.*)$");
    /** The H1 line at the start of a body, with its line break. */
    static final Pattern H1 = Pattern.compile("\\A#\\h+([^\\r\\n]*)(?:\\R|\\z)");

    private Markdown() {}

    /**
     * The text inside a ```fence``` when a model wrapped its whole reply in one, else the text unchanged. The closing
     * fence must be on its own line; an opening fence with no line break leaves nothing.
     */
    static String unfence(String text) {
        String body = text.strip();
        if (!body.startsWith("```")) return body;
        int firstBreak = body.indexOf('\n');
        if (firstBreak < 0) return "";
        int lastBreak = body.lastIndexOf('\n');
        int end = lastBreak > firstBreak && body.substring(lastBreak + 1).strip().equals("```") ? lastBreak : body.length();
        return body.substring(firstBreak + 1, end).strip();
    }

    /** The document without its frontmatter. */
    static String body(String markdown) {
        String content = markdown.stripLeading();
        Matcher frontmatter = FRONTMATTER.matcher(content);
        return frontmatter.find() ? content.substring(frontmatter.end()) : content;
    }

    /** The frontmatter's content, or empty when there is none. */
    static String frontmatter(String markdown) {
        Matcher frontmatter = FRONTMATTER.matcher(markdown.stripLeading());
        return frontmatter.find() ? frontmatter.group(1) : "";
    }

    /** Collapses runs of spaces and removes a space left before final punctuation. */
    static String tidy(String text) {
        return text.replaceAll("\\h+", " ").strip().replaceAll("\\h+([.,;!?])$", "$1");
    }

    /** Capitalized, ending in . ! or ? (a period is added when needed). */
    static String sentence(String text) {
        if (text.isEmpty()) return text;
        String capitalized = text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1);
        return capitalized.matches("(?s).*[.!?]$") ? capitalized : capitalized + ".";
    }
}
