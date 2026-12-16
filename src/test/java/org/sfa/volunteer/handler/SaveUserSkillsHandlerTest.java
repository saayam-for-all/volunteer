package org.sfa.volunteer.handler;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sfa.volunteer.dto.response.UserSkillsResponse;
import org.sfa.volunteer.exception.UserNotFoundException;
import org.sfa.volunteer.service.SkillsService;
import org.sfa.volunteer.util.MessageSourceUtil;
import org.sfa.volunteer.util.ResponseBuilder;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SaveUserSkillsHandlerTest {

    private static final String USER_ID = "SID-123";
    private static final String VALID_BODY = "{\"step\":3,\"userId\":\"SID-123\",\"catIds\":[\"1.1\",\"4.3\"]}";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Mock
    private SkillsService skillsService;
    @Mock
    private MessageSourceUtil messageSourceUtil;

    private SaveUserSkillsHandler handler;

    @BeforeEach
    void setUp() {
        lenient().when(messageSourceUtil.getMessage(anyString(), any())).thenReturn("message");
        handler = new SaveUserSkillsHandler(skillsService, new ResponseBuilder(messageSourceUtil), messageSourceUtil);
        lenient().when(skillsService.saveUserSkills(any())).thenReturn(savedResponse("1.1", "4.3"));
    }

    private static UserSkillsResponse savedResponse(String... catIds) {
        LinkedHashMap<String, org.sfa.volunteer.model.SkillLevel> levels = new LinkedHashMap<>();
        for (String id : catIds) levels.put(id, null);
        return new UserSkillsResponse(USER_ID, List.of(catIds), levels);
    }

    private static APIGatewayProxyRequestEvent put(String body) {
        return new APIGatewayProxyRequestEvent().withHttpMethod("PUT").withBody(body);
    }

    private static JsonNode json(APIGatewayProxyResponseEvent response) throws Exception {
        return MAPPER.readTree(response.getBody());
    }

    private static void assertCors(APIGatewayProxyResponseEvent response) {
        assertThat(response.getHeaders()).containsEntry("Access-Control-Allow-Origin", "*");
        assertThat(response.getHeaders()).containsEntry("Access-Control-Allow-Methods", "PUT,OPTIONS");
    }

    // ── Happy path ────────────────────────────────────────────────────────────

    @Test
    void returns200WithSavedSkills() throws Exception {
        APIGatewayProxyResponseEvent response = handler.handleRequest(put(VALID_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertCors(response);
        JsonNode body = json(response);
        assertThat(body.get("success").asBoolean()).isTrue();
        assertThat(body.at("/data/userId").asText()).isEqualTo(USER_ID);
        assertThat(body.at("/data/skills/0").asText()).isEqualTo("1.1");
        assertThat(body.at("/data/skills/1").asText()).isEqualTo("4.3");
    }

    @Test
    void decodesBase64Body() throws Exception {
        String encoded = Base64.getEncoder()
                .encodeToString(VALID_BODY.getBytes(StandardCharsets.UTF_8));

        APIGatewayProxyResponseEvent response = handler.handleRequest(
                put(encoded).withIsBase64Encoded(true), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(json(response).at("/data/skills/0").asText()).isEqualTo("1.1");
    }

    // ── CORS preflight ────────────────────────────────────────────────────────

    @Test
    void answersPreflightWithoutCallingService() {
        APIGatewayProxyResponseEvent response = handler.handleRequest(
                new APIGatewayProxyRequestEvent().withHttpMethod("OPTIONS"), null);

        assertThat(response.getStatusCode()).isEqualTo(204);
        assertCors(response);
        verifyNoInteractions(skillsService);
    }

    // ── 400 validation ────────────────────────────────────────────────────────

    @Test
    void rejectsMissingBody() throws Exception {
        APIGatewayProxyResponseEvent response = handler.handleRequest(put(null), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertCors(response);
        assertThat(json(response).get("message").asText()).isEqualTo("Request body is required");
        verifyNoInteractions(skillsService);
    }

    @Test
    void rejectsBlankBody() throws Exception {
        APIGatewayProxyResponseEvent response = handler.handleRequest(put("  "), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(json(response).get("message").asText()).isEqualTo("Request body is required");
        verifyNoInteractions(skillsService);
    }

    @Test
    void rejectsMalformedJson() throws Exception {
        APIGatewayProxyResponseEvent response = handler.handleRequest(put("{not json"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(json(response).get("message").asText()).isEqualTo("Invalid request body");
        verifyNoInteractions(skillsService);
    }

    @Test
    void rejectsMissingUserId() throws Exception {
        String body = "{\"step\":2,\"catIds\":[\"1.1\"]}";

        APIGatewayProxyResponseEvent response = handler.handleRequest(put(body), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(json(response).get("message").asText()).isEqualTo("userId is required");
        verifyNoInteractions(skillsService);
    }

    @Test
    void rejectsMissingStep() throws Exception {
        String body = "{\"userId\":\"SID-123\",\"catIds\":[\"1.1\"]}";

        APIGatewayProxyResponseEvent response = handler.handleRequest(put(body), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(json(response).get("message").asText()).isEqualTo("step must be 3");
        verifyNoInteractions(skillsService);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 0, 99})
    void rejectsWrongStep(int step) throws Exception {
        String body = "{\"step\":" + step + ",\"userId\":\"SID-123\",\"catIds\":[\"1.1\"]}";

        APIGatewayProxyResponseEvent response = handler.handleRequest(put(body), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(json(response).get("message").asText()).isEqualTo("step must be 3");
        verifyNoInteractions(skillsService);
    }

    @Test
    void delegates400FromService() throws Exception {
        when(skillsService.saveUserSkills(any()))
                .thenThrow(new IllegalArgumentException("Invalid category id: 1"));

        APIGatewayProxyResponseEvent response = handler.handleRequest(put(VALID_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(json(response).get("message").asText()).isEqualTo("Invalid category id: 1");
        assertCors(response);
    }

    // ── 404 ───────────────────────────────────────────────────────────────────

    @Test
    void returns404WhenUserNotFound() throws Exception {
        when(skillsService.saveUserSkills(any())).thenThrow(new UserNotFoundException(USER_ID));

        APIGatewayProxyResponseEvent response = handler.handleRequest(put(VALID_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(404);
        assertThat(json(response).get("success").asBoolean()).isFalse();
        assertCors(response);
    }

    // ── 500 ───────────────────────────────────────────────────────────────────

    @Test
    void returns500OnUnexpectedError() throws Exception {
        when(skillsService.saveUserSkills(any())).thenThrow(new IllegalStateException("db down"));

        APIGatewayProxyResponseEvent response = handler.handleRequest(put(VALID_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(500);
        assertThat(json(response).get("success").asBoolean()).isFalse();
        assertCors(response);
    }
}
