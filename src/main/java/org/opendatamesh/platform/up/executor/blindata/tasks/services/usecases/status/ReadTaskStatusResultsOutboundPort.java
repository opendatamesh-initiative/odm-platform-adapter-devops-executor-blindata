package org.opendatamesh.platform.up.executor.blindata.tasks.services.usecases.status;

import org.opendatamesh.platform.up.executor.blindata.tasks.model.ProviderRunId;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.VerificationReport;

import java.util.Optional;

interface ReadTaskStatusResultsOutboundPort {

    /** True when the task results can be posted to DevOps at all (service configured). */
    boolean canPublish();

    /** True when DevOps runs a task of this data product under this run id, so the run id addresses it safely. */
    boolean hasRunningTask(ProviderRunId runId, String dataProductFqn);

    /**
     * Posts the report as a result of the RUNNING task that has this run id.
     *
     * @return empty when DevOps took it; otherwise why DevOps did not accept the run id as the task's address
     */
    Optional<String> publishByRunId(ProviderRunId runId, VerificationReport report);

    /** Posts the report to the task named by the activity and task names of the report's context. */
    void publishByTaskName(VerificationReport report);
}
