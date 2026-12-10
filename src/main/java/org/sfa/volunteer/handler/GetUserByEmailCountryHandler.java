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
import org.sfa.volunteer.dto.response.UserProfileResponse;
import org.sfa.volunteer.service.UserService;
import org.sfa.volunteer.util.MessageSourceUtil;
import org.sfa.volunteer.util.Cors;
import org.sfa.volunteer.util.ResponseBuilder;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;

import java.util.Map;
import java.util.List;

public class GetUserByEmailCountryHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final int SUCCESS_STATUS = 200;
    private static final int ERROR_STATUS = 500;
    private static final Map<String, String> CORS_HEADERS = Cors.headers("POST,OPTIONS");

    private static final UserService userService;
    private static final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .enable(SerializationFeature.INDENT_OUTPUT); // Enable pretty printing for better readability
    private static final ResponseBuilder responseBuilder;
    private static final MessageSourceUtil messageSourceUtil;

    static {
        ApplicationContext context = SpringApplication.run(VolunteerApplication.class);
        userService = context.getBean(UserService.class);
        responseBuilder = context.getBean(ResponseBuilder.class);
        messageSourceUtil = context.getBean(MessageSourceUtil.class);
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent requestEvent, Context context) {
        APIGatewayProxyResponseEvent response = new APIGatewayProxyResponseEvent()
                .withHeaders(CORS_HEADERS);

        if (requestEvent != null && requestEvent.getHttpMethod() != null
                && "OPTIONS".equalsIgnoreCase(requestEvent.getHttpMethod())) {
            return response.withStatusCode(204);
        }

        try {
            Map<String, Object> body = parseBody(requestEvent);
            String email = getRequiredBodyValue(body, "email");
            String countryCode = getOptionalBodyValue(body, "countryCode");

            // No country means the Virginia (US) database.
            DbRegion region = countryCode == null
                    ? DbRegion.US
                    : (userService.getIsEuMember(countryCode) ? DbRegion.EU : DbRegion.US);
            DbRegionContext.set(region);

            List<UserProfileResponse> profiles = userService.getUserProfileByEmail(email);

            SaayamResponse<List<UserProfileResponse>> successResponse = responseBuilder.buildSuccessResponse(
                    SaayamStatusCode.SUCCESS,
                    new Object[]{email},
                    profiles
            );

            return response
                    .withStatusCode(SUCCESS_STATUS)
                    .withBody(objectMapper.writeValueAsString(successResponse));
        } catch (Exception e) {
            return buildErrorResponse(response);
        } finally {
            DbRegionContext.clear();
        }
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

    private String getRequiredBodyValue(Map<String, Object> body, String name) {
        Object rawValue = body.get(name);
        String value = rawValue instanceof String ? (String) rawValue : null;

        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }

        return value;
    }

    private String getOptionalBodyValue(Map<String, Object> body, String name) {
        Object rawValue = body.get(name);
        if (rawValue == null) {
            return null;
        }
        if (!(rawValue instanceof String value)) {
            throw new IllegalArgumentException(name + " must be a string");
        }
        return value.isBlank() ? null : value.trim();
    }

    private APIGatewayProxyResponseEvent buildErrorResponse(APIGatewayProxyResponseEvent response) {
        String errorMessage = messageSourceUtil.getMessage(
                SaayamStatusCode.INTERNAL_SERVER_ERROR.getCode(), null);
        SaayamResponse<Void> errorResponse = responseBuilder.buildErrorResponse(
                ERROR_STATUS,
                SaayamStatusCode.INTERNAL_SERVER_ERROR,
                errorMessage
        );

        try {
            return response
                    .withStatusCode(ERROR_STATUS)
                    .withBody(objectMapper.writeValueAsString(errorResponse));
        } catch (Exception ignored) {
            return response
                    .withStatusCode(ERROR_STATUS)
                    .withBody("{\"message\":\"Failed to serialize error response\"}");
        }
    }
}
