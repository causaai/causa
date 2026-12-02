# Cluster Inventory API

Namespaces, workloads and telemetry datasources of the cluster Causa runs against.

All endpoints read the **PostgreSQL cache**, which the background watcher keeps in step with the cluster
(`CAUSA_INVENTORY_ENABLE_WATCHER`, default `true`). Only `GET /api/v1/cluster/inventory?refresh=true`
talks to the Kubernetes API.

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/cluster/inventory` | Aggregated inventory with counts. Optional `namespace`, `workloadType`, `refresh` |
| `GET` | `/api/v1/cluster/namespaces` | Namespaces, with workload and datasource counts |
| `GET` | `/api/v1/cluster/workloads` | Workloads. Optional `namespace`, `workloadType` |
| `GET` | `/api/v1/cluster/datasources` | Telemetry datasources (Prometheus, Alertmanager, Grafana, Causa MCP servers, ...) |

## Query parameters

| Parameter | Applies to | Description |
|---|---|---|
| `namespace` | `inventory`, `workloads` | Restrict workloads to one namespace |
| `workloadType` | `inventory`, `workloads` | `DEPLOYMENT`, `STATEFULSET`, `DAEMONSET`, `POD`, `JOB`, `CRONJOB` or `DEPLOYMENTCONFIG`. Case-insensitive; the Kubernetes kind (e.g. `CronJob`) is also accepted. Anything else returns `400` |
| `refresh` | `inventory` | `true` discovers from the cluster, reconciles the cache and returns the live state. Default `false` |

On `/inventory` the filters only narrow the workload list: namespaces, datasources and the per-namespace
counts always describe the whole cluster.

## Inventory response

```json
{
  "timestamp": "2026-01-10T12:00:00Z",
  "fetch_duration_ms": 12,
  "source": "cache",
  "counts": {
    "total_namespaces": 1,
    "total_workloads": 1,
    "workloads_by_type": { "DEPLOYMENT": 1 },
    "total_datasources": 1,
    "datasources_by_type": { "PROMETHEUS": 1 },
    "total_pods": 2
  },
  "namespaces": [],
  "workloads": [],
  "datasources": []
}
```

- `source` is `cache` for the default read and `live` after `?refresh=true`.
- `cluster` (API server URL, Kubernetes version, OpenShift flag and version) is only present when
  `source` is `live`, because describing the cluster needs Kubernetes API calls and the cache path makes none.

## Errors

| Status | When |
|---|---|
| `400` | Unknown `workloadType` |
| `502` | `?refresh=true` and a discovery step failed. The cache is left untouched and nothing is purged |

Errors use the standard `ErrorResponse` body (`status`, `error`, `message`, `timestamp`).
