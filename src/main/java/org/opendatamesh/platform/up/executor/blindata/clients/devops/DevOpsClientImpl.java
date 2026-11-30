package org.opendatamesh.platform.up.executor.blindata.clients.devops;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.enterprise.context.ApplicationScoped;
import org.opendatamesh.platform.up.executor.blindata.config.BlindataProperties;
import org.opendatamesh.platform.up.executor.blindata.config.OdmServicesProperties;
import org.opendatamesh.platform.up.executor.blindata.exceptions.BadGatewayException;
import org.opendatamesh.platform.up.executor.blindata.exceptions.InternalException;
import org.opendatamesh.platform.up.executor.blindata.exceptions.client.ClientException;
import org.opendatamesh.platform.up.executor.blindata.exceptions.client.ClientFailures;
import org.opendatamesh.platform.up.executor.blindata.exceptions.client.ClientResourceMappingException;
import org.opendatamesh.platform.up.executor.blindata.tasks.model.VerificationReport;
import org.opendatamesh.platform.up.executor.blindata.utils.client.RestUtils;
import org.opendatamesh.platform.up.executor.blindata.utils.client.RestUtilsFactory;

import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;

@ApplicationScoped
public class DevOpsClientImpl implements DevOpsClient {

    private static final String ACTIVITIES = "/api/v2/pp/devops/activities";
    private static final String TASK_RESULTS = ACTIVITIES + "/tasks/results";
    private static final String RUNNING = "RUNNING";
    private static final int MAX_ERROR_CHARS = 300;
    private static final int BAD_REQUEST = 400;
    private static final int NOT_FOUND = 404;

    private final boolean active;
    private final String baseUrl;
    private final ObjectMapper objectMapper;
    private final VerificationReportJson reportJson;
    private final RestUtils rest;

    public DevOpsClientImpl(OdmServicesProperties odm, BlindataProperties blindata, ObjectMapper objectMapper) {
        this.active = odm.devopsService().active();
        this.baseUrl = odm.devopsService().address().map(DevOpsClientImpl::trimTrailingSlash).orElse("");
        this.objectMapper = objectMapper;
        this.reportJson = new VerificationReportJson(objectMapper);
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(blindata.agent().http().connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.rest = RestUtilsFactory.getRestUtils(httpClient, objectMapper);
    }

    @Override
    public boolean isActive() {
        return active;
    }

    @Override
    public boolean hasRunningTask(String providerRunId, String dataProductFqn) {
        String url = baseUrl + ACTIVITIES + "?dataProductFqn=" + encode(dataProductFqn)
                + "&taskProviderRunId=" + encode(providerRunId);
        JsonNode page;
        try {
            page = rest.genericGet(url, null, null, JsonNode.class);
        } catch (ClientException e) {
            throw new BadGatewayException("ODM DevOps failed to search the activities of " + dataProductFqn
                    + " for run " + providerRunId + ClientFailures.describe(e, MAX_ERROR_CHARS), e);
        } catch (ClientResourceMappingException e) {
            throw new BadGatewayException("ODM DevOps returned an unreadable response to the activity search", e);
        }
        return page != null && hasRunningTask(page.path("content"), providerRunId, dataProductFqn);
    }

    /** Checks the data product too: a DevOps that ignores a search filter must not widen the match. */
    private static boolean hasRunningTask(JsonNode activities, String providerRunId, String dataProductFqn) {
        for (JsonNode activity : activities) {
            if (dataProductFqn.equals(activity.path("dataProductFqn").asText(null))) {
                for (JsonNode task : activity.path("tasks")) {
                    if (providerRunId.equals(task.path("providerRunId").asText(null))
                            && RUNNING.equals(task.path("status").asText(null))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Override
    public Optional<String> postResultsByRunId(String providerRunId, VerificationReport report) {
        ObjectNode command = objectMapper.createObjectNode();
        command.put("providerRunId", providerRunId);
        try {
            post(command, report);
            return Optional.empty();
        } catch (ClientException e) {
            if (e.getCode() == NOT_FOUND || e.getCode() == BAD_REQUEST) {
                return Optional.of(refusal(e));
            }
            throw new BadGatewayException("ODM DevOps refused the results of run " + providerRunId
                    + ClientFailures.describe(e, MAX_ERROR_CHARS), e);
        }
    }

    @Override
    public void postResultsByTaskName(VerificationReport report) {
        ObjectNode command = objectMapper.createObjectNode();
        command.put("dataProductFqn", report.context().dataProductFqn());
        command.put("dataProductVersionTag", report.context().versionTag());
        command.put("activityName", report.context().activityName());
        command.put("taskName", report.context().taskName());
        try {
            post(command, report);
        } catch (ClientException e) {
            throw new BadGatewayException("ODM DevOps refused the results of task " + report.context().taskName()
                    + " of activity " + report.context().activityName() + ClientFailures.describe(e, MAX_ERROR_CHARS), e);
        }
    }

    private void post(ObjectNode command, VerificationReport report) {
        ObjectNode result = command.putArray("results").addObject();
        result.put("content", serialize(reportJson.toJson(report)));
        result.put("generatedAt", Instant.now().toString());
        try {
            rest.genericPost(baseUrl + TASK_RESULTS, null, command, JsonNode.class);
        } catch (ClientResourceMappingException e) {
            throw new BadGatewayException("ODM DevOps returned an unreadable response to the results post", e);
        }
    }

    private String serialize(ObjectNode report) {
        try {
            return objectMapper.writeValueAsString(report);
        } catch (JsonProcessingException e) {
            throw new InternalException("Cannot serialize the verification report", e);
        }
    }


    /** {@code HTTP 404: <body>}: the leading separator of {@link ClientFailures#describe} dropped. */
    private static String refusal(ClientException e) {
        return ClientFailures.describe(e, MAX_ERROR_CHARS).replaceFirst("^: ", "");
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static String trimTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
