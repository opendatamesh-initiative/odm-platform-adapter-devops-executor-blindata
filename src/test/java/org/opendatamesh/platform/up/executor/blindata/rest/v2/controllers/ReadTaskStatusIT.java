package org.opendatamesh.platform.up.executor.blindata.rest.v2.controllers;

import com.fasterxml.jackson.databind.JsonNode;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.opendatamesh.platform.up.executor.blindata.testsupport.ExecutorApi;
import org.opendatamesh.platform.up.executor.blindata.testsupport.Fixtures;
import org.opendatamesh.platform.up.executor.blindata.testsupport.RemoteStub;
import org.opendatamesh.platform.up.executor.blindata.testsupport.RemoteStubResource;

import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
@QuarkusTestResource(RemoteStubResource.class)
class ReadTaskStatusIT {

    private static final String ACTIVITIES = "/api/v2/pp/devops/activities";
    private static final String RESULTS = ACTIVITIES + "/tasks/results";
    private static final Map<String, Integer> ALL_PASS = Map.of(
            "sales - orders - orders_not_empty", 100, "sales - orders - orders_latest_partition", 100,
            "sales - orders - order_id_not_null", 100, "sales - orders - order_id_unique", 100,
            "sales - orders - status_valid", 100);

    private RemoteStub stub;

    @BeforeEach
    void startJob() {
        stub = RemoteStubResource.stub();
        stub.reset();
        ExecutorApi.start("dev", "v1.2.0").then().statusCode(200);
    }

    /** Scenario: while the agent job runs, the status is RUNNING and nothing is posted to DevOps. */
    @Test
    void whenTheJobRunsThenRunning() {
        stub.history("RUNNING", Map.of(), Map.of());

        ExecutorApi.run("status", "dev:42").then().statusCode(200)
                .body("status", equalTo("RUNNING")).body("providerRunId", equalTo("dev:42"));
        assertTrue(stub.requests("POST", RESULTS).isEmpty());
    }

    /**
     * Scenario (BDMD-5836): every rule passes → SUCCEEDED, and the report is posted to the task's results by run id
     *   Given DevOps runs a task of the orders data product under run id "dev:42"
     *   Then the post carries providerRunId "dev:42" and no other address
     */
    @Test
    void whenAllRulesPassThenSucceededAndTheReportIsPostedByRunId() {
        stub.history("SUCCESS", ALL_PASS, Map.of());

        ExecutorApi.run("status", "dev:42").then().statusCode(200).body("status", equalTo("SUCCEEDED"));

        String search = stub.lastRequest("GET", ACTIVITIES).pathWithQuery();
        assertTrue(search.contains("taskProviderRunId=dev%3A42"), search);
        assertTrue(search.contains("dataProductFqn="), search);
        assertEquals(1, stub.requests("POST", RESULTS).size());
        JsonNode post = stub.lastRequest("POST", RESULTS).json();
        assertEquals("dev:42", post.get("providerRunId").asText());
        assertFalse(post.has("dataProductFqn"));
        assertFalse(post.has("activityName"));
        assertFalse(post.has("taskName"));
    }

    /**
     * Scenario (BDMD-5836): the task running under the run id belongs to another data product → never posted by run id
     *   Given another executor, with an environment also named "dev", runs a task of another product under "dev:42"
     *   And the task params name activity "deploy-dev" and task "verify-contract"
     *   Then the report is posted only by name, to the orders task
     */
    @Test
    void whenTheRunIdBelongsToAnotherProductThenTheReportIsPostedByNameOnly() {
        stub.devOpsTask("urn:dpds:acme:dataproducts:invoices:1", "dev:42", "RUNNING");
        stub.history("SUCCESS", ALL_PASS, Map.of());

        ExecutorApi.run("status", "dev:42").then().statusCode(200).body("status", equalTo("SUCCEEDED"));

        List<RemoteStub.Recorded> posts = stub.requests("POST", RESULTS);
        assertEquals(1, posts.size());
        JsonNode byName = posts.get(0).json();
        assertFalse(byName.has("providerRunId"));
        assertEquals(Fixtures.ORDERS_FQN, byName.get("dataProductFqn").asText());
        assertEquals("v1.2.0", byName.get("dataProductVersionTag").asText());
        assertEquals("deploy-dev", byName.get("activityName").asText());
        assertEquals("verify-contract", byName.get("taskName").asText());
    }

    /** Scenario (BDMD-5836): no task of the product under the run id and no names → nothing is posted. */
    @Test
    void whenTheTaskHasNoNamesAndDevOpsRunsNoTaskUnderTheRunIdThenNothingIsPosted() {
        stub.reset();
        ExecutorApi.startWithoutNames("dev", "v1.2.0").then().statusCode(200);
        stub.devOpsTask(Fixtures.ORDERS_FQN, "dev:42", "SUCCEEDED");
        stub.history("SUCCESS", ALL_PASS, Map.of());

        ExecutorApi.run("status", "dev:42").then().statusCode(200).body("status", equalTo("SUCCEEDED"));

        assertTrue(stub.requests("POST", RESULTS).isEmpty());
    }

    /**
     * Scenario (BDMD-5836): DevOps answers 400 to the run id (older than 2.0.1, or ambiguous) → posted again by name
     *   Then a second post addresses the task by data product, version tag, activity and task name
     */
    @Test
    void whenDevOpsRefusesTheRunIdWith400ThenTheReportIsPostedByName() {
        stub.reply("POST", RESULTS, 400, "{\"message\":\"Data product FQN is required\"}");
        stub.history("SUCCESS", ALL_PASS, Map.of());

        ExecutorApi.run("status", "dev:42").then().statusCode(200).body("status", equalTo("SUCCEEDED"));

        List<RemoteStub.Recorded> posts = stub.requests("POST", RESULTS);
        assertEquals(2, posts.size());
        assertEquals("dev:42", posts.get(0).json().get("providerRunId").asText());
        assertEquals("deploy-dev", posts.get(1).json().get("activityName").asText());
    }

    /**
     * Scenario: a blocking rule fails although the agent job succeeded → FAILED, with the per-rule report in DevOps
     *   Given the agent job ended SUCCESS with score 0 on blocking rule "order_id_not_null"
     *   Then the status is FAILED
     *   And the report posted to DevOps says FAILED, with one blocking failure and the rule outcome
     */
    @Test
    void whenABlockingRuleFailsThenFailedAndTheReportSaysWhy() throws Exception {
        Map<String, Integer> scores = new java.util.HashMap<>(ALL_PASS);
        scores.put("sales - orders - order_id_not_null", 0);
        stub.history("SUCCESS", scores, Map.of());

        ExecutorApi.run("status", "dev:42").then().statusCode(200).body("status", equalTo("FAILED"));

        JsonNode report = Fixtures.JSON.readTree(stub.lastRequest("POST", RESULTS).json().at("/results/0/content").asText());
        assertEquals("FAILED", report.get("verdict").asText());
        assertEquals(1, report.at("/summary/failedBlocking").asInt());
        assertEquals(4, report.at("/summary/skipped").asInt());
        assertTrue(report.get("rules").toString().contains("\"outcome\":\"FAILED\""));
    }

    /** Scenario: a failed non-blocking rule does not fail the task. */
    @Test
    void whenOnlyANonBlockingRuleFailsThenSucceeded() {
        Map<String, Integer> scores = new java.util.HashMap<>(ALL_PASS);
        scores.put("sales - orders - order_id_unique", 0);
        stub.history("WARNING", scores, Map.of());

        ExecutorApi.run("status", "dev:42").then().statusCode(200).body("status", equalTo("SUCCEEDED"));
    }

    /** Scenario: an error row on a blocking rule (e.g. table not found) fails closed. */
    @Test
    void whenABlockingRuleErrorsThenFailed() {
        Map<String, Integer> scores = new java.util.HashMap<>(ALL_PASS);
        scores.remove("sales - orders - orders_not_empty");
        stub.history("SUCCESS", scores, Map.of("sales - orders - orders_not_empty", "Table sales.orders not found"));

        ExecutorApi.run("status", "dev:42").then().statusCode(200).body("status", equalTo("FAILED"));
    }

    /** Scenario: a stopped agent job is CANCELED; a crashed one is FAILED. */
    @Test
    void whenTheJobIsStoppedOrCrashedThenCanceledOrFailed() {
        stub.history("STOPPED", Map.of(), Map.of());
        ExecutorApi.run("status", "dev:42").then().statusCode(200).body("status", equalTo("CANCELED"));
        stub.history("ERROR", ALL_PASS, Map.of());
        ExecutorApi.run("status", "dev:42").then().statusCode(200).body("status", equalTo("FAILED"));
    }

    /** Scenario: a DevOps failure on the results post does not change the verdict, and is not retried by name. */
    @Test
    void whenDevOpsFailsOnTheResultsThenTheVerdictIsStillAnsweredAndNoRetry() {
        stub.reply("POST", RESULTS, 500, "{\"message\":\"database down\"}");
        stub.history("SUCCESS", ALL_PASS, Map.of());

        ExecutorApi.run("status", "dev:42").then().statusCode(200).body("status", equalTo("SUCCEEDED"));

        assertEquals(1, stub.requests("POST", RESULTS).size());
    }

    /** Scenario: malformed id → 400, unknown environment → 400, unknown job → 404. */
    @Test
    void whenTheRunIdIsWrongThenTheErrorFollowsTheContract() {
        ExecutorApi.run("status", "42").then().statusCode(400);
        ExecutorApi.run("status", "staging:42").then().statusCode(400);
        ExecutorApi.run("status", "dev:43").then().statusCode(404);
    }
}
