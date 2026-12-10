package org.sfa.volunteer.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import lombok.extern.slf4j.Slf4j;
import org.sfa.volunteer.VolunteerApplication;
import org.sfa.volunteer.dto.common.SaayamResponse;
import org.sfa.volunteer.dto.common.SaayamStatusCode;
import org.sfa.volunteer.dto.request.CreateMeetingRequest;
import org.sfa.volunteer.dto.response.MeetingResponse;
import org.sfa.volunteer.service.ZoomService;
import org.sfa.volunteer.util.Cors;
import org.sfa.volunteer.util.MessageSourceUtil;
import org.sfa.volunteer.util.ResponseBuilder;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * POST /0.0.1/meetings (ba#80): creates a Zoom meeting, saves it to meetings and
 * meeting_participants, and emails the invite. Lambda entry point; same pattern as the
 * organization handlers (Spring started once per cold start, without a web server).
 */
@Slf4j
public class CreateMeetingHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String ALLOWED_METHODS = "POST,OPTIONS";
    private static final String OPTIONS_METHOD = "OPTIONS";
    private static final String BODY_REQUIRED_MESSAGE = "Request body is required";
    private static final String INVALID_BODY_MESSAGE = "Invalid request body";
    private static final String INVALID_REFERENCE_MESSAGE =
            "One or more values are invalid or refer to records that don't exist";
    private static final String SERIALIZATION_FAILURE_BODY = "{\"message\":\"Failed to serialize error response\"}";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    private static volatile ApplicationContext springContext;

    private final ZoomService zoomService;
    private final ResponseBuilder responseBuilder;
    private final MessageSourceUtil messageSourceUtil;

    public CreateMeetingHandler() {
        this(bean(ZoomService.class), bean(ResponseBuilder.class), bean(MessageSourceUtil.class));
    }

    CreateMeetingHandler(ZoomService zoomService, ResponseBuilder responseBuilder,
                         MessageSourceUtil messageSourceUtil) {
        this.zoomService = zoomService;
        this.responseBuilder = responseBuilder;
        this.messageSourceUtil = messageSourceUtil;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        APIGatewayProxyResponseEvent response = new APIGatewayProxyResponseEvent()
                .withHeaders(Cors.headers(ALLOWED_METHODS));

        if (OPTIONS_METHOD.equalsIgnoreCase(event.getHttpMethod())) {
            return response.withStatusCode(HttpStatus.NO_CONTENT.value());
        }

        try {
            CreateMeetingRequest request = readBody(event);
            MeetingResponse meeting = zoomService.createMeeting(request);
            SaayamResponse<MeetingResponse> body = responseBuilder.buildSuccessResponse(SaayamStatusCode.SUCCESS, meeting);
            return response.withStatusCode(HttpStatus.OK.value()).withBody(OBJECT_MAPPER.writeValueAsString(body));
        } catch (IllegalArgumentException e) {
            // Missing/invalid fields, unknown host or attendee, meeting crossing midnight.
            return error(response, HttpStatus.BAD_REQUEST, SaayamStatusCode.BAD_REQUEST, e.getMessage());
        } catch (JsonProcessingException e) {
            log.warn("Invalid meeting request body: {}", e.getOriginalMessage());
            return error(response, HttpStatus.BAD_REQUEST, SaayamStatusCode.BAD_REQUEST, INVALID_BODY_MESSAGE);
        } catch (DataIntegrityViolationException e) {
            log.warn("Meeting request rejected by a database constraint");
            return error(response, HttpStatus.BAD_REQUEST, SaayamStatusCode.BAD_REQUEST, INVALID_REFERENCE_MESSAGE);
        } catch (Exception e) {
            log.error("Meeting request failed", e);
            String msg = messageSourceUtil.getMessage(SaayamStatusCode.INTERNAL_SERVER_ERROR.getCode(), null);
            return error(response, HttpStatus.INTERNAL_SERVER_ERROR, SaayamStatusCode.INTERNAL_SERVER_ERROR, msg);
        }
    }

    private static CreateMeetingRequest readBody(APIGatewayProxyRequestEvent event) throws JsonProcessingException {
        String body = event.getBody();
        if (body != null && Boolean.TRUE.equals(event.getIsBase64Encoded())) {
            body = new String(Base64.getDecoder().decode(body), StandardCharsets.UTF_8);
        }
        if (body == null || body.isBlank()) {
            throw new IllegalArgumentException(BODY_REQUIRED_MESSAGE);
        }
        CreateMeetingRequest request = OBJECT_MAPPER.readValue(body, CreateMeetingRequest.class);
        Set<ConstraintViolation<CreateMeetingRequest>> violations = VALIDATOR.validate(request);
        if (!violations.isEmpty()) {
            throw new IllegalArgumentException(violations.stream()
                    .map(v -> v.getPropertyPath() + " " + v.getMessage())
                    .sorted()
                    .collect(Collectors.joining("; ")));
        }
        return request;
    }

    private APIGatewayProxyResponseEvent error(APIGatewayProxyResponseEvent response, HttpStatus status,
                                               SaayamStatusCode code, String message) {
        SaayamResponse<Void> errorResponse = responseBuilder.buildErrorResponse(status.value(), code, message);
        try {
            return response.withStatusCode(status.value()).withBody(OBJECT_MAPPER.writeValueAsString(errorResponse));
        } catch (JsonProcessingException e) {
            return response.withStatusCode(status.value()).withBody(SERIALIZATION_FAILURE_BODY);
        }
    }

    private static <T> T bean(Class<T> type) {
        ApplicationContext ctx = springContext;
        if (ctx == null) {
            synchronized (CreateMeetingHandler.class) {
                if (springContext == null) {
                    var application = new SpringApplicationBuilder(VolunteerApplication.class)
                            .web(WebApplicationType.NONE)
                            .properties(
                                    "spring.main.web-application-type=none",
                                    "spring.autoconfigure.exclude=org.springframework.cloud.function.serverless.web.ServerlessAutoConfiguration"
                            )
                            .build();
                    // The servlet initializer logs the process environment and is unnecessary here.
                    application.setInitializers(application.getInitializers().stream()
                            .filter(initializer -> !(initializer instanceof
                                    com.amazonaws.serverless.proxy.spring.AwsSpringWebRuntimeInitializer))
                            .toList());
                    springContext = application.run();
                }
                ctx = springContext;
            }
        }
        return ctx.getBean(type);
    }
}
