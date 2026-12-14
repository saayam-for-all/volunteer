package org.sfa.volunteer.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.extern.slf4j.Slf4j;
import org.sfa.volunteer.VolunteerApplication;
import org.sfa.volunteer.dto.common.SaayamResponse;
import org.sfa.volunteer.dto.common.SaayamStatusCode;
import org.sfa.volunteer.dto.request.VolunteerRequest;
import org.sfa.volunteer.dto.response.VolunteerResponse;
import org.sfa.volunteer.dto.response.WizardProgressResponse;
import org.sfa.volunteer.exception.UserNotFoundException;
import org.sfa.volunteer.service.UserService;
import org.sfa.volunteer.service.VolunteerService;
import org.sfa.volunteer.util.Cors;
import org.sfa.volunteer.util.MessageSourceUtil;
import org.sfa.volunteer.util.ResponseBuilder;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

/**
 * Step 1 (terms and conditions) of the "Become a Volunteer" wizard, plus wizard progress.
 * <ul>
 *   <li>POST (or PUT) /v1/volunteer/VolunteerStep1 saves Step 1.
 *       Body: {"step": 1, "userId": "SID-...", "termsAndConditions": true}</li>
 *   <li>GET /v1/volunteer/getVolunteerWizardProgress returns the signed-in user's progress, so the
 *       wizard can resume (contract from webapp issue #1756). The user comes from the login token;
 *       no userId is needed. Data: {"userId", "lastCompletedStep" (0 = not started),
 *       "isCompleted", "lastUpdatedAt"}. An optional ?userId= must belong to the signed-in user.</li>
 * </ul>
 * The caller must be signed in, and the userId must belong to the signed-in user (the email
 * from the API Gateway authorizer claims). Responses:
 * <ul>
 *   <li>200: POST: acceptance saved; wizard progress is at least 1. GET: progress returned</li>
 *   <li>400: missing or invalid body/userId, step is not 1, or terms not accepted</li>
 *   <li>401: no signed-in user</li>
 *   <li>403: userId belongs to another user</li>
 *   <li>404: user not found</li>
 *   <li>500: unexpected error</li>
 * </ul>
 * Every response, including errors, carries CORS headers so the browser can read it.
 */
@Slf4j
public class UpdateVolunteerStep1Handler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String ALLOWED_METHODS = "GET,POST,PUT,OPTIONS";
    private static final int STEP = 1;

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    // Started once per Lambda container, on first use
    private static volatile ApplicationContext springContext;

    private final VolunteerService volunteerService;
    private final UserService userService;
    private final ResponseBuilder responseBuilder;
    private final MessageSourceUtil messageSourceUtil;

    public UpdateVolunteerStep1Handler() {
        this(bean(VolunteerService.class), bean(UserService.class),
                bean(ResponseBuilder.class), bean(MessageSourceUtil.class));
    }

    UpdateVolunteerStep1Handler(VolunteerService volunteerService, UserService userService,
                                ResponseBuilder responseBuilder, MessageSourceUtil messageSourceUtil) {
        this.volunteerService = volunteerService;
        this.userService = userService;
        this.responseBuilder = responseBuilder;
        this.messageSourceUtil = messageSourceUtil;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        APIGatewayProxyResponseEvent response = new APIGatewayProxyResponseEvent()
                .withHeaders(Cors.headers(ALLOWED_METHODS));

        String method = event.getHttpMethod();
        log.info("Step 1 request received: method={}", method);
        if ("OPTIONS".equalsIgnoreCase(method)) {
            return response.withStatusCode(204);
        }
        boolean isGet = "GET".equalsIgnoreCase(method);
        if (method != null && !isGet && !"POST".equalsIgnoreCase(method) && !"PUT".equalsIgnoreCase(method)) {
            log.warn("Step 1 rejected (405): method {} not allowed", method);
            return error(response, 405, SaayamStatusCode.BAD_REQUEST, "Method not allowed: " + method);
        }

        String userId = null;
        try {
            if (isGet) {
                userId = progressUserId(event);
                log.info("Step 1 [{}]: reading wizard progress from users table", userId);
                WizardProgressResponse progress = userService.getWizardProgress(userId);
                log.info("Step 1 [{}]: last completed step is {} (200)", userId, progress.lastCompletedStep());
                SaayamResponse<WizardProgressResponse> success = responseBuilder.buildSuccessResponse(
                        SaayamStatusCode.SUCCESS, new Object[]{}, progress);
                return response.withStatusCode(200).withBody(OBJECT_MAPPER.writeValueAsString(success));
            }

            VolunteerRequest request = readRequest(event);
            userId = request.userId();
            log.info("Step 1 [{}]: request is valid; checking the caller owns this user", userId);
            requireOwner(userId, callerEmail(event), "Not allowed to update another user's volunteer application");

            log.info("Step 1 [{}]: owner check passed; saving to database", userId);
            VolunteerResponse saved = save(request);
            log.info("Step 1 [{}]: saved successfully (200)", userId);

            SaayamResponse<VolunteerResponse> success = responseBuilder.buildSuccessResponse(
                    SaayamStatusCode.VOLUNTEER_UPDATED, new Object[]{ saved.userId() }, saved);
            return response.withStatusCode(200).withBody(OBJECT_MAPPER.writeValueAsString(success));
        } catch (Unauthorized e) {
            log.warn("Step 1 [{}] rejected (401): {}", userId, e.getMessage());
            return error(response, 401, SaayamStatusCode.UNAUTHORIZED, e.getMessage());
        } catch (Forbidden e) {
            log.warn("Step 1 [{}] rejected (403): {}", userId, e.getMessage());
            return error(response, 403, SaayamStatusCode.FORBIDDEN, e.getMessage());
        } catch (NoAccount e) {
            log.warn("Step 1 rejected (404): no user record for the signed-in account");
            return error(response, 404, SaayamStatusCode.USER_NOT_FOUND, "No user account found for the signed-in user");
        } catch (UserNotFoundException e) {
            log.warn("Step 1 [{}] rejected (404): user not found", userId);
            String msg = messageSourceUtil.getMessage(
                    SaayamStatusCode.USER_NOT_FOUND.getCode(), new Object[]{ e.getUserId() });
            return error(response, 404, SaayamStatusCode.USER_NOT_FOUND, msg);
        } catch (IllegalArgumentException e) {
            log.warn("Step 1 [{}] rejected (400): {}", userId, e.getMessage());
            return error(response, 400, SaayamStatusCode.BAD_REQUEST, e.getMessage());
        } catch (JsonProcessingException e) {
            log.warn("Step 1 rejected (400): invalid request body: {}", e.getOriginalMessage());
            return error(response, 400, SaayamStatusCode.BAD_REQUEST, "Invalid request body");
        } catch (Exception e) {
            log.error("Step 1 [{}] failed (500): database or server error", userId, e);
            String msg = messageSourceUtil.getMessage(SaayamStatusCode.INTERNAL_SERVER_ERROR.getCode(), null);
            return error(response, 500, SaayamStatusCode.INTERNAL_SERVER_ERROR, msg);
        }
    }

    /**
     * A double-click on Next can send two first submits at once: both find no volunteer record,
     * and the second insert fails on the primary key. By then the first has committed, so one
     * retry finds the record and updates it.
     */
    private VolunteerResponse save(VolunteerRequest request) {
        try {
            return volunteerService.saveVolunteerStep1(request);
        } catch (DataIntegrityViolationException e) {
            log.info("Step 1 [{}]: insert conflicted with a concurrent submit; retrying as an update", request.userId());
            return volunteerService.saveVolunteerStep1(request);
        }
    }

    private static VolunteerRequest readRequest(APIGatewayProxyRequestEvent event) throws JsonProcessingException {
        String body = event.getBody();
        if (body != null && Boolean.TRUE.equals(event.getIsBase64Encoded())) {
            body = new String(Base64.getDecoder().decode(body), StandardCharsets.UTF_8);
        }
        if (body == null || body.isBlank()) {
            throw new IllegalArgumentException("Request body is required");
        }
        VolunteerRequest request = OBJECT_MAPPER.readValue(body, VolunteerRequest.class);
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        if (request.userId() == null || request.userId().isBlank()) {
            throw new IllegalArgumentException("userId is required");
        }
        if (request.step() == null || request.step() != STEP) {
            throw new IllegalArgumentException("step must be 1");
        }
        if (!Boolean.TRUE.equals(request.termsAndConditions())) {
            throw new IllegalArgumentException("Terms and conditions must be accepted");
        }
        return request;
    }

    /**
     * The user whose progress GET returns: the signed-in user, found by the email in the login
     * token. If the caller also passes a userId (query or path), it must belong to them.
     */
    private String progressUserId(APIGatewayProxyRequestEvent event) {
        String email = callerEmail(event);
        String requested = userIdParam(event);
        if (requested != null) {
            log.info("Step 1 [{}]: progress request; checking the caller owns this user", requested);
            requireOwner(requested, email, "Not allowed to view another user's volunteer application");
            return requested;
        }
        if (email == null || email.isBlank()) {
            throw new Unauthorized("Sign in to become a volunteer");
        }
        log.info("Step 1: progress request; looking up the signed-in user");
        try {
            return userService.getUserIdByEmail(email.trim()).user_id();
        } catch (UserNotFoundException e) {
            // Don't echo the email back in the response.
            throw new NoAccount();
        }
    }

    /** Optional userId for GET, from the query string (?userId=...) or a {userId} path parameter. */
    private static String userIdParam(APIGatewayProxyRequestEvent event) {
        String userId = null;
        if (event.getQueryStringParameters() != null) userId = event.getQueryStringParameters().get("userId");
        if ((userId == null || userId.isBlank()) && event.getPathParameters() != null) {
            userId = event.getPathParameters().get("userId");
        }
        return userId == null || userId.isBlank() ? null : userId.trim();
    }

    private void requireOwner(String userId, String email, String forbiddenMessage) {
        if (email == null || email.isBlank()) {
            throw new Unauthorized("Sign in to become a volunteer");
        }
        if (!userService.userExists(userId)) {
            throw new UserNotFoundException(userId);
        }
        if (!userService.isEmailOwnedByUser(userId, email.trim())) {
            throw new Forbidden(forbiddenMessage);
        }
    }

    /** Email from the API Gateway authorizer only; never from a header or the body. */
    private static String callerEmail(APIGatewayProxyRequestEvent event) {
        Map<String, Object> authorizer = event.getRequestContext() == null ? null
                : event.getRequestContext().getAuthorizer();
        if (authorizer == null) return null;
        Object claims = authorizer.get("claims");
        if (claims instanceof Map<?, ?> map && map.get("email") instanceof String email) return email;
        return null;
    }

    private APIGatewayProxyResponseEvent error(APIGatewayProxyResponseEvent response, int status,
                                               SaayamStatusCode code, String message) {
        SaayamResponse<Void> errorResponse = responseBuilder.buildErrorResponse(status, code, message);
        try {
            return response.withStatusCode(status).withBody(OBJECT_MAPPER.writeValueAsString(errorResponse));
        } catch (JsonProcessingException jsonException) {
            return response.withStatusCode(status).withBody("{\"message\":\"Failed to serialize error response\"}");
        }
    }

    private static <T> T bean(Class<T> type) {
        ApplicationContext ctx = springContext;
        if (ctx == null) {
            synchronized (UpdateVolunteerStep1Handler.class) {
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

    private static final class Unauthorized extends RuntimeException {
        Unauthorized(String message) { super(message); }
    }

    private static final class Forbidden extends RuntimeException {
        Forbidden(String message) { super(message); }
    }

    /** The signed-in email has no user record. */
    private static final class NoAccount extends RuntimeException {
    }
}
