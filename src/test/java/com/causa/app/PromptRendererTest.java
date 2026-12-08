package com.causa.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.causa.app.prompt.PromptRenderer;
import com.causa.app.spec.SpecException;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PromptRendererTest {

    @Test
    void stripsFrontmatter() {
        assertEquals("# Task\nhi", PromptRenderer.stripFrontmatter("---\nid: task\n---\n\n# Task\nhi\n"));
    }

    @Test
    void keepsTextWithoutFrontmatter() {
        assertEquals("plain", PromptRenderer.stripFrontmatter("plain"));
    }

    @Test
    void rendersVariables() {
        assertEquals("Name: Ada $1", PromptRenderer.render("Name: {{ name }} {{x}}", Map.of("name", "Ada", "x", "$1")));
    }

    @Test
    void missingVariableFails() {
        assertThrows(SpecException.class, () -> PromptRenderer.render("{{name}}", Map.of()));
    }

    @Test
    void listsVariables() {
        assertEquals(Set.of("a", "b"), PromptRenderer.variables("{{a}} {{b}} {{a}}"));
    }
}
