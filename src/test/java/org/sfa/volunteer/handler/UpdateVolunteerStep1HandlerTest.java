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
import org.sfa.volunteer.dto.request.VolunteerRequest;
import org.sfa.volunteer.dto.response.VolunteerResponse;
import org.sfa.volunteer.dto.response.UserIdResponse;
import org.sfa.volunteer.dto.response.WizardProgressResponse;
import org.sfa.volunteer.exception.UserNotFoundException;
import org.sfa.volunteer.service.UserService;
import org.sfa.volunteer.service.VolunteerService;
import org.sfa.volunteer.util.MessageSourceUtil;
import org.sfa.volunteer.util.ResponseBuilder;
import org.springframework.dao.DataIntegrityViolationException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UpdateVolunteerStep1HandlerTest {

    private static final String USER_ID = "SID-123";
    private static final String EMAIL = "owner@example.org";
    private static final String BODY = "{\"step\":1,\"userId\":\"SID-123\",\"termsAndConditions\":true}";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Mock
    private VolunteerService volunteerService;
    @Mock
    private UserService userService;
    @Mock
    private MessageSourceUtil messageSourceUtil;

    private UpdateVolunteerStep1Handler handler;

    @BeforeEach
    void setUp() {
        lenient().when(messageSourceUtil.getMessage(anyString(), any())).thenReturn("message");
        handler = new UpdateVolunteerStep1Handler(volunteerService, userService,
                new ResponseBuilder(messageSourceUtil), messageSourceUtil);
        lenient().when(userService.userExists(USER_ID)).thenReturn(true);
        lenient().when(userService.isEmailOwnedByUser(USER_ID, EMAIL)).thenReturn(true);
        lenient().when(volunteerService.saveVolunteerStep1(any())).thenReturn(
                VolunteerResponse.builder().id(USER_ID).userId(USER_ID).termsAndConditions(true).build());
    }

    private static APIGatewayProxyRequestEvent request(String method, String body, String email) {
        var context = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        if (email != null) {
            context.setAuthorizer(Map.of("claims", Map.of("email", email)));
        }
        return new APIGatewayProxyRequestEvent().withHttpMethod(method).withBody(body).withRequestContext(context);
    }

    private static APIGatewayProxyRequestEvent post(String body) {
        return request("POST", body, EMAIL);
    }

    private static JsonNode json(APIGatewayProxyResponseEvent response) throws Exception {
        return MAPPER.readTree(response.getBody());
    }

    private static void assertCors(APIGatewayProxyResponseEvent response) {
        assertThat(response.getHeaders()).containsEntry("Access-Control-Allow-Origin", "*");
    }

    @Test
    void savesStepOneForOwner() throws Exception {
        APIGatewayProxyResponseEvent response = handler.handleRequest(post(BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertCors(response);
        assertThat(json(response).path("data").path("userId").asText()).isEqualTo(USER_ID);
        verify(volunteerService).saveVolunteerStep1(
                VolunteerRequest.builder().step(1).userId(USER_ID).termsAndConditions(true).build());
    }

    @Test
    void acceptsBase64EncodedBody() {
        String encoded = Base64.getEncoder().encodeToString(BODY.getBytes(StandardCharsets.UTF_8));
        APIGatewayProxyRequestEvent event = post(encoded).withIsBase64Encoded(true);

        assertThat(handler.handleRequest(event, null).getStatusCode()).isEqualTo(200);
    }

    @Test
    void answersPreflightWithCors() {
        APIGatewayProxyResponseEvent response = handler.handleRequest(request("OPTIONS", null, null), null);

        assertThat(response.getStatusCode()).isEqualTo(204);
        assertCors(response);
        verifyNoInteractions(volunteerService);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "not json",
            "{\"step\":1,\"termsAndConditions\":true}",
            "{\"step\":2,\"userId\":\"SID-123\",\"termsAndConditions\":true}",
            "{\"userId\":\"SID-123\",\"termsAndConditions\":true}",
            "{\"step\":1,\"userId\":\"SID-123\",\"termsAndConditions\":false}",
            "{\"step\":1,\"userId\":\"SID-123\"}"
    })
    void rejectsInvalidBodyWith400(String body) {
        APIGatewayProxyResponseEvent response = handler.handleRequest(post(body), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertCors(response);
        verifyNoInteractions(volunteerService);
    }

    @Test
    void rejectsSignedOutCallerWith401() {
        APIGatewayProxyResponseEvent response = handler.handleRequest(request("POST", BODY, null), null);

        assertThat(response.getStatusCode()).isEqualTo(401);
        assertCors(response);
        verifyNoInteractions(volunteerService);
    }

    @Test
    void rejectsOtherUsersIdWith403() {
        APIGatewayProxyResponseEvent response =
                handler.handleRequest(request("POST", BODY, "someone.else@example.org"), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
        assertCors(response);
        verifyNoInteractions(volunteerService);
    }

    @Test
    void returns404WhenUserMissing() {
        when(userService.userExists(USER_ID)).thenReturn(false);

        APIGatewayProxyResponseEvent response = handler.handleRequest(post(BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(404);
        assertCors(response);
        verifyNoInteractions(volunteerService);
    }

    @Test
    void returns500WithCorsOnUnexpectedError() {
        when(volunteerService.saveVolunteerStep1(any())).thenThrow(new IllegalStateException("db down"));

        APIGatewayProxyResponseEvent response = handler.handleRequest(post(BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(500);
        assertCors(response);
    }

    @Test
    void rejectsUnsupportedMethodWith405() {
        APIGatewayProxyResponseEvent response = handler.handleRequest(request("DELETE", null, EMAIL), null);

        assertThat(response.getStatusCode()).isEqualTo(405);
        assertCors(response);
        verifyNoInteractions(volunteerService);
    }

    // GET: wizard progress in the webapp's documented shape (webapp issue #1756)

    private static APIGatewayProxyRequestEvent get(Map<String, String> query, String email) {
        return request("GET", null, email).withQueryStringParameters(query);
    }

    private static WizardProgressResponse progress(int step) {
        return new WizardProgressResponse(USER_ID, step, step >= 4, step == 0 ? null : "2026-12-11T23:03:36Z");
    }

    @Test
    void returnsProgressForSignedInUserWithoutUserId() throws Exception {
        when(userService.getUserIdByEmail(EMAIL)).thenReturn(new UserIdResponse(USER_ID));
        when(userService.getWizardProgress(USER_ID)).thenReturn(progress(1));

        APIGatewayProxyResponseEvent response = handler.handleRequest(get(null, EMAIL), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertCors(response);
        assertThat(response.getHeaders().get("Access-Control-Allow-Methods")).contains("GET");
        JsonNode data = json(response).path("data");
        assertThat(data.path("userId").asText()).isEqualTo(USER_ID);
        assertThat(data.path("lastCompletedStep").asInt()).isEqualTo(1);
        assertThat(data.path("isCompleted").asBoolean()).isFalse();
        assertThat(data.path("lastUpdatedAt").asText()).isEqualTo("2026-12-11T23:03:36Z");
        verifyNoInteractions(volunteerService);
    }

    @Test
    void returnsStepZeroNot404WhenNotStarted() throws Exception {
        when(userService.getUserIdByEmail(EMAIL)).thenReturn(new UserIdResponse(USER_ID));
        when(userService.getWizardProgress(USER_ID)).thenReturn(progress(0));

        APIGatewayProxyResponseEvent response = handler.handleRequest(get(null, EMAIL), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(json(response).path("data").path("lastCompletedStep").asInt()).isZero();
        assertThat(json(response).path("data").path("lastUpdatedAt").isNull()).isTrue();
    }

    @Test
    void returnsProgressForOwnUserIdWhenGiven() throws Exception {
        when(userService.getWizardProgress(USER_ID)).thenReturn(progress(4));

        APIGatewayProxyResponseEvent response = handler.handleRequest(get(Map.of("userId", USER_ID), EMAIL), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(json(response).path("data").path("isCompleted").asBoolean()).isTrue();
    }

    @Test
    void acceptsUserIdAsPathParameter() {
        when(userService.getWizardProgress(USER_ID)).thenReturn(progress(1));

        APIGatewayProxyRequestEvent event = request("GET", null, EMAIL).withPathParameters(Map.of("userId", USER_ID));

        assertThat(handler.handleRequest(event, null).getStatusCode()).isEqualTo(200);
    }

    @Test
    void rejectsSignedOutProgressWith401() {
        APIGatewayProxyResponseEvent response = handler.handleRequest(get(null, null), null);

        assertThat(response.getStatusCode()).isEqualTo(401);
        assertCors(response);
    }

    @Test
    void rejectsOtherUsersProgressWith403() {
        APIGatewayProxyResponseEvent response =
                handler.handleRequest(get(Map.of("userId", USER_ID), "someone.else@example.org"), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
        assertCors(response);
    }

    @Test
    void returns404WithoutEchoingEmailWhenSignedInUserHasNoRecord() throws Exception {
        when(userService.getUserIdByEmail(EMAIL)).thenThrow(new UserNotFoundException(EMAIL));

        APIGatewayProxyResponseEvent response = handler.handleRequest(get(null, EMAIL), null);

        assertThat(response.getStatusCode()).isEqualTo(404);
        assertCors(response);
        assertThat(response.getBody()).doesNotContain(EMAIL);
        assertThat(json(response).path("message").asText()).isEqualTo("No user account found for the signed-in user");
    }

    @Test
    void returns500WhenProgressReadFails() {
        when(userService.getUserIdByEmail(EMAIL)).thenReturn(new UserIdResponse(USER_ID));
        when(userService.getWizardProgress(USER_ID)).thenThrow(new IllegalStateException("db down"));

        APIGatewayProxyResponseEvent response = handler.handleRequest(get(null, EMAIL), null);

        assertThat(response.getStatusCode()).isEqualTo(500);
        assertCors(response);
    }

    @Test
    void retriesOnceWhenConcurrentFirstSubmitCreatedTheRecord() {
        when(volunteerService.saveVolunteerStep1(any()))
                .thenThrow(new DataIntegrityViolationException("duplicate key"))
                .thenReturn(VolunteerResponse.builder().id(USER_ID).userId(USER_ID).termsAndConditions(true).build());

        APIGatewayProxyResponseEvent response = handler.handleRequest(post(BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        verify(volunteerService, times(2)).saveVolunteerStep1(any());
    }

    @Test
    void returns500WhenRetryAlsoFails() {
        when(volunteerService.saveVolunteerStep1(any()))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        APIGatewayProxyResponseEvent response = handler.handleRequest(post(BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(500);
        assertCors(response);
        verify(volunteerService, times(2)).saveVolunteerStep1(any());
    }
}
