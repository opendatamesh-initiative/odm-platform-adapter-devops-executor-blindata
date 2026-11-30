package org.opendatamesh.platform.up.executor.blindata.tasks.services.usecases.start;

/**
 * Start of a contract verification.
 *
 * @param versionTag         the release tag DevOps sends as {@code executorParameters.ref.name}
 * @param dataProductVersion optional version number; when present it wins over the tag
 * @param activityName       optional; with {@code taskName}, the task the report goes to when DevOps has no RUNNING
 *                           task with the run id (the fallback from the provisioning pipeline)
 */
public record StartTaskCommand(String dataProductFqn, String environment, String versionTag, String dataProductVersion,
                               String activityName, String taskName) {
}
