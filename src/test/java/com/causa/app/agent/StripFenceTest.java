package com.causa.app.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class StripFenceTest {

    @Test
    void bareJsonIsUnchanged() {
        assertEquals("{\"a\":1}", AgentInstance.stripFence(" {\"a\":1} "));
    }

    @Test
    void codeFenceIsRemoved() {
        assertEquals("{\"a\":1}", AgentInstance.stripFence("```json\n{\"a\":1}\n```"));
    }

    @Test
    void sentenceBeforeJsonIsDropped() {
        assertEquals("{\"a\":1}", AgentInstance.stripFence("All evidence collected.\n\n{\"a\":1}"));
    }

    @Test
    void bracesInTheNarrationAreSkipped() {
        assertEquals("{\"a\":1}", AgentInstance.stripFence("See {below} for the {RCA}:\n{\"a\":1}"));
    }

    @Test
    void textWithoutJsonIsReturnedAsIs() {
        assertEquals("not json at all", AgentInstance.stripFence("not json at all"));
    }
}
