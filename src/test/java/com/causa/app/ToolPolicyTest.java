package com.causa.app;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.causa.app.mcp.ToolPolicy;
import java.util.List;
import org.junit.jupiter.api.Test;

class ToolPolicyTest {

    private final ToolPolicy policy = new ToolPolicy(
            List.of("hello.say_hello", "hello.list_*"),
            List.of("*delete*", "*exec*"));

    @Test
    void allowsListedToolsAndGlobs() {
        assertTrue(policy.isAllowed("hello", "say_hello"));
        assertTrue(policy.isAllowed("hello", "list_greetings"));
    }

    @Test
    void deniesAnythingNotAllowed() {
        var d = policy.check("hello", "set_greeting");
        assertFalse(d.allowed());
        assertTrue(d.reason().contains("default deny"), d.reason());
    }

    @Test
    void denyBeatsAllow() {
        ToolPolicy p = new ToolPolicy(List.of("hello.*"), List.of("*delete*"));
        assertTrue(p.isAllowed("hello", "say_hello"));
        var d = p.check("hello", "delete_greeting");
        assertFalse(d.allowed());
        assertTrue(d.reason().contains("*delete*"), d.reason());
    }

    @Test
    void anchoredAndServerScoped() {
        assertFalse(policy.isAllowed("other", "say_hello"));
        assertFalse(policy.isAllowed("hello", "say_hello_twice"));
        assertFalse(policy.isAllowed("hello", "xsay_hello"));
    }

    @Test
    void globSpecialCharactersAreLiteral() {
        ToolPolicy p = new ToolPolicy(List.of("a.b+c"), List.of());
        assertTrue(p.isAllowed("a", "b+c"));
        assertFalse(p.isAllowed("a", "bbc"));
        assertFalse(new ToolPolicy(List.of("a.b.c"), List.of()).isAllowed("aXb", "c"));
    }

    @Test
    void emptyPolicyDeniesEverything() {
        ToolPolicy p = new ToolPolicy(List.of(), List.of());
        assertFalse(p.isAllowed("hello", "say_hello"));
        assertFalse(new ToolPolicy(null, null).isAllowed("hello", "say_hello"));
    }

    @Test
    void lonelyStarAllowsAll() {
        assertTrue(new ToolPolicy(List.of("*"), List.of()).isAllowed("x", "y"));
    }
}
