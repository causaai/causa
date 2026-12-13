package com.causa.app.orchestrator.api;

import com.causa.app.orchestrator.HandoffBag;
import com.causa.app.orchestrator.WorkflowOrchestrator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.jboss.logging.Logger;

/**
 * Webhook receiver for Prometheus Alertmanager alerts.
 * Validates alert labels, dispatches orchestration asynchronously without blocking,
 * and immediately returns HTTP 202 Accepted.
 */
@Path("/api/v1/webhooks/alerts")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class AlertWebhookResource {

    private static final Logger LOG = Logger.getLogger(AlertWebhookResource.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Inject
    WorkflowOrchestrator orchestrator;

    private final ExecutorService asyncExecutor = Executors.newVirtualThreadPerTaskExecutor();

    @PreDestroy
    void shutdown() {
        asyncExecutor.shutdown();
    }

    @POST
    public Response receiveAlert(JsonNode payload) {
        if (payload == null || !payload.isObject()) {
            return error(400, "Invalid JSON payload; expected an object");
        }

        List<JsonNode> alerts = extractAlerts(payload);
        if (alerts.isEmpty()) {
            return error(400, "No alerts found in webhook payload");
        }

        List<ObjectNode> validatedInputs = new ArrayList<>();
        int resolvedSkipped = 0;
        for (JsonNode alert : alerts) {
            JsonNode labels = alert.has("labels") ? alert.get("labels") : alert;

            // Alertmanager sends resolved notifications by default (send_resolved: true); only firing alerts
            // should start an RCA. A missing status (e.g. a hand-crafted payload) is treated as firing.
            String status = text(alert, "status", "firing");
            if (!"firing".equalsIgnoreCase(status)) {
                LOG.infof("ALERT_WEBHOOK: skipping alert '%s' with status '%s' (namespace='%s', pod='%s')",
                        text(labels, "alertname", "causa-alert"), status,
                        text(labels, "namespace"), text(labels, "pod"));
                resolvedSkipped++;
                continue;
            }

            String container = text(labels, "container");
            String pod = text(labels, "pod");
            String namespace = text(labels, "namespace");

            List<String> missing = new ArrayList<>();
            if (container == null) missing.add("container");
            if (pod == null) missing.add("pod");
            if (namespace == null) missing.add("namespace");

            if (!missing.isEmpty()) {
                return error(400, "Missing required label(s): " + String.join(", ", missing));
            }

            String alertName = text(labels, "alertname", "causa-alert");
            String app = text(labels, "app", pod);
            String severity = text(labels, "severity", "critical");

            String repositoryUrl = text(labels, "repository_url");
            if (repositoryUrl == null) {
                repositoryUrl = text(labels, "label_repository_url");
            }
            if (repositoryUrl == null) {
                repositoryUrl = text(labels, "github_repo");
            }

            if (repositoryUrl == null) {
                LOG.warnf("ALERT_WEBHOOK: 'repository_url' label missing for alert '%s' (namespace='%s', pod='%s', container='%s')",
                        alertName, namespace, pod, container);
            }

            String fingerprint = text(alert, "fingerprint", namespace + ":" + pod + ":" + container + ":" + alertName);

            ObjectNode input = MAPPER.createObjectNode();
            input.put("alert_name", alertName);
            input.put("namespace", namespace);
            input.put("pod_name", pod);
            input.put("container_name", container);
            input.put("workload_name", app);
            input.put(HandoffBag.TARGET_WORKLOAD, app);
            input.put("severity", severity);
            input.put("alert_timestamp", Instant.now().toString());
            input.put("alert_id", "alrt_" + Math.abs(fingerprint.hashCode()));
            input.put(HandoffBag.ALERT_FINGERPRINT, fingerprint);

            if (repositoryUrl != null) {
                input.put(HandoffBag.REPOSITORY_URL, repositoryUrl);
            }

            if (labels.hasNonNull("openshift_io_alert_source")) {
                input.put("openshift_io_alert_source", labels.get("openshift_io_alert_source").asText());
            }
            if (labels.hasNonNull("prometheus")) {
                input.put("prometheus", labels.get("prometheus").asText());
            }

            validatedInputs.add(input);
        }

        // Dispatch workflow asynchronously on virtual threads without blocking the webhook caller
        for (ObjectNode input : validatedInputs) {
            asyncExecutor.submit(() -> {
                try {
                    orchestrator.run("ALERT", input);
                } catch (Exception e) {
                    LOG.errorf(e, "ALERT_WEBHOOK_ASYNC_ERROR: Failed to run orchestration for alert '%s'",
                            input.path("alert_name").asText());
                }
            });
        }

        String message = validatedInputs.isEmpty()
                ? "No firing alerts; " + resolvedSkipped + " non-firing alert(s) ignored"
                : "Alert accepted (" + validatedInputs.size() + " firing, " + resolvedSkipped + " ignored)";
        return Response.status(Response.Status.ACCEPTED)
                .entity(Map.of("status", "ACCEPTED", "message", message))
                .build();
    }

    private static List<JsonNode> extractAlerts(JsonNode payload) {
        List<JsonNode> list = new ArrayList<>();
        if (payload.has("alerts") && payload.get("alerts").isArray()) {
            for (JsonNode item : payload.get("alerts")) {
                if (item.isObject()) {
                    list.add(item);
                }
            }
        } else {
            list.add(payload);
        }
        return list;
    }

    private static String text(JsonNode node, String field) {
        if (node != null && node.hasNonNull(field)) {
            String val = node.get(field).asText().strip();
            return val.isBlank() ? null : val;
        }
        return null;
    }

    private static String text(JsonNode node, String field, String defaultValue) {
        String val = text(node, field);
        return val != null ? val : defaultValue;
    }

    private static Response error(int status, String message) {
        return Response.status(status).entity(Map.of("error", message, "details", List.of())).build();
    }
}
