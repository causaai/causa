package com.causa.agent;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PromptTemplateTest {

    @Test
    void fillsPlaceholders() {
        String out = PromptTemplate.render("Namespace: {{namespace}}, workload: {{workload}}",
                Map.of("namespace", "shop", "workload", "cart"));

        assertThat(out).isEqualTo("Namespace: shop, workload: cart");
    }

    @Test
    void toleratesWhitespaceInsideBraces() {
        assertThat(PromptTemplate.render("{{ name }}", Map.of("name", "x"))).isEqualTo("x");
    }

    @Test
    void unknownAndNullValuesRenderAsEmpty() {
        Map<String, Object> values = new HashMap<>();
        values.put("present", null);

        assertThat(PromptTemplate.render("[{{missing}}][{{present}}]", values)).isEqualTo("[][]");
    }

    @Test
    void nonStringValuesAreStringified() {
        assertThat(PromptTemplate.render("n={{n}}", Map.of("n", 42))).isEqualTo("n=42");
    }

    @Test
    void valueIsInsertedLiterally() {
        // $ and \ are special in regex replacement strings and must survive.
        String out = PromptTemplate.render("{{v}}", Map.of("v", "cost $1 \\ end"));

        assertThat(out).isEqualTo("cost $1 \\ end");
    }

    @Test
    void valueContainingPlaceholderIsNotExpandedAgain() {
        String out = PromptTemplate.render("{{a}}", Map.of("a", "{{b}}", "b", "secret"));

        assertThat(out).isEqualTo("{{b}}");
    }

    @Test
    void textWithoutPlaceholdersIsUnchanged() {
        assertThat(PromptTemplate.render("plain text", Map.of())).isEqualTo("plain text");
    }

    @Test
    void invalidPlaceholderNamesAreLeftAlone() {
        assertThat(PromptTemplate.render("{{1bad}} {{a-b}}", Map.of())).isEqualTo("{{1bad}} {{a-b}}");
    }
}
