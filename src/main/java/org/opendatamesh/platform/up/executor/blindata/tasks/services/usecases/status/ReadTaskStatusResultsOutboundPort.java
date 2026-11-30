package org.opendatamesh.platform.up.executor.blindata.tasks.services.usecases.status;

import org.opendatamesh.platform.up.executor.blindata.tasks.model.ProviderRunId;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.VerificationReport;

interface ReadTaskStatusResultsOutboundPort {

    /** True when the task results can be posted to DevOps at all (service configured). */
    boolean canPublish();

    /**
     * Posts the report as a result of the RUNNING task that has this run id.
     *
     * @return false when DevOps does not accept the run id as the task's address
     */
    boolean publishByRunId(ProviderRunId runId, VerificationReport report);

    /** Posts the report to the task named by the activity and task names of the report's context. */
    void publishByTaskName(VerificationReport report);
}
