package org.opendatamesh.platform.up.executor.blindata.tasks.services.usecases.status;

import org.opendatamesh.platform.up.executor.blindata.tasks.model.AgentRun;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.ContractVerdict;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.EnvironmentProfile;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.ProviderRunId;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.ReportSummary;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.RuleOutcome;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.RuleReport;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.RunStatus;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.VerificationReport;
import org.opendatamesh.platform.up.executor.blindata.utils.usecases.UseCase;
import org.opendatamesh.platform.up.executor.blindata.utils.usecases.UseCaseException;
import org.opendatamesh.platform.up.executor.blindata.utils.usecases.UseCaseException.Reason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;

/**
 * Reads the verification job and answers its status. When the job has ended, the verdict comes from the rule outcomes
 * (not from the agent's run status), and the report is posted to DevOps before the terminal status is answered,
 * while the task is still RUNNING there. The report goes by run id to the task of this data product that DevOps runs
 * under the run id. When there is none (the fallback, where the provisioning task runs the check) or DevOps refuses
 * the run id (a DevOps older than 2.0.1), it goes to the task named by the activity and task names of the task
 * params, if they are set. A failed post never changes the verdict: the report stays in the task logs.
 */
class ReadTaskStatus implements UseCase {

    private static final Logger logger = LoggerFactory.getLogger(ReadTaskStatus.class);

    private final ReadTaskStatusCommand command;
    private final ReadTaskStatusPresenter presenter;
    private final ReadTaskStatusEnvironmentOutboundPort environmentPort;
    private final ReadTaskStatusAgentOutboundPort agentPort;
    private final ReadTaskStatusResultsOutboundPort resultsPort;

    ReadTaskStatus(ReadTaskStatusCommand command, ReadTaskStatusPresenter presenter,
                   ReadTaskStatusEnvironmentOutboundPort environmentPort, ReadTaskStatusAgentOutboundPort agentPort,
                   ReadTaskStatusResultsOutboundPort resultsPort) {
        this.command = command;
        this.presenter = presenter;
        this.environmentPort = environmentPort;
        this.agentPort = agentPort;
        this.resultsPort = resultsPort;
    }

    @Override
    public void execute() {
        try {
            ProviderRunId runId = parseRunId();
            AgentRun run = readRun(findProfile(runId), runId);
            VerificationReport report = ContractVerdict.evaluate(run);
            if (report.verdict().isTerminal()) {
                logVerdict(runId, report);
                publishReport(runId, report);
            } else {
                logger.debug("Run {} still running (agent status {})", runId.value(), run.rawStatus());
            }
            presenter.presentStatus(runId.value(), report.verdict());
        } catch (Exception e) {
            presenter.presentException(e);
        }
    }

    private static void logVerdict(ProviderRunId runId, VerificationReport report) {
        ReportSummary summary = report.summary();
        logger.info("Run {} of {} {} ended {} (agent status {}): {} rules, {} passed, {} failed, {} error, {} skipped, "
                        + "{} blocking failed or errored",
                runId.value(), report.context().dataProductFqn(), report.context().dataProductVersion(), report.verdict(),
                report.agentRunStatus(), summary.total(), summary.passed(), summary.failed(), summary.error(),
                summary.skipped(), summary.failedBlocking());
        for (String note : report.notes()) {
            logger.info("Run {}: {}", runId.value(), note);
        }
        for (RuleReport rule : report.rules()) {
            if (rule.outcome() == RuleOutcome.ERROR) {
                logger.warn("Run {}: rule {} ({}) errored: {}", runId.value(), rule.ruleId(), rule.port(), rule.error());
            } else if (rule.outcome() == RuleOutcome.FAILED) {
                logger.info("Run {}: rule {} ({}) failed{}", runId.value(), rule.ruleId(), rule.port(),
                        rule.blocking() ? " (blocking)" : "");
            }
        }
    }

    private ProviderRunId parseRunId() {
        return ProviderRunId.parse(command.providerRunId())
                .orElseThrow(() -> new UseCaseException(Reason.INVALID,
                        "providerRunId must be <environment>:<agent job sequence id>, got " + command.providerRunId()));
    }

    private EnvironmentProfile findProfile(ProviderRunId runId) {
        return environmentPort.findProfile(runId.environment())
                .orElseThrow(() -> new UseCaseException(Reason.INVALID,
                        "Unknown environment " + runId.environment() + " in providerRunId " + runId.value()));
    }

    private AgentRun readRun(EnvironmentProfile profile, ProviderRunId runId) {
        AgentRun run = agentPort.readRun(profile, runId.sequenceId())
                .orElseThrow(() -> new UseCaseException(Reason.NOT_FOUND,
                        "No job " + runId.sequenceId() + " on the Blindata agent of environment " + profile.name()));
        if (run.context() == null) {
            throw new UseCaseException(Reason.NOT_FOUND,
                    "Job " + runId.sequenceId() + " on the Blindata agent of environment " + profile.name()
                            + " is not a contract verification job");
        }
        return run;
    }

    private void publishReport(ProviderRunId runId, VerificationReport report) {
        if (!resultsPort.canPublish()) {
            return;
        }
        try {
            if (ownsRunningTask(runId, report) && postedByRunId(runId, report)) {
                return;
            }
            if (hasTaskName(report)) {
                resultsPort.publishByTaskName(report);
                logger.info("Report of run {} posted to DevOps task {} of activity {}", runId.value(),
                        report.context().taskName(), report.context().activityName());
            } else {
                logger.info("Report of run {} not posted to DevOps: no task to post it to by run id, and the task "
                        + "params name no activity and task; it stays in the task logs", runId.value());
            }
        } catch (Exception e) {
            logger.warn("Report of run {} not posted to DevOps, it stays in the task logs: {}", runId.value(), e.getMessage());
        }
    }

    /**
     * Only a RUNNING task of this data product may get the report by run id: another executor with an environment of
     * the same name can hand out the same run id. A failed search is not fatal: the names may still address the task.
     */
    private boolean ownsRunningTask(ProviderRunId runId, VerificationReport report) {
        String fqn = report.context().dataProductFqn();
        try {
            if (resultsPort.hasRunningTask(runId, fqn)) {
                return true;
            }
            logger.info("DevOps runs no task of {} under run id {}", fqn, runId.value());
        } catch (Exception e) {
            logger.warn("Cannot tell whether DevOps runs a task of {} under run id {}: {}", fqn, runId.value(), e.getMessage());
        }
        return false;
    }

    private boolean postedByRunId(ProviderRunId runId, VerificationReport report) {
        Optional<String> refusal = resultsPort.publishByRunId(runId, report);
        if (refusal.isEmpty()) {
            logger.info("Report of run {} posted to DevOps by run id", runId.value());
            return true;
        }
        logger.warn("DevOps did not accept run id {} as the task's address: {}", runId.value(), refusal.get());
        return false;
    }

    private static boolean hasTaskName(VerificationReport report) {
        return report.context().activityName() != null && report.context().taskName() != null;
    }
}
