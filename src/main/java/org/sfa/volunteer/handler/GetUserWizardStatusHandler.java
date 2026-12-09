package org.sfa.volunteer.handler;

import java.util.Locale;
import java.util.Optional;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.sfa.volunteer.VolunteerApplication;
import org.sfa.volunteer.dto.common.SaayamResponse;
import org.sfa.volunteer.dto.common.SaayamStatusCode;
import org.sfa.volunteer.dto.response.WizardStatusResponse;
import org.sfa.volunteer.exception.UserNotFoundException;
import org.sfa.volunteer.service.UserService;
import org.sfa.volunteer.util.Cors;
import org.sfa.volunteer.util.MessageSourceUtil;
import org.sfa.volunteer.util.ResponseBuilder;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;

public class GetUserWizardStatusHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {
    private static final UserService userService;
    private static final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .enable(SerializationFeature.INDENT_OUTPUT);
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
                .withHeaders(Cors.headers("GET,OPTIONS"));

        if ("OPTIONS".equalsIgnoreCase(requestEvent.getHttpMethod())) {
            return response.withStatusCode(204);
        }

        try {
            String lang = Optional.ofNullable(requestEvent.getHeaders())
                    .map(headers -> headers.getOrDefault("Accept-Language", "en"))
                    .orElse("en");
            Locale locale = Locale.forLanguageTag(lang);

            String userId = Optional.ofNullable(requestEvent.getPathParameters())
                    .map(params -> params.get("userId"))
                    .orElseThrow(() -> new IllegalArgumentException("userId path parameter is missing"));

            WizardStatusResponse wizardStatusResponse = userService.getWizardStatus(userId);

            SaayamResponse<WizardStatusResponse> successResponse = responseBuilder.buildSuccessResponse(
                    SaayamStatusCode.SUCCESS,
                    new Object[]{},
                    wizardStatusResponse
            );

            String responseBody = objectMapper.writeValueAsString(successResponse);
            response.setBody(responseBody);
            response.setStatusCode(200);
        } catch (IllegalArgumentException e) {
            return error(response, 400, SaayamStatusCode.BAD_REQUEST, e.getMessage());
        } catch (UserNotFoundException e) {
            String msg = messageSourceUtil.getMessage(
                    SaayamStatusCode.USER_NOT_FOUND.getCode(), new Object[]{ e.getUserId() });
            return error(response, 404, SaayamStatusCode.USER_NOT_FOUND, msg);
        } catch (Exception e) {

            String lang = Optional.ofNullable(requestEvent.getHeaders())
                    .map(headers -> headers.getOrDefault("Accept-Language", "en"))
                    .orElse("en");
            Locale locale = Locale.forLanguageTag(lang);
            String errorMessage = messageSourceUtil.getMessage(SaayamStatusCode.INTERNAL_SERVER_ERROR.getCode(), null);

            SaayamResponse<Void> errorResponse = responseBuilder.buildErrorResponse(
                    500,
                    SaayamStatusCode.INTERNAL_SERVER_ERROR,
                    errorMessage
            );

            try {
                String responseBody = objectMapper.writeValueAsString(errorResponse);
                response.setBody(responseBody);
            } catch (Exception jsonException) {
                response.setBody("{\"message\":\"Failed to serialize error response\"}");
            }

            response.setStatusCode(500);
        }

        return response;
    }

    private APIGatewayProxyResponseEvent error(APIGatewayProxyResponseEvent response, int status,
                                               SaayamStatusCode code, String message) {
        SaayamResponse<Void> errorResponse = responseBuilder.buildErrorResponse(status, code, message);
        try {
            return response.withStatusCode(status).withBody(objectMapper.writeValueAsString(errorResponse));
        } catch (Exception jsonException) {
            return response.withStatusCode(status).withBody("{\"message\":\"Failed to serialize error response\"}");
        }
    }
}
