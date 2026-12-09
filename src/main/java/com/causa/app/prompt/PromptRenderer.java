package com.causa.app.prompt;

import com.causa.app.spec.SpecException;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Loads Markdown prompts with YAML frontmatter and renders {{var}} placeholders. */
public final class PromptRenderer {

    private static final Pattern FRONTMATTER = Pattern.compile("\\A---\\R.*?\\R---\\R?", Pattern.DOTALL);
    private static final Pattern VAR = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.-]+)\\s*}}");

    private PromptRenderer() {}

    /** Removes the leading YAML frontmatter block, if any. */
    public static String stripFrontmatter(String markdown) {
        Matcher m = FRONTMATTER.matcher(markdown);
        return (m.find() ? markdown.substring(m.end()) : markdown).strip();
    }

    /** Names of all {{var}} placeholders in a template. */
    public static Set<String> variables(String template) {
        Set<String> names = new LinkedHashSet<>();
        Matcher m = VAR.matcher(template);
        while (m.find()) {
            names.add(m.group(1));
        }
        return names;
    }

    /** Replaces placeholders. A placeholder with no value is an error, never silently blank. */
    public static String render(String template, Map<String, ?> values) {
        Matcher m = VAR.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            Object v = values.get(m.group(1));
            if (v == null) {
                throw new SpecException("Prompt variable '" + m.group(1) + "' has no value");
            }
            m.appendReplacement(out, Matcher.quoteReplacement(String.valueOf(v)));
        }
        m.appendTail(out);
        return out.toString();
    }
}
