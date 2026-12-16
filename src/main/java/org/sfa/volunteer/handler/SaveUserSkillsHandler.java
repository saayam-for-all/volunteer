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
import org.sfa.volunteer.dto.request.SaveUserSkillsRequest;
import org.sfa.volunteer.dto.response.UserSkillsResponse;
import org.sfa.volunteer.exception.UserNotFoundException;
import org.sfa.volunteer.service.SkillsService;
import org.sfa.volunteer.util.Cors;
import org.sfa.volunteer.util.MessageSourceUtil;
import org.sfa.volunteer.util.ResponseBuilder;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * PUT /volunteerStep3/skills  body: {"step": 2, "userId": "SID-...", "catIds": ["1.1", "4.3"]}
 * Full-replaces the user's skills and advances the wizard stage to 3.
 */
@Slf4j
public class SaveUserSkillsHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String ALLOWED_METHODS = "PUT,OPTIONS";
    private static final int STEP = 2;

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private static volatile ApplicationContext springContext;

    private final SkillsService skillsService;
    private final ResponseBuilder responseBuilder;
    private final MessageSourceUtil messageSourceUtil;

    public SaveUserSkillsHandler() {
        this(bean(SkillsService.class), bean(ResponseBuilder.class), bean(MessageSourceUtil.class));
    }

    SaveUserSkillsHandler(SkillsService skillsService, ResponseBuilder responseBuilder,
                          MessageSourceUtil messageSourceUtil) {
        this.skillsService = skillsService;
        this.responseBuilder = responseBuilder;
        this.messageSourceUtil = messageSourceUtil;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        APIGatewayProxyResponseEvent response = new APIGatewayProxyResponseEvent()
                .withHeaders(Cors.headers(ALLOWED_METHODS));

        if ("OPTIONS".equalsIgnoreCase(event.getHttpMethod())) {
            return response.withStatusCode(204);
        }

        try {
            String body = readBody(event);
            if (body == null || body.isBlank()) {
                throw new IllegalArgumentException("Request body is required");
            }
            SaveUserSkillsRequest request = OBJECT_MAPPER.readValue(body, SaveUserSkillsRequest.class);
            if (request.userId() == null || request.userId().isBlank()) {
                throw new IllegalArgumentException("userId is required");
            }
            if (request.step() == null || request.step() != STEP) {
                throw new IllegalArgumentException("step must be " + STEP);
            }

            UserSkillsResponse saved = skillsService.saveUserSkills(request);
            SaayamResponse<UserSkillsResponse> success = responseBuilder.buildSuccessResponse(
                    SaayamStatusCode.SUCCESS, new Object[]{ request.userId() }, saved);
            return response.withStatusCode(200).withBody(OBJECT_MAPPER.writeValueAsString(success));
        } catch (IllegalArgumentException e) {
            return error(response, 400, SaayamStatusCode.BAD_REQUEST, e.getMessage());
        } catch (JsonProcessingException e) {
            log.warn("Invalid save skills request body: {}", e.getOriginalMessage());
            return error(response, 400, SaayamStatusCode.BAD_REQUEST, "Invalid request body");
        } catch (UserNotFoundException e) {
            String msg = messageSourceUtil.getMessage(
                    SaayamStatusCode.USER_NOT_FOUND.getCode(), new Object[]{ e.getUserId() });
            return error(response, 404, SaayamStatusCode.USER_NOT_FOUND, msg);
        } catch (Exception e) {
            log.error("Save user skills request failed", e);
            String msg = messageSourceUtil.getMessage(SaayamStatusCode.INTERNAL_SERVER_ERROR.getCode(), null);
            return error(response, 500, SaayamStatusCode.INTERNAL_SERVER_ERROR, msg);
        }
    }

    private static String readBody(APIGatewayProxyRequestEvent event) {
        String body = event.getBody();
        if (body != null && Boolean.TRUE.equals(event.getIsBase64Encoded())) {
            body = new String(Base64.getDecoder().decode(body), StandardCharsets.UTF_8);
        }
        return body;
    }

    private APIGatewayProxyResponseEvent error(APIGatewayProxyResponseEvent response, int status,
                                               SaayamStatusCode code, String message) {
        SaayamResponse<Void> err = responseBuilder.buildErrorResponse(status, code, message);
        try {
            return response.withStatusCode(status).withBody(OBJECT_MAPPER.writeValueAsString(err));
        } catch (JsonProcessingException e) {
            return response.withStatusCode(status).withBody("{\"message\":\"Failed to serialize error response\"}");
        }
    }

    private static <T> T bean(Class<T> type) {
        ApplicationContext ctx = springContext;
        if (ctx == null) {
            synchronized (SaveUserSkillsHandler.class) {
                if (springContext == null) {
                    var application = new SpringApplicationBuilder(VolunteerApplication.class)
                            .web(WebApplicationType.NONE)
                            .properties(
                                    "spring.main.web-application-type=none",
                                    "spring.autoconfigure.exclude=org.springframework.cloud.function.serverless.web.ServerlessAutoConfiguration"
                            )
                            .build();
                    application.setInitializers(application.getInitializers().stream()
                            .filter(i -> !(i instanceof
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
