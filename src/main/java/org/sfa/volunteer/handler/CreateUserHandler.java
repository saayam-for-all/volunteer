package org.sfa.volunteer.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.LambdaLogger;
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
import org.sfa.volunteer.dto.request.CreateUserRequest;
import org.sfa.volunteer.dto.response.CreateUserResponse;
import org.sfa.volunteer.exception.DuplicateUserException;
import org.sfa.volunteer.service.UserService;
import org.sfa.volunteer.util.MessageSourceUtil;
import org.sfa.volunteer.util.ResponseBuilder;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import java.util.Map;

public class CreateUserHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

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
                            "spring.autoconfigure.exclude=org.springframework.cloud.function.serverless.web.ServerlessAutoConfiguration"
                    )
                    .run();

    static {
        userService = applicationContext.getBean(UserService.class);
        responseBuilder = applicationContext.getBean(ResponseBuilder.class);
        messageSourceUtil = applicationContext.getBean(MessageSourceUtil.class);
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent requestEvent, Context context) {
        APIGatewayProxyResponseEvent response = new APIGatewayProxyResponseEvent();

        try {

            String requestBody = requestEvent.getBody();

            if (requestBody == null || requestBody.isBlank()) {
                throw new IllegalArgumentException("Request body cannot be empty");
            }

            LambdaLogger logger = context == null ? null : context.getLogger();
            if (logger != null) logger.log("requestEvent " + requestEvent);

            Map<String, Object> body = parseBody(requestEvent.getBody());
            CreateUserRequest createRequest = parseRequest(body);

            String countryCode = createRequest.countryCode();

            DbRegion region;

            if (countryCode == null || countryCode.isBlank()) {
                region = DbRegion.US;
            } else {
                boolean isEuMember = userService.getIsEuMember(countryCode.trim());
                region = isEuMember ? DbRegion.EU : DbRegion.US;
            }

            DbRegionContext.set(region);

            if (logger != null) logger.log("DbRegionContext set to " + region);


            CreateUserResponse created = userService.createUser(createRequest);

            SaayamResponse<CreateUserResponse> successResponse = responseBuilder.buildSuccessResponse(
                    SaayamStatusCode.USER_CREATED,
                    new Object[]{created.userId()}, created
            );

            String responseBody = objectMapper.writeValueAsString(successResponse);
            response.setBody(responseBody);
            response.setStatusCode(200);
        } catch (DuplicateUserException e) {
            return errorResponse(response, 409, SaayamStatusCode.BAD_REQUEST, e.getMessage());
        } catch (IllegalArgumentException e) {
            return errorResponse(response, 400, SaayamStatusCode.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            if (context != null && context.getLogger() != null) {
                context.getLogger().log("Create user Lambda failed: " + e);
            }
            String errorMessage = messageSourceUtil.getMessage(SaayamStatusCode.INTERNAL_SERVER_ERROR.getCode(), null);
            return errorResponse(response, 500, SaayamStatusCode.INTERNAL_SERVER_ERROR, errorMessage);
        } finally {
            DbRegionContext.clear();
        }

        return response;
    }

    private APIGatewayProxyResponseEvent errorResponse(APIGatewayProxyResponseEvent response,
                                                       int statusCode,
                                                       SaayamStatusCode saayamCode,
                                                       String message) {
        SaayamResponse<Void> errorResponse = responseBuilder.buildErrorResponse(statusCode, saayamCode, message);
        try {
            response.setBody(objectMapper.writeValueAsString(errorResponse));
        } catch (Exception jsonException) {
            response.setBody("{\"message\":\"Failed to serialize error response\"}");
        }
        response.setStatusCode(statusCode);
        return response;
    }

    private CreateUserRequest parseRequest(Map<String, Object> body) {
        CreateUserRequest request = objectMapper.convertValue(body, CreateUserRequest.class);
        require(request.firstName(), "firstName");
        require(request.email(), "email");
        if (!request.email().matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new IllegalArgumentException("email must be valid");
        }
        return request;
    }

    private static void require(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " cannot be empty");
        }
    }

    private Map<String, Object> parseBody(String body) {
        try {
            return objectMapper.readValue(body, Map.class);
        } catch (Exception e) {
            // todo: define a customized error
            throw new IllegalArgumentException("Request body must be valid JSON", e);
        }
    }
}
