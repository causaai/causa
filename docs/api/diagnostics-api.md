# Diagnostics API

This document covers the diagnostic listing and diagnostic detail read endpoints in `causa-app`.

**Base URLs:** `{{BASE_URL}}` or `http://localhost:8080`

## Endpoints

| Endpoint | Purpose | Success response code | Error response codes |
|---|---|---|---|
| `GET /api/v1/diagnostics` | List diagnostic summaries (paginated, filtered, newest first) | `200 OK` | `400 Bad Request`, `500 Internal Server Error` |
| `GET /api/v1/diagnostics/{id}` | Fetch full diagnostic detail by ID | `200 OK` | `404 Not Found`, `500 Internal Server Error` |

---

## GET `/api/v1/diagnostics`

Returns a paginated list of diagnostic summaries, ordered newest first.

### Query Parameters

| Parameter | Type | Default | Description |
|---|---|---|---|
| `page` | int | `1` | 1-based page index. Values `<= 0` are normalized to `1`. |
| `page_size` | int | `20` | Items per page. Values `<= 0` default to `20`. Values `> 100` return `400 Bad Request`. |
| `workload_name` | string | none | Optional exact match on the alert's workload name. Blank is ignored. |
| `namespace` | string | none | Optional exact match on the alert's namespace. Blank is ignored. |

### Request Example (cURL)

```bash
curl "http://localhost:8080/api/v1/diagnostics?page=1&page_size=20&workload_name=auth-cache-1&namespace=openshift-tuning"
```

### Response Example (`200 OK`)

```json
{
  "items": [
    {
      "id": "diag_iYRpHr6rt8kkXgBu",
      "status": "COMPLETED",
      "issue": "auth-cache pod in Unknown state with no resource limits",
      "issue_summary": "The auth-cache pod is in an Unknown state...",
      "workload_name": "auth-cache-1",
      "namespace": "openshift-tuning",
      "severity": "critical",
      "cluster_name": "default",
      "date": "2026-08-05T12:56:01.073Z"
    }
  ],
  "page": 1,
  "pageSize": 20,
  "total": 1,
  "totalPages": 1
}
```

### Response notes

- `status` is the diagnostic status (`PENDING`, `IN_PROGRESS`, `VALIDATING`, `COMPLETED`, `FAILED`).
- `issue`, `issue_summary`, `workload_name`, `namespace`, and `severity` are `null` when the RCA or alert is missing.
- `cluster_name` comes from runtime configuration (`causa.cluster.name`), defaulting to `default`.
- `ticket_link` and `ticket_tracker` are not returned until ticketing integration is ported.

---

## GET `/api/v1/diagnostics/{id}`

Returns the full diagnostic detail for a single diagnostic ID.

### Request Example (cURL)

```bash
curl http://localhost:8080/api/v1/diagnostics/diag_iYRpHr6rt8kkXgBu
```

### Response Example (`200 OK`)

```json
{
  "id": "diag_iYRpHr6rt8kkXgBu",
  "status": "COMPLETED",
  "alert_id": "alrt_waWEGwPtpXPpeEvr",
  "alert_name": "chaos-lab-high-memory",
  "severity": "critical",
  "alert_received_at": "2026-08-05T12:53:26.048Z",
  "workload_info": {
    "pod_name": "auth-cache-1-6c5dfb54b9-4cmbf",
    "workload_name": "auth-cache-1",
    "namespace": "openshift-tuning",
    "cluster_name": "default",
    "workload_type": null
  },
  "diagnosis": {
    "issue_title": "auth-cache pod in Unknown state with no resource limits",
    "issue_summary": "The auth-cache application pod is in an Unknown state...",
    "issue_description": "The auth-cache service keeps starting and stopping...",
    "technical_description": "The pod auth-cache-1 is currently in an Unknown phase...",
    "anomaly_type": "POSSIBLE_GC_PAUSE",
    "root_cause": "The auth-cache container runs without memory limits...",
    "evidences": [
      "Pod phase is Unknown with 0 restarts recorded"
    ],
    "validation_evidences": [
      {
        "supporting_evidence": "Container auth-cache terminated with exit code 137",
        "explanation": "Exit code 137 is SIGKILL from the kernel OOM killer.",
        "source": "CONTAINER_STATUS",
        "raw_snippet": "lastState.terminated.exitCode: 137, reason: OOMKilled",
        "evidence_strength": "DEFINITIVE"
      }
    ],
    "supporting_logs": [
      "No direct supporting logs present"
    ],
    "rca_confidence_score": 0.85,
    "confidence_summary": "High confidence based on evidence",
    "recommendations": [
      {
        "solution_type": "Immediate Mitigation",
        "solution_title": "Set Memory and CPU Limits Based on Kruize Recommendations",
        "solution_description": "Configure resource limits to stabilize the pod.",
        "implementation_notes": "Apply kubectl patch deployment auth-cache-1...",
        "solution_confidence_score": 0.9,
        "solution_alerts": [
          "APPLICATION_LOGS not available"
        ]
      }
    ],
    "llm_notes": "Analysis based on available cluster signals."
  },
  "validation_result": null
}
```

### Response notes

- `workload_info` is `null` when the linked alert is missing.
- `diagnosis` is `null` when the diagnostic has no RCA.
- `validation_evidences` is rendered from stored evidence items; `null` when absent or unreadable.
- `ticket_link` and `ticket_tracker` are not returned until ticketing integration is ported.

---

## Errors

Error responses follow the standard `ErrorResponse` structure:

### 404 Not Found

Returned when querying a non-existent diagnostic ID:

```json
{
  "status": 404,
  "error": "Not Found",
  "message": "No diagnostic found with id: diag_nonexistent",
  "timestamp": "2026-08-05T12:56:01.073Z"
}
```

### 400 Bad Request

Returned when a query parameter fails validation (e.g. `page_size > 100`):

```json
{
  "status": 400,
  "error": "Bad Request",
  "message": "page_size must be between 1 and 100",
  "timestamp": "2026-08-05T12:56:01.073Z"
}
```
