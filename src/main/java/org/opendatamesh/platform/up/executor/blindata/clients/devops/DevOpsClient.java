package org.opendatamesh.platform.up.executor.blindata.clients.devops;

import org.opendatamesh.platform.up.executor.blindata.tasks.model.VerificationReport;

import java.util.Optional;

/** ODM DevOps v2: the results of the task being run. DevOps accepts results only while the task is running. */
public interface DevOpsClient {

    /** True when the DevOps service is configured as active, so results can be posted. */
    boolean isActive();

    /** True when an activity of this data product has a RUNNING task with this provider run id. */
    boolean hasRunningTask(String providerRunId, String dataProductFqn);

    /**
     * Appends the report as a JSON result of the RUNNING task that has this provider run id.
     *
     * @return empty when DevOps took the report; otherwise why it did not accept the run id as the task's address
     *         (HTTP 404: no RUNNING task has it; HTTP 400: more than one has it, or a DevOps older than 2.0.1)
     */
    Optional<String> postResultsByRunId(String providerRunId, VerificationReport report);

    /** Appends the report as a JSON result of the task, addressed by data product, version tag, activity and task name. */
    void postResultsByTaskName(VerificationReport report);
}
