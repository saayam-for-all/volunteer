package org.sfa.volunteer.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.sfa.volunteer.VolunteerApplication;
import org.sfa.volunteer.config.db.DbRegion;
import org.sfa.volunteer.config.db.DbRegionContext;
import org.sfa.volunteer.dto.common.SaayamResponse;
import org.sfa.volunteer.dto.common.SaayamStatusCode;
import org.sfa.volunteer.dto.response.ProfileCompletenessResponse;
import org.sfa.volunteer.exception.UserNotFoundException;
import org.sfa.volunteer.service.UserService;
import org.sfa.volunteer.util.MessageSourceUtil;
import org.sfa.volunteer.util.Cors;
import org.sfa.volunteer.util.ResponseBuilder;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.Map;

public class ValidateUserHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final Map<String, String> CORS_HEADERS = Cors.headers("POST,OPTIONS");

    private static final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .enable(SerializationFeature.INDENT_OUTPUT);
    private static final ConfigurableApplicationContext applicationContext =
            new SpringApplicationBuilder(VolunteerApplication.class)
                    .web(WebApplicationType.NONE)
                    .properties(
                            "spring.main.web-application-type=none",
                            "spring.autoconfigure.exclude=org.springframework.cloud.function.serverless.web.ServerlessAutoConfiguration",
                            "spring.devtools.restart.enabled=false"
                    )
                    .run();
    private static final UserService userService;
    private static final ResponseBuilder responseBuilder;
    private static final MessageSourceUtil messageSourceUtil;

    static {
        userService = applicationContext.getBean(UserService.class);
        responseBuilder = applicationContext.getBean(ResponseBuilder.class);
        messageSourceUtil = applicationContext.getBean(MessageSourceUtil.class);
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent requestEvent,
                                                       Context context) {
        APIGatewayProxyResponseEvent response = new APIGatewayProxyResponseEvent()
                .withHeaders(CORS_HEADERS);

        if (requestEvent != null && requestEvent.getHttpMethod() != null
                && "OPTIONS".equalsIgnoreCase(requestEvent.getHttpMethod())) {
            return response.withStatusCode(204);
        }

        try {
            ValidationRequest request = parseRequest(requestEvent);
            String userId = request.userId();

            if (userId == null || userId.isBlank()) {
                throw new IllegalArgumentException("userId is required");
            }

            if (request.isEu() == null) {
                throw new IllegalArgumentException("is_eu is required and must be true or false");
            }

            AuthInfo auth = authInfoFromRequest(requestEvent);

            authorizeUser(auth);

            DbRegionContext.set(resolveRegion(request.isEu()));

            ProfileCompletenessResponse profileStatus;
            try {
                profileStatus = userService.validateProfileCompleteness(userId);
            } finally {
                DbRegionContext.clear();
            }

            SaayamResponse<ProfileCompletenessResponse> successResponse =
                    responseBuilder.buildSuccessResponse(
                            SaayamStatusCode.SUCCESS,
                            new Object[]{userId},
                            profileStatus);
            response.setBody(objectMapper.writeValueAsString(successResponse));
            response.setStatusCode(200);
        } catch (UserNotFoundException e) {
            return errorResponse(response, 404, SaayamStatusCode.USER_NOT_FOUND, e.getMessage());
        } catch (Forbidden e) {
            return errorResponse(response, 403, SaayamStatusCode.FORBIDDEN, e.getMessage());
        } catch (IllegalArgumentException e) {
            return errorResponse(response, 400, SaayamStatusCode.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            String errorMessage = messageSourceUtil.getMessage(
                    SaayamStatusCode.INTERNAL_SERVER_ERROR.getCode(), null);
            return errorResponse(response, 500, SaayamStatusCode.INTERNAL_SERVER_ERROR, errorMessage);
        }

        return response;
    }

    private DbRegion resolveRegion(Boolean isEu) {

        if (isEu == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "is_eu key is required"
            );
        }

        if (isEu) {
            return DbRegion.EU;  // Ireland
        }

        return DbRegion.US;      // Virginia
    }

//    private DbRegion resolveRegion(String userId) {
//        if (userId == null || userId.isBlank()) {
//            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId is required");
//        }
//        if (userId.startsWith("SID-EU-")) {
//            return DbRegion.EU;
//        }
//        if (userId.startsWith("SID-00-000-020-")) {
//            return DbRegion.EU;
//        }
//        if (userId.startsWith("SID")) {
//            return DbRegion.US;
//        }
//        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown user ID format: " + userId);
//    }

    private ValidationRequest parseRequest(APIGatewayProxyRequestEvent requestEvent) {
        if (requestEvent == null || !"POST".equalsIgnoreCase(requestEvent.getHttpMethod())) {
            throw new IllegalArgumentException("Only POST requests are supported");
        }

        if (requestEvent.getBody() == null || requestEvent.getBody().isBlank()) {
            throw new IllegalArgumentException("Request body is required");
        }

        try {
            return objectMapper.readValue(requestEvent.getBody(), ValidationRequest.class);
        } catch (Exception e) {
            throw new IllegalArgumentException(
                    "Request body must contain userId and is_eu", e);
        }
    }
    private APIGatewayProxyResponseEvent errorResponse(APIGatewayProxyResponseEvent response,
                                                       int statusCode,
                                                       SaayamStatusCode status,
                                                       String message) {
        SaayamResponse<Void> error = responseBuilder.buildErrorResponse(statusCode, status, message);
        try {
            response.setBody(objectMapper.writeValueAsString(error));
        } catch (Exception jsonException) {
            response.setBody("{\"message\":\"Failed to serialize error response\"}");
        }
        response.setStatusCode(statusCode);
        return response;
    }

    private record AuthInfo(boolean present) {
    }

    private record ValidationRequest(
            String userId,
            @JsonProperty("is_eu") Boolean isEu) {
    }

    private void authorizeUser(AuthInfo auth) {
        if (!auth.present()) {
            throw new Forbidden("Missing Cognito authorizer/JWT claims");
        }
    }

    @SuppressWarnings("unchecked")
    private AuthInfo authInfoFromEvent(Map<String, Object> event) {
        return new AuthInfo(!claims(event).isEmpty());
    }

    private AuthInfo authInfoFromRequest(APIGatewayProxyRequestEvent requestEvent) {
        if (requestEvent.getRequestContext() != null
                && requestEvent.getRequestContext().getAuthorizer() != null) {
            Map<String, Object> authorizer = requestEvent.getRequestContext().getAuthorizer();
            Object directClaims = authorizer.get("claims");
            if (directClaims instanceof Map<?, ?> claims && !claims.isEmpty()) {
                return new AuthInfo(true);
            }
            Object jwt = authorizer.get("jwt");
            if (jwt instanceof Map<?, ?> jwtMap
                    && jwtMap.get("claims") instanceof Map<?, ?> claims
                    && !claims.isEmpty()) {
                return new AuthInfo(true);
            }
            if (!authorizer.isEmpty()) {
                return new AuthInfo(true);
            }
        }
        Map<String, Object> event = objectMapper.convertValue(requestEvent, Map.class);
        return authInfoFromEvent(event);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> claims(Map<String, Object> event) {
        Object requestContext = event.get("requestContext");
        if (requestContext instanceof Map<?, ?> requestContextMap) {
            Object authorizer = ((Map<String, Object>) requestContextMap).get("authorizer");
            if (authorizer instanceof Map<?, ?> authorizerMap) {
                Object directClaims = ((Map<String, Object>) authorizerMap).get("claims");
                if (directClaims instanceof Map<?, ?> map) {
                    return (Map<String, Object>) map;
                }

                Object jwt = ((Map<String, Object>) authorizerMap).get("jwt");
                if (jwt instanceof Map<?, ?> jwtMap) {
                    Object jwtClaims = ((Map<String, Object>) jwtMap).get("claims");
                    if (jwtClaims instanceof Map<?, ?> map) {
                        return (Map<String, Object>) map;
                    }
                }
            }
        }
        return new HashMap<>();
    }

    private static class Forbidden extends RuntimeException {
        Forbidden(String message) {
            super(message);
        }
    }
}
git