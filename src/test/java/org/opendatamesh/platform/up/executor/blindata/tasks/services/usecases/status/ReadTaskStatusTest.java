package org.opendatamesh.platform.up.executor.blindata.tasks.services.usecases.status;

import org.junit.jupiter.api.Test;
import org.opendatamesh.platform.up.executor.blindata.exceptions.BadRequestException;
import org.opendatamesh.platform.up.executor.blindata.exceptions.NotFoundException;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.AgentCheckResult;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.AgentRun;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.AgentRunStatus;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.BlindataCredentials;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.ContractRule;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.ContractRuleKind;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.EnvironmentProfile;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.Platform;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.ProviderRunId;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.RunStatus;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.VerificationContext;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.VerificationReport;
import org.opendatamesh.platform.up.executor.blindata.testsupport.Fixtures;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** BDMD-5755 decisions 6 and 7, BDMD-5836: status, verdict and the results post by run id, with fake ports. */
class ReadTaskStatusTest {

    private static final EnvironmentProfile DEV = new EnvironmentProfile("dev", "http://agent", "t", "{name}",
            Platform.GENERIC, new BlindataCredentials.ApiKey("u", "k"));
    private static final VerificationContext CONTEXT =
            new VerificationContext(Fixtures.ORDERS_FQN, "1.2.0", "v1.2.0", "dev", "deploy-dev", "verify-contract");

    private static final VerificationContext NO_NAMES =
            new VerificationContext(Fixtures.ORDERS_FQN, "1.2.0", "v1.2.0", "dev", null, null);
    private static final List<AgentCheckResult> PASS = List.of(new AgentCheckResult("a", 1.0, 1.0, 100, null));

    private final List<ProviderRunId> postedByRunId = new ArrayList<>();
    private final List<VerificationReport> postedByTaskName = new ArrayList<>();
    private RunStatus presented;

    /** Scenario: a running job is RUNNING and nothing is posted. */
    @Test
    void whenTheJobIsRunningThenRunningAndNoPost() {
        status("dev:7", Optional.of(run(AgentRunStatus.RUNNING, CONTEXT, List.of())), true, false);

        assertEquals(RunStatus.RUNNING, presented);
        assertTrue(postedByRunId.isEmpty());
        assertTrue(postedByTaskName.isEmpty());
    }

    /**
     * Scenario: an ended job with a failed blocking rule is FAILED and the report is posted first, by run id
     *   Given the agent job ended SUCCESS with score 0 on blocking rule "a"
     *   Then the report is posted to DevOps for run "dev:7" and the status is FAILED
     */
    @Test
    void whenTheJobEndedWithAFailedBlockingRuleThenTheReportIsPostedByRunIdAndFailed() {
        status("dev:7", Optional.of(run(AgentRunStatus.SUCCESS, CONTEXT, List.of(new AgentCheckResult("a", 1.0, 1.0, 0, null)))), true, false);

        assertEquals(RunStatus.FAILED, presented);
        assertEquals(List.of("dev:7"), postedByRunId.stream().map(ProviderRunId::value).toList());
        assertTrue(postedByTaskName.isEmpty());
    }

    /** Scenario (BDMD-5836): without activity and task names the report is still posted, by run id. */
    @Test
    void whenTheTaskParamsHaveNoNamesThenTheReportIsPostedByRunId() {
        status("dev:7", Optional.of(run(AgentRunStatus.SUCCESS, NO_NAMES, PASS)), true, false);

        assertEquals(RunStatus.SUCCEEDED, presented);
        assertEquals(1, postedByRunId.size());
    }

    /**
     * Scenario (BDMD-5836): DevOps has no RUNNING task with the run id → the report goes to the named task
     *   Given the check runs from the provisioning pipeline, whose DevOps task has another run id
     *   And the task params name activity "deploy-dev" and task "verify-contract"
     *   Then the report is posted to that task by name
     */
    @Test
    void whenDevOpsHasNoTaskWithTheRunIdThenTheReportGoesToTheNamedTask() {
        status("dev:7", Optional.of(run(AgentRunStatus.SUCCESS, CONTEXT, PASS)), false, false);

        assertEquals(RunStatus.SUCCEEDED, presented);
        assertEquals(1, postedByTaskName.size());
        assertEquals("verify-contract", postedByTaskName.get(0).context().taskName());
    }

    /** Scenario (BDMD-5836): no RUNNING task with the run id and no names → the report stays in the logs. */
    @Test
    void whenDevOpsHasNoTaskWithTheRunIdAndNoNamesThenNothingElseIsPosted() {
        status("dev:7", Optional.of(run(AgentRunStatus.SUCCESS, NO_NAMES, PASS)), false, false);

        assertEquals(RunStatus.SUCCEEDED, presented);
        assertTrue(postedByTaskName.isEmpty());
    }

    /** Scenario: a failing results post does not change the verdict. */
    @Test
    void whenTheResultsPostFailsThenTheVerdictIsStillAnswered() {
        status("dev:7", Optional.of(run(AgentRunStatus.SUCCESS, CONTEXT, PASS)), true, true);

        assertEquals(RunStatus.SUCCEEDED, presented);
    }

    /** Scenario: malformed id or unknown environment → 400; unknown job or foreign job → 404. */
    @Test
    void whenTheRunCannotBeFoundThenTheErrorFollowsTheContract() {
        assertThrows(BadRequestException.class, () -> status("7", Optional.empty(), true, false));
        assertThrows(BadRequestException.class, () -> status("prod:7", Optional.empty(), true, false));
        assertThrows(NotFoundException.class, () -> status("dev:7", Optional.empty(), true, false));
        assertThrows(NotFoundException.class, () -> status("dev:7", Optional.of(run(AgentRunStatus.SUCCESS, null, List.of())), true, false));
    }

    private void status(String runId, Optional<AgentRun> run, boolean runIdAccepted, boolean postFails) {
        new ReadTaskStatus(new ReadTaskStatusCommand(runId), (id, status) -> presented = status,
                environment -> "dev".equals(environment) ? Optional.of(DEV) : Optional.empty(),
                (profile, sequenceId) -> run,
                new ReadTaskStatusResultsOutboundPort() {
                    @Override
                    public boolean canPublish() {
                        return true;
                    }

                    @Override
                    public boolean publishByRunId(ProviderRunId id, VerificationReport report) {
                        if (postFails) {
                            throw new IllegalStateException("DevOps down");
                        }
                        if (runIdAccepted) {
                            postedByRunId.add(id);
                        }
                        return runIdAccepted;
                    }

                    @Override
                    public void publishByTaskName(VerificationReport report) {
                        postedByTaskName.add(report);
                    }
                }).execute();
    }

    private static AgentRun run(AgentRunStatus status, VerificationContext context, List<AgentCheckResult> rows) {
        ContractRule rule = new ContractRule("a", "a", "a", "port", "sales", "orders", null, "c", "library", true,
                ContractRuleKind.RULE, Fixtures.JSON.createObjectNode().put("type", "library").put("metric", "rowCount"));
        return new AgentRun(7, status, status.name(), Instant.EPOCH, null, context, List.of(rule), List.of(), rows);
    }
}
