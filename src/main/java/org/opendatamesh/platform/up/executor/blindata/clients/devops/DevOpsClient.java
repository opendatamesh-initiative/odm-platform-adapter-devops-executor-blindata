package org.opendatamesh.platform.up.executor.blindata.clients.devops;

import org.opendatamesh.platform.up.executor.blindata.tasks.model.VerificationReport;

/** ODM DevOps v2: the results of the task being run. DevOps accepts results only while the task is running. */
public interface DevOpsClient {

    /** True when the DevOps service is configured as active, so results can be posted. */
    boolean isActive();

    /**
     * Appends the report as a JSON result of the RUNNING task that has this provider run id.
     *
     * @return false when DevOps does not accept the address: no RUNNING task has the run id (404), or DevOps refuses
     *         it (400: more than one RUNNING task has it, or a DevOps older than 2.0.1 that only knows names)
     */
    boolean postResultsByRunId(String providerRunId, VerificationReport report);

    /** Appends the report as a JSON result of the task, addressed by data product, version tag, activity and task name. */
    void postResultsByTaskName(VerificationReport report);
}
