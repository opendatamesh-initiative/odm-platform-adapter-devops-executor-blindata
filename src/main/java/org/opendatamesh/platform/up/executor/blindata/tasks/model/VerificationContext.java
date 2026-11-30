package org.opendatamesh.platform.up.executor.blindata.tasks.model;

/**
 * What is being verified. {@code activityName} and {@code taskName} are optional: the report is posted to DevOps by
 * provider run id, and the names are the address used only when DevOps has no RUNNING task with that run id.
 */
public record VerificationContext(String dataProductFqn, String dataProductVersion, String versionTag,
                                  String environment, String activityName, String taskName) {
}
