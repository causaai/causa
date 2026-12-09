package com.causa.app.mcp;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Per-agent tool permissions, evaluated on fully qualified names ("server.tool").
 * <ol>
 *   <li>a tool matching any deny pattern is denied (deny always wins)</li>
 *   <li>otherwise a tool is allowed only if it matches an allow pattern</li>
 *   <li>everything else is denied (default deny)</li>
 * </ol>
 * Patterns are globs where '*' matches any characters, e.g. "hello.say_*", "*delete*".
 */
public final class ToolPolicy {

    /** The outcome of a policy check, with the reason that will be logged and shown to the model. */
    public record Decision(boolean allowed, String reason) {}

    private final List<Pattern> allow;
    private final List<Pattern> deny;
    private final List<String> allowGlobs;
    private final List<String> denyGlobs;

    public ToolPolicy(List<String> allowGlobs, List<String> denyGlobs) {
        this.allowGlobs = List.copyOf(allowGlobs == null ? List.of() : allowGlobs);
        this.denyGlobs = List.copyOf(denyGlobs == null ? List.of() : denyGlobs);
        this.allow = this.allowGlobs.stream().map(ToolPolicy::compile).toList();
        this.deny = this.denyGlobs.stream().map(ToolPolicy::compile).toList();
    }

    public Decision check(String server, String tool) {
        String name = server + "." + tool;
        for (int i = 0; i < deny.size(); i++) {
            if (deny.get(i).matcher(name).matches()) {
                return new Decision(false, "denied by deny_tools pattern '" + denyGlobs.get(i) + "'");
            }
        }
        for (Pattern p : allow) {
            if (p.matcher(name).matches()) {
                return new Decision(true, "allowed");
            }
        }
        return new Decision(false, "not in allow_tools (default deny)");
    }

    public boolean isAllowed(String server, String tool) {
        return check(server, tool).allowed();
    }

    /** Compiles a glob where '*' matches any characters; also used to match tool names in validation rulesets. */
    public static Pattern compile(String glob) {
        String[] parts = glob.split("\\*", -1);
        StringBuilder re = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                re.append(".*");
            }
            if (!parts[i].isEmpty()) {
                re.append(Pattern.quote(parts[i]));
            }
        }
        return Pattern.compile(re.toString());
    }
}
