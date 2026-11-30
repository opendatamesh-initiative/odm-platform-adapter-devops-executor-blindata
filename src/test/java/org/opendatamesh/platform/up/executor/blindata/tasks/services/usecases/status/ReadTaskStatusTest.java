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

    private final List<ProviderRunId> searchedRunIds = new ArrayList<>();
    private final List<ProviderRunId> postedByRunId = new ArrayList<>();
    private final List<VerificationReport> postedByTaskName = new ArrayList<>();
    private RunStatus presented;

    /** How the fake DevOps answers: whether it runs a task of the product under the run id, and the post outcome. */
    private boolean devOpsRunsTheTask = true;
    private boolean searchFails;
    private Optional<String> runIdRefusal = Optional.empty();
    private boolean postFails;

    /** Scenario: a running job is RUNNING and nothing is posted. */
    @Test
    void whenTheJobIsRunningThenRunningAndNoPost() {
        status("dev:7", Optional.of(run(AgentRunStatus.RUNNING, CONTEXT, List.of())));

        assertEquals(RunStatus.RUNNING, presented);
        assertTrue(searchedRunIds.isEmpty());
        assertTrue(postedByRunId.isEmpty());
        assertTrue(postedByTaskName.isEmpty());
    }

    /**
     * Scenario: an ended job with a failed blocking rule is FAILED and the report is posted first, by run id
     *   Given the agent job ended SUCCESS with score 0 on blocking rule "a"
     *   And DevOps runs a task of the data product under run id "dev:7"
     *   Then the report is posted to DevOps for run "dev:7" and the status is FAILED
     */
    @Test
    void whenTheJobEndedWithAFailedBlockingRuleThenTheReportIsPostedByRunIdAndFailed() {
        status("dev:7", Optional.of(run(AgentRunStatus.SUCCESS, CONTEXT, List.of(new AgentCheckResult("a", 1.0, 1.0, 0, null)))));

        assertEquals(RunStatus.FAILED, presented);
        assertEquals(List.of("dev:7"), postedByRunId.stream().map(ProviderRunId::value).toList());
        assertTrue(postedByTaskName.isEmpty());
    }

    /** Scenario (BDMD-5836): without activity and task names the report is still posted, by run id. */
    @Test
    void whenTheTaskParamsHaveNoNamesThenTheReportIsPostedByRunId() {
        status("dev:7", Optional.of(run(AgentRunStatus.SUCCESS, NO_NAMES, PASS)));

        assertEquals(RunStatus.SUCCEEDED, presented);
        assertEquals(1, postedByRunId.size());
    }

    /**
     * Scenario (BDMD-5836): DevOps runs no task of the data product under the run id → never posted by run id
     *   Given another executor's task of another data product may run under run id "dev:7"
     *   And the task params name activity "deploy-dev" and task "verify-contract"
     *   Then nothing is posted by run id, and the report goes to the named task
     */
    @Test
    void whenDevOpsRunsNoTaskOfTheProductUnderTheRunIdThenTheReportGoesToTheNamedTask() {
        devOpsRunsTheTask = false;
        status("dev:7", Optional.of(run(AgentRunStatus.SUCCESS, CONTEXT, PASS)));

        assertEquals(RunStatus.SUCCEEDED, presented);
        assertTrue(postedByRunId.isEmpty());
        assertEquals(1, postedByTaskName.size());
        assertEquals("verify-contract", postedByTaskName.get(0).context().taskName());
    }

    /** Scenario (BDMD-5836): no task of the product under the run id and no names → the report stays in the logs. */
    @Test
    void whenDevOpsRunsNoTaskOfTheProductAndNoNamesThenNothingIsPosted() {
        devOpsRunsTheTask = false;
        status("dev:7", Optional.of(run(AgentRunStatus.SUCCESS, NO_NAMES, PASS)));

        assertEquals(RunStatus.SUCCEEDED, presented);
        assertTrue(postedByRunId.isEmpty());
        assertTrue(postedByTaskName.isEmpty());
    }

    /** Scenario (BDMD-5836): DevOps refuses the run id (older than 2.0.1, or ambiguous) → the report goes by name. */
    @Test
    void whenDevOpsRefusesTheRunIdThenTheReportGoesToTheNamedTask() {
        runIdRefusal = Optional.of("HTTP 400: Data product FQN is required");
        status("dev:7", Optional.of(run(AgentRunStatus.SUCCESS, CONTEXT, PASS)));

        assertEquals(RunStatus.SUCCEEDED, presented);
        assertEquals(1, postedByTaskName.size());
    }

    /** Scenario (BDMD-5836): the DevOps activity search fails → no post by run id, but the names still work. */
    @Test
    void whenTheActivitySearchFailsThenTheReportGoesToTheNamedTask() {
        searchFails = true;
        status("dev:7", Optional.of(run(AgentRunStatus.SUCCESS, CONTEXT, PASS)));

        assertEquals(RunStatus.SUCCEEDED, presented);
        assertTrue(postedByRunId.isEmpty());
        assertEquals(1, postedByTaskName.size());
    }

    /** Scenario: a failing results post does not change the verdict. */
    @Test
    void whenTheResultsPostFailsThenTheVerdictIsStillAnswered() {
        postFails = true;
        status("dev:7", Optional.of(run(AgentRunStatus.SUCCESS, CONTEXT, PASS)));

        assertEquals(RunStatus.SUCCEEDED, presented);
    }

    /** Scenario: malformed id or unknown environment → 400; unknown job or foreign job → 404. */
    @Test
    void whenTheRunCannotBeFoundThenTheErrorFollowsTheContract() {
        assertThrows(BadRequestException.class, () -> status("7", Optional.empty()));
        assertThrows(BadRequestException.class, () -> status("prod:7", Optional.empty()));
        assertThrows(NotFoundException.class, () -> status("dev:7", Optional.empty()));
        assertThrows(NotFoundException.class, () -> status("dev:7", Optional.of(run(AgentRunStatus.SUCCESS, null, List.of()))));
    }

    private void status(String runId, Optional<AgentRun> run) {
        new ReadTaskStatus(new ReadTaskStatusCommand(runId), (id, status) -> presented = status,
                environment -> "dev".equals(environment) ? Optional.of(DEV) : Optional.empty(),
                (profile, sequenceId) -> run,
                new ReadTaskStatusResultsOutboundPort() {
                    @Override
                    public boolean canPublish() {
                        return true;
                    }

                    @Override
                    public boolean hasRunningTask(ProviderRunId id, String dataProductFqn) {
                        searchedRunIds.add(id);
                        if (searchFails) {
                            throw new IllegalStateException("DevOps search down");
                        }
                        return devOpsRunsTheTask;
                    }

                    @Override
                    public Optional<String> publishByRunId(ProviderRunId id, VerificationReport report) {
                        if (postFails) {
                            throw new IllegalStateException("DevOps down");
                        }
                        if (runIdRefusal.isEmpty()) {
                            postedByRunId.add(id);
                        }
                        return runIdRefusal;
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
