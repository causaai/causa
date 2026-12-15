package com.causa.app.orchestrator;

/**
 * Creates the GitHub issue that the scm agent works from. The real implementation (GitHub MCP server) is
 * pending; until then {@link StubIssueCreator} is used. Failure is an {@link OrchestratorException}.
 */
public interface IssueCreator {

    /**
     * @param fingerprint stable id of the finding, also written into the issue body for later lookup
     * @return the full URL of the issue, {@code https://github.com/<owner>/<repo>/issues/<number>}, stored as
     *         {@code issue_url}. Not an issue number or any other reference: the scm agent's input schema requires
     *         this exact shape, and the engine fails the step for anything else.
     */
    String create(String title, String body, String fingerprint);

    /**
     * Creates an issue with target repository context.
     *
     * @param title issue title
     * @param body issue body
     * @param fingerprint stable id of the finding
     * @param repositoryUrl target GitHub repository URL
     * @return the issue reference/URL stored as {@code github_issue_ref}
     */
    default String create(String title, String body, String fingerprint, String repositoryUrl) {
        return create(title, body, fingerprint);
    }
}
