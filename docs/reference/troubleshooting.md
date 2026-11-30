# Troubleshooting

Where to look when a task fails:

- **Task logs in DevOps.** When the start fails, DevOps (from the release that records executor errors) stores the executor's error message, with its HTTP status, as the task log. When the run ends, the log holds the verification report and the agent job log.
- **Executor service log.** Every refused request is logged at `WARN` with the endpoint and the message, and an unexpected failure at `ERROR` with its stack trace. Each start, skipped rule, and verdict (with rule counts and errored rules) is logged at `INFO`. Set `quarkus.log.category."org.opendatamesh.platform.up.executor.blindata".level` to `DEBUG` to also trace each call to the Blindata agent.

| Symptom | Cause and fix |
|:--|:--|
| The service does not start: `<key>: required` or `must be ...` | Invalid configuration; the message names the key. See the [Configuration reference](configuration-reference.md). |
| Start fails with 400 `Unknown environment` | The task's `environment` parameter has no profile. Add `blindata.environments.<name>`. |
| Start fails with 400 `Data product version not found in the Registry` | The release tag sent by DevOps does not match the version's tag in the Registry. Set `dataProductVersion` in the task parameters. |
| Start fails with 400 `blocking rule(s) cannot run on the Blindata agent` | The descriptor has blocking rules the agent cannot run on the profile's platform. Rewrite them as suggested, or mark them non-blocking. See [Contract rules](contract-rules.md#what-the-agent-cannot-run). |
| 502 `refused the credentials of the environment profile` | The identity is not a Blindata user of the tenant, lacks `AGENTS_EDITOR` / `AGENTS_VIEWER`, or the API key is wrong. With OAuth2, check the Entra user `msazure:<oid>@<tid>` ([Blindata setup](blindata-setup.md)). |
| 502 `Cannot authenticate to the Blindata agent` | The OAuth2 token request failed: token URL, client id, scope, secret or certificate. |
| A rule is `ERROR` with `Table ... not found` or a permission error | The table is not deployed, or the agent's service account cannot read it. A blocking rule in `ERROR` fails the task. |
| Every rule is `ERROR` with a connection error | The connection name does not resolve in the agent for this tenant. Check `x-blindataConnectionName` and `connection-name-template`. |
| A rule is `FAILED` on a column with NULL values | `invalidValues` counts NULL as invalid; write a `sql` rule if NULL is allowed. |
| The task succeeded but its Results tab is empty | The DevOps service is not active in the executor; or DevOps is older than 2.0.1 and the task has no `activityName` / `taskName`; or, in the fallback, `ACTIVITY_NAME` / `TASK_NAME` are missing or wrong. The executor log says why; the report is in the task logs. |
| The executor log says `Cannot tell whether DevOps runs a task` with HTTP 404 | The DevOps address in the executor configuration is wrong. |
| The executor log says `DevOps did not accept run id ... HTTP 400: ... more than one RUNNING task` | Two executors use the same environment name with different agents, so two running tasks share the run id. Give each environment a unique name. |
| The DevOps activity stays `PENDING` | DevOps approves executions through the Notification service; start it and make sure DevOps is subscribed. |
| DevOps refuses the activity: `repository provider type is required` | DevOps requires `dataProductRepo.providerType` on every task; the executor ignores it. |
| Start fails with 400 `The descriptor of ... cannot be parsed` | The descriptor stored in the Registry is not a valid data product descriptor. Check the version's content. |
| The report says `the rules of table ... are not read` | The table's definition does not declare `specification: json-schema` with a 1.x version; the ODCS plugin only reads those. |
