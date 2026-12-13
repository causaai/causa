package com.causa.app.orchestrator;

import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;

/**
 * Placeholder until the GitHub MCP server is available: creates nothing, logs what it would create and returns
 * a reference that cannot be mistaken for a real issue. Any other {@link IssueCreator} bean replaces it.
 */
@ApplicationScoped
@DefaultBean
public class StubIssueCreator implements IssueCreator {

    private static final Logger LOG = Logger.getLogger(StubIssueCreator.class);

    @Override
    public String create(String title, String body, String fingerprint) {
        String ref = "stub://issue/" + fingerprint;
        LOG.warnf("STUB_ISSUE title=\"%s\" bodyChars=%d fingerprint=%s ref=%s (no GitHub issue was created)",
                title, body.length(), fingerprint, ref);
        return ref;
    }
}
