# Rulesets

Only `diagnosis-evidence.yml` is loaded (see `validation.rulesets` in `agent.yaml`).

causa-app runs every listed ruleset on every answer and has no switch on `anomaly_type`. Causa's two
anomaly-specific rulesets therefore sit in `reference/` and are not loaded: wiring `oom-killed.yml` would fail every
GC diagnosis, and `gc-pause.yml` would fail every OOM diagnosis. They can be wired once the engine supports running a
ruleset only for a given `anomaly_type`.

Rulesets support only `output` and `signal` checks. Verdict rules are described at the top of `diagnosis-evidence.yml`.
