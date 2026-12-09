package com.causa.app.orchestrator;

/**
 * Creates the GitHub issue that the scm agent works from. The real implementation (GitHub MCP server) is
 * pending; until then {@link StubIssueCreator} is used. Failure is an {@link OrchestratorException}.
 */
public interface IssueCreator {

    /**
     * @param fingerprint stable id of the finding, also written into the issue body for later lookup
     * @return the issue reference stored as {@code github_issue_ref}
     */
    String create(String title, String body, String fingerprint);
}
