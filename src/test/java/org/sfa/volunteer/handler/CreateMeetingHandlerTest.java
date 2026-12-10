package org.sfa.volunteer.handler;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sfa.volunteer.dto.common.SaayamStatusCode;
import org.sfa.volunteer.dto.request.CreateMeetingRequest;
import org.sfa.volunteer.dto.response.MeetingResponse;
import org.sfa.volunteer.service.ZoomService;
import org.sfa.volunteer.util.MessageSourceUtil;
import org.sfa.volunteer.util.ResponseBuilder;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CreateMeetingHandlerTest {

    private static final String VALID_BODY = """
            {"topic":"Volunteer sync","startTime":"2099-01-15T10:00:00","durationMinutes":30,
             "hostUserId":"SID-00-000-000-001","attendeeEmails":["a@example.com"]}
            """;

    @Mock
    private ZoomService zoomService;

    @Mock
    private ResponseBuilder responseBuilder;

    @Mock
    private MessageSourceUtil messageSourceUtil;

    private CreateMeetingHandler handler() {
        return new CreateMeetingHandler(zoomService, responseBuilder, messageSourceUtil);
    }

    private static APIGatewayProxyRequestEvent post(String body) {
        return new APIGatewayProxyRequestEvent().withHttpMethod("POST").withBody(body);
    }

    @Test
    void options_returns204WithCorsHeaders() {
        APIGatewayProxyResponseEvent response = handler().handleRequest(
                new APIGatewayProxyRequestEvent().withHttpMethod("OPTIONS"), null);

        assertThat(response.getStatusCode()).isEqualTo(204);
        assertThat(response.getHeaders()).containsEntry("Access-Control-Allow-Methods", "POST,OPTIONS");
        verifyNoInteractions(zoomService);
    }

    @Test
    void validRequest_returns200AndCallsService() {
        MeetingResponse meeting = new MeetingResponse("123", "Volunteer sync", "join", "start", "pw",
                LocalDate.of(2099, 1, 15), LocalTime.of(10, 0), LocalTime.of(10, 30), 30,
                "SID-00-000-000-001", List.of("a@example.com"));
        when(zoomService.createMeeting(any(CreateMeetingRequest.class))).thenReturn(meeting);

        APIGatewayProxyResponseEvent response = handler().handleRequest(post(VALID_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        verify(responseBuilder).buildSuccessResponse(SaayamStatusCode.SUCCESS, meeting);
    }

    @Test
    void missingBody_returns400() {
        APIGatewayProxyResponseEvent response = handler().handleRequest(post(null), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        verify(responseBuilder).buildErrorResponse(400, SaayamStatusCode.BAD_REQUEST, "Request body is required");
        verifyNoInteractions(zoomService);
    }

    @Test
    void invalidJson_returns400() {
        APIGatewayProxyResponseEvent response = handler().handleRequest(post("{not json"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        verifyNoInteractions(zoomService);
    }

    @Test
    void missingFields_returns400WithoutCallingZoom() {
        APIGatewayProxyResponseEvent response = handler().handleRequest(post("{}"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        verify(responseBuilder).buildErrorResponse(eq(400), eq(SaayamStatusCode.BAD_REQUEST), anyString());
        verifyNoInteractions(zoomService);
    }

    @Test
    void serviceRejectsRequest_returns400() {
        when(zoomService.createMeeting(any(CreateMeetingRequest.class)))
                .thenThrow(new IllegalArgumentException("Meeting must start and end on the same day"));

        APIGatewayProxyResponseEvent response = handler().handleRequest(post(VALID_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        verify(responseBuilder).buildErrorResponse(400, SaayamStatusCode.BAD_REQUEST,
                "Meeting must start and end on the same day");
    }

    @Test
    void unexpectedFailure_returns500() {
        when(zoomService.createMeeting(any(CreateMeetingRequest.class)))
                .thenThrow(new IllegalStateException("Zoom token missing"));

        APIGatewayProxyResponseEvent response = handler().handleRequest(post(VALID_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(500);
        verify(responseBuilder).buildErrorResponse(anyInt(), eq(SaayamStatusCode.INTERNAL_SERVER_ERROR), any());
    }
}
