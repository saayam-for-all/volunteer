package org.sfa.volunteer.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.sfa.volunteer.VolunteerApplication;
import org.sfa.volunteer.config.db.DbRegion;
import org.sfa.volunteer.config.db.DbRegionContext;
import org.sfa.volunteer.dto.common.SaayamResponse;
import org.sfa.volunteer.dto.common.SaayamStatusCode;
import org.sfa.volunteer.dto.request.UpdateUserProfileRequest;
import org.sfa.volunteer.dto.response.UserProfileResponse;
import org.sfa.volunteer.exception.DuplicateUserException;
import org.sfa.volunteer.exception.StateNotFoundException;
import org.sfa.volunteer.exception.UserNotFoundException;
import org.sfa.volunteer.service.UserService;
import org.sfa.volunteer.util.MessageSourceUtil;
import org.sfa.volunteer.util.ResponseBuilder;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.HashMap;
import java.util.Map;

public class UpdateUserProfileHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final UserService userService;
    private static final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .enable(SerializationFeature.INDENT_OUTPUT); // Enable pretty printing for better readability
    private static final ResponseBuilder responseBuilder;
    private static final MessageSourceUtil messageSourceUtil;

    private static final ConfigurableApplicationContext applicationContext =
            new SpringApplicationBuilder(VolunteerApplication.class)
                    .web(WebApplicationType.NONE)
                    .properties(
                            "spring.main.web-application-type=none",
                            "spring.autoconfigure.exclude=org.springframework.cloud.function.serverless.web.ServerlessAutoConfiguration",
                            "spring.devtools.restart.enabled=false"
                    )
                    .run();

    private static boolean disableDevTools() {
        System.setProperty("spring.devtools.restart.enabled", "false");
        return true;
    }

    static {
        userService = applicationContext.getBean(UserService.class);
        responseBuilder = applicationContext.getBean(ResponseBuilder.class);
        messageSourceUtil = applicationContext.getBean(MessageSourceUtil.class);
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent requestEvent, Context context) {
        APIGatewayProxyResponseEvent response = new APIGatewayProxyResponseEvent();

        try {
            Map<String, Object> body = parseBody(requestEvent);
            String userId = extractUserId(body);
            Object isEuValue = body.get("is_eu");
            String countryCode = body.get("countryCode") instanceof String value
                    ? value.trim() : null;

            boolean isEu;

            if (isEuValue == null) {
                if (countryCode == null || countryCode.isBlank()) {
                    throw new IllegalArgumentException(
                            "countryCode is required when is_eu is not provided");
                } else {
                    isEu = userService.getIsEuMember(countryCode);
                }
            } else if (isEuValue instanceof Boolean value) {
                isEu = value;
            } else {
                throw new IllegalArgumentException("is_eu must be true or false");
            }

            // Keep the resolved value in the update request so it is persisted.
            body.put("is_eu", isEu);
            if (countryCode != null) {
                body.put("countryCode", countryCode);
            }

            DbRegion region = isEu ? DbRegion.EU : DbRegion.US;
            DbRegionContext.set(region);

            AuthInfo auth = authInfoFromRequest(requestEvent);
            authorizeUser(auth, userId);

            UpdateUserProfileRequest updateRequest = parseRequest(body);

            UserProfileResponse updatedProfile;
            try {
                updatedProfile = userService.updateUserProfile(userId, updateRequest);
            } finally {
                DbRegionContext.clear();
            }

            SaayamResponse<UserProfileResponse> successResponse = responseBuilder.buildSuccessResponse(
                    SaayamStatusCode.USER_ACCOUNT_UPDATED,
                    new Object[]{userId},
                    updatedProfile
            );

            String responseBody = objectMapper.writeValueAsString(successResponse);
            response.setBody(responseBody);
            response.setStatusCode(200); // OK
        } catch (DuplicateUserException e) {
            return errorResponse(response, 409, SaayamStatusCode.BAD_REQUEST, e.getMessage());
        } catch (UserNotFoundException e) {
            return errorResponse(response, 404, SaayamStatusCode.USER_NOT_FOUND, e.getMessage());
        } catch (StateNotFoundException e) {
            return errorResponse(response, 400, SaayamStatusCode.STATE_NOT_FOUND, e.getMessage());
        } catch (Forbidden e) {
            return errorResponse(response, 403, SaayamStatusCode.FORBIDDEN, e.getMessage());
        } catch (IllegalArgumentException e) {
            return errorResponse(response, 400, SaayamStatusCode.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            String errorMessage = messageSourceUtil.getMessage(SaayamStatusCode.INTERNAL_SERVER_ERROR.getCode(), null);
            return errorResponse(response, 500, SaayamStatusCode.INTERNAL_SERVER_ERROR, errorMessage);
        }

        return response;
    }

    private UpdateUserProfileRequest parseRequest(Map<String, Object> body) {
        return objectMapper.convertValue(body, UpdateUserProfileRequest.class);
    }

    private DbRegion resolveRegion(boolean isEu) {
        return isEu ? DbRegion.EU : DbRegion.US;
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

    private Map<String, Object> parseBody(APIGatewayProxyRequestEvent requestEvent) {
        if (requestEvent == null || !"POST".equalsIgnoreCase(requestEvent.getHttpMethod())) {
            throw new IllegalArgumentException("Only POST requests are supported");
        }
        if (requestEvent.getBody() == null || requestEvent.getBody().isBlank()) {
            throw new IllegalArgumentException("Request body is required");
        }

        try {
            return objectMapper.readValue(requestEvent.getBody(), Map.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("Request body must be valid JSON", e);
        }
    }

    private String extractUserId(Map<String, Object> body) {
        Object userId = body.remove("userId");
        if (!(userId instanceof String value) || value.isBlank()) {
            throw new IllegalArgumentException("userId is required");
        }
        return value;
    }


    private record AuthInfo(String email, String groups, boolean present) {}
    private void authorizeUser(AuthInfo auth, String targetUserId) {
        if (!auth.present) throw new Forbidden("Missing Cognito authorizer/JWT claims");
    }

    private AuthInfo authInfoFromEvent(Map<String, Object> event) {
        Map<String, Object> claims = claims(event);

        String email = asString(claims.get("email"));
        if (isBlank(email)) email = asString(claims.get("cognito:username"));
        if (isBlank(email)) email = asString(claims.get("username"));

        String groups = null;
        Object g = claims.get("cognito:groups");
        if (g instanceof String s) groups = s;
        else if (g instanceof Iterable<?> it) {
            StringBuilder sb = new StringBuilder();
            for (Object o : it) {
                if (sb.length() > 0) sb.append(",");
                sb.append(String.valueOf(o));
            }
            groups = sb.toString();
        }

        boolean present = !claims.isEmpty();
        return new AuthInfo(email, groups, present);
    }

    private AuthInfo authInfoFromRequest(APIGatewayProxyRequestEvent requestEvent) {
        if (requestEvent.getRequestContext() != null
                && requestEvent.getRequestContext().getAuthorizer() != null) {
            Map<String, Object> authorizer = requestEvent.getRequestContext().getAuthorizer();
            Object directClaims = authorizer.get("claims");
            if (directClaims instanceof Map<?, ?> claims && !claims.isEmpty()) {
                return new AuthInfo(null, null, true);
            }
            Object jwt = authorizer.get("jwt");
            if (jwt instanceof Map<?, ?> jwtMap
                    && jwtMap.get("claims") instanceof Map<?, ?> claims
                    && !claims.isEmpty()) {
                return new AuthInfo(null, null, true);
            }
            if (!authorizer.isEmpty()) {
                return new AuthInfo(null, null, true);
            }
        }
        Map<String, Object> event = objectMapper.convertValue(requestEvent, Map.class);
        return authInfoFromEvent(event);
    }
    private static Map<String, Object> claims(Map<String, Object> event) {
        Object rc = event.get("requestContext");
        if (rc instanceof Map<?, ?> rcMap) {
            Object auth = ((Map<String, Object>) rcMap).get("authorizer");
            if (auth instanceof Map<?, ?> authMap) {
                Object c = ((Map<String, Object>) authMap).get("claims");
                if (c instanceof Map<?, ?> m) return (Map<String, Object>) m;

                Object jwt = ((Map<String, Object>) authMap).get("jwt");
                if (jwt instanceof Map<?, ?> jwtMap) {
                    Object jwtClaims = ((Map<String, Object>) jwtMap).get("claims");
                    if (jwtClaims instanceof Map<?, ?> m) return (Map<String, Object>) m;
                }
            }
        }
        return new HashMap<>();
    }

    private static String asString(Object o) {
        return o == null ? null : String.valueOf(o);
    }
    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
    private static class Forbidden extends RuntimeException {
        Forbidden(String msg) { super(msg); }
    }
}
