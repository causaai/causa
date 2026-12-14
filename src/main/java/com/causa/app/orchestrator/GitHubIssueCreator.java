package com.causa.app.orchestrator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.enterprise.context.ApplicationScoped;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Creates real GitHub issues via the GitHub REST API (POST /repos/{owner}/{repo}/issues).
 * Uses {@code GITHUB_TOKEN} and the workflow's target {@code repository_url}.
 */
@ApplicationScoped
public class GitHubIssueCreator implements IssueCreator {

    private static final Logger LOG = Logger.getLogger(GitHubIssueCreator.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private static final Pattern REPO_PATTERN = Pattern.compile(
            "github\\.com[/:]([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(\\.git)?/?$");

    @ConfigProperty(name = "causa.mcp.github.token")
    java.util.Optional<String> configuredToken;

    @Override
    public String create(String title, String body, String fingerprint) {
        return create(title, body, fingerprint, null);
    }

    @Override
    public String create(String title, String body, String fingerprint, String repositoryUrl) {
        String token = resolveToken();
        String ownerRepo = extractOwnerRepo(repositoryUrl);

        if (token == null || token.isBlank()) {
            LOG.warnf("GITHUB_ISSUE_SKIPPED: GITHUB_TOKEN is not configured; using stub reference for fingerprint=%s", fingerprint);
            return "stub://issue/" + fingerprint;
        }

        if (ownerRepo == null) {
            LOG.warnf("GITHUB_ISSUE_SKIPPED: No valid repository_url supplied ('%s'); using stub reference for fingerprint=%s",
                    repositoryUrl, fingerprint);
            return "stub://issue/" + fingerprint;
        }

        try {
            ObjectNode payload = MAPPER.createObjectNode();
            payload.put("title", title);
            payload.put("body", body);
            ArrayNode labels = payload.putArray("labels");
            labels.add("causa");
            labels.add("automated");

            String json = MAPPER.writeValueAsString(payload);
            String url = "https://api.github.com/repos/" + ownerRepo + "/issues";

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(20))
                    .header("Authorization", "Bearer " + token)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Causa-Orchestrator")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();

            LOG.infof("GITHUB_ISSUE_REQUEST: POST %s title=\"%s\"", url, title);
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());

            if (resp.statusCode() == 201) {
                JsonNode resJson = MAPPER.readTree(resp.body());
                String htmlUrl = resJson.path("html_url").asText();
                LOG.infof("GITHUB_ISSUE_SUCCESS: Issue created successfully at %s (fingerprint=%s)", htmlUrl, fingerprint);
                return htmlUrl;
            } else {
                LOG.errorf("GITHUB_ISSUE_ERROR: HTTP %d response from GitHub API: %s", resp.statusCode(), resp.body());
                throw new OrchestratorException("Failed to create GitHub issue in " + ownerRepo + " (HTTP " + resp.statusCode() + "): " + resp.body());
            }
        } catch (OrchestratorException e) {
            throw e;
        } catch (Exception e) {
            LOG.errorf(e, "GITHUB_ISSUE_EXCEPTION: Unexpected error creating issue for repo %s", ownerRepo);
            throw new OrchestratorException("Failed to create GitHub issue: " + e.getMessage(), e);
        }
    }

    private String resolveToken() {
        if (configuredToken != null && configuredToken.isPresent() && !configuredToken.get().isBlank()) {
            return configuredToken.get().trim();
        }
        String env = System.getenv("GITHUB_TOKEN");
        if (env != null && !env.isBlank()) {
            return env.trim();
        }
        String ghPat = System.getenv("GH_TOKEN");
        return ghPat != null && !ghPat.isBlank() ? ghPat.trim() : null;
    }

    static String extractOwnerRepo(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        String trimmed = url.trim();
        Matcher m = REPO_PATTERN.matcher(trimmed);
        if (m.find()) {
            return m.group(1) + "/" + m.group(2);
        }
        // Handle "owner/repo" direct format
        if (trimmed.matches("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")) {
            return trimmed;
        }
        return null;
    }
}
