package org.opendatamesh.platform.up.executor.blindata.tasks.services.usecases.status;

import org.opendatamesh.platform.up.executor.blindata.clients.devops.DevOpsClient;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.ProviderRunId;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.VerificationReport;

import java.util.Optional;

class ReadTaskStatusResultsOutboundPortImpl implements ReadTaskStatusResultsOutboundPort {

    private final DevOpsClient devOps;

    ReadTaskStatusResultsOutboundPortImpl(DevOpsClient devOps) {
        this.devOps = devOps;
    }

    @Override
    public boolean canPublish() {
        return devOps.isActive();
    }

    @Override
    public boolean hasRunningTask(ProviderRunId runId, String dataProductFqn) {
        return devOps.hasRunningTask(runId.value(), dataProductFqn);
    }

    @Override
    public Optional<String> publishByRunId(ProviderRunId runId, VerificationReport report) {
        return devOps.postResultsByRunId(runId.value(), report);
    }

    @Override
    public void publishByTaskName(VerificationReport report) {
        devOps.postResultsByTaskName(report);
    }
}
