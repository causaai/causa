package com.causa.app.orchestrator;

import jakarta.enterprise.context.ApplicationScoped;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory duplicate protection, lost on restart (persistence comes later). Two jobs:
 * <ul>
 *   <li>a run for an {@code alert_fingerprint} is skipped while another run for it is still active;</li>
 *   <li>a finding (workload + diagnosis) that already got an issue reuses that issue instead of opening another,
 *       and once its PR step has completed the finding is skipped entirely, so a periodic poll does not
 *       repeat the work every tick.</li>
 * </ul>
 */
@ApplicationScoped
public class DedupeService {

    private final Set<String> running = ConcurrentHashMap.newKeySet();
    private final Map<String, String> handled = new ConcurrentHashMap<>();
    private final Set<String> completed = ConcurrentHashMap.newKeySet();

    /** Marks the key as running; false when a run for it is already active. A null key is never a duplicate. */
    public boolean tryStart(String alertFingerprint) {
        return alertFingerprint == null || running.add(alertFingerprint);
    }

    public void finish(String alertFingerprint) {
        if (alertFingerprint != null) {
            running.remove(alertFingerprint);
        }
    }

    /** The issue already raised for this finding, if any. */
    public Optional<String> handledIssue(String findingFingerprint) {
        return Optional.ofNullable(handled.get(findingFingerprint));
    }

    /** Remembers the issue as soon as it exists, so a later scm failure cannot cause a second issue. */
    public void markHandled(String findingFingerprint, String issueRef) {
        handled.put(findingFingerprint, issueRef);
    }

    /** True once a run for this finding completed all of its steps. */
    public boolean isCompleted(String findingFingerprint) {
        return completed.contains(findingFingerprint);
    }

    public void markCompleted(String findingFingerprint) {
        completed.add(findingFingerprint);
    }

    /** Stable id of a finding: SHA-256 of the repository, workload, and diagnosis text, first 16 hex chars. */
    public static String findingFingerprint(HandoffBag bag) {
        String diagnosis = bag.has(HandoffBag.PERFORMANCE_DIAGNOSIS_JSON)
                ? bag.text(HandoffBag.PERFORMANCE_DIAGNOSIS_JSON)
                : bag.text(HandoffBag.DIAGNOSIS_JSON);
        String workload = bag.text(HandoffBag.TARGET_WORKLOAD);
        String repoUrl = bag.has(HandoffBag.REPOSITORY_URL) ? bag.text(HandoffBag.REPOSITORY_URL) : "";
        String source = (repoUrl == null ? "" : repoUrl) + "\n"
                + (workload == null ? "" : workload) + "\n"
                + (diagnosis == null ? "" : diagnosis);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
