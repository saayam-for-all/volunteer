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
import org.sfa.volunteer.dto.request.VolunteerRequest;
import org.sfa.volunteer.dto.response.VolunteerResponse;
import org.sfa.volunteer.service.UserService;
import org.sfa.volunteer.service.VolunteerService;
import org.sfa.volunteer.util.MessageSourceUtil;
import org.sfa.volunteer.util.ResponseBuilder;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

import java.util.HashMap;
import java.util.Map;
import org.springframework.context.ConfigurableApplicationContext;


public class UpdateVolunteerStep1Handler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final ConfigurableApplicationContext context =
            new SpringApplicationBuilder(VolunteerApplication.class)
                    .web(WebApplicationType.NONE)
                    .properties(
                            "spring.main.web-application-type=none",
                            "spring.autoconfigure.exclude=org.springframework.cloud.function.serverless.web.ServerlessAutoConfiguration"
                    )
                    .run();

    private static final VolunteerService volunteerService = context.getBean(VolunteerService.class);
    private static final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .enable(SerializationFeature.INDENT_OUTPUT); // Enable pretty printing for better readability
    private static final ResponseBuilder responseBuilder = context.getBean(ResponseBuilder.class);
    private static final MessageSourceUtil messageSourceUtil = context.getBean(MessageSourceUtil.class);
    private static final UserService userService = context.getBean(UserService.class);

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent requestEvent, Context context) {
        APIGatewayProxyResponseEvent response = new APIGatewayProxyResponseEvent();

        try {

            String requestBody = requestEvent.getBody();

            if (requestBody == null || requestBody.isBlank()) {
                throw new IllegalArgumentException("Request body cannot be empty");
            }
            Map<String, Object> body = parseBody(requestEvent.getBody());

            String countryCode = asString(body.get("countryCode"));

            if (countryCode == null || countryCode.isBlank()) {
                throw new IllegalArgumentException("countryCode cannot be empty");
            }

            boolean isEuMember = userService.getIsEuMember(countryCode);
            DbRegion region = isEuMember ? DbRegion.EU : DbRegion.US;
            DbRegionContext.set(region);

            LambdaLogger logger = context.getLogger();
            logger.log("requestEvent" + requestEvent);

            String userId = asString(body.get("userId"));

            if (userId == null || userId.isBlank()) {
                throw new IllegalArgumentException("userId is required");
            }

            VolunteerRequest updateRequest = parseRequest(body);

            Map<String, Object> eventMap = objectMapper.convertValue(requestEvent, Map.class);

            AuthInfo auth = authInfoFromEvent(eventMap);
            logger.log("auth" + auth);
            authorizeUser(auth, userId);

            VolunteerResponse updatedVolunteer = volunteerService.updateVolunteerStep1(updateRequest);
            SaayamResponse<VolunteerResponse> successResponse = responseBuilder.buildSuccessResponse(
                    SaayamStatusCode.VOLUNTEER_UPDATED,
                    new Object[]{updatedVolunteer.userId()},
                    updatedVolunteer
            );


            String responseBody = objectMapper.writeValueAsString(successResponse);
            response.setBody(responseBody);
            response.setStatusCode(201); // Created

        } catch (Exception e) {

            String errorMessage = messageSourceUtil.getMessage(SaayamStatusCode.INTERNAL_SERVER_ERROR.getCode(), null);
            int errorCode= 500;
            SaayamStatusCode saayamErrorMsg = SaayamStatusCode.INTERNAL_SERVER_ERROR;

            if (e.getMessage() != null) {
                try {
                    saayamErrorMsg = SaayamStatusCode.valueOf(e.getMessage());
                    errorMessage = messageSourceUtil.getMessage(saayamErrorMsg.getCode(), null);
                } catch (IllegalArgumentException ex) {
                    errorMessage = e.getMessage();
                }
            }

            SaayamResponse<Void> errorResponse = responseBuilder.buildErrorResponse(
                    errorCode,
                    saayamErrorMsg,
                    errorMessage
            );


            try {
                String responseBody = objectMapper.writeValueAsString(errorResponse);
                response.setBody(responseBody);
            } catch (Exception jsonException) {
                response.setBody("{\"message\":\"Failed to serialize error response\"}");
            }
               response.setStatusCode(500); // Internal Server Error
           }
           finally {
               DbRegionContext.clear(); // CLEAR DATABASE HERE
        }
        return response;
    }

    private VolunteerRequest parseRequest(Map<String, Object> body) {
        return objectMapper.convertValue(body, VolunteerRequest.class);
    }

    private Map<String, Object> parseBody(String body) {
        try {
            if (body == null || body.isBlank()) {
                return Map.of(); // empty map instead of crash
            }
            return objectMapper.readValue(body, Map.class);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse request body", e);
        }
    }

    private record AuthInfo(String email, String groups, boolean present) {}
    private static String asString(Object o) {
        return o == null ? null : String.valueOf(o);
    }
    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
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

    @SuppressWarnings("unchecked")
    private static Map<String, Object> claims(Map<String, Object> event) {
        Object rc = event.get("requestContext");
        if (rc instanceof Map<?, ?> rcMap) {
            Object auth = ((Map<String, Object>) rcMap).get("authorizer");
            if (auth instanceof Map<?, ?> authMap) {
                Object c = ((Map<String, Object>) authMap).get("claims");
                if (c instanceof Map<?, ?> m) return (Map<String, Object>) m;
            }
        }

        Map<String, Object> out = new HashMap<>();
        Object email = event.get("cognitoEmail");
        Object groups = event.get("cognitoGroups");

        if (email != null) out.put("email", String.valueOf(email));
        if (groups != null) out.put("cognito:groups", String.valueOf(groups));

        return out;
    }

    private static class Forbidden extends RuntimeException {
        Forbidden(String msg) { super(msg); }
    }
    private void authorizeUser(AuthInfo auth, String targetUserId) {
        if (!auth.present) throw new Forbidden("Missing Cognito authorizer/JWT claims");

        boolean isAdmin = auth.groups != null && auth.groups.toLowerCase().contains("admin");
        if (isAdmin) return;

        if (isBlank(auth.email)) throw new Forbidden("JWT email missing");

        String callerSid;
        try {
            callerSid = userService.getUserIdByEmailForAuth(auth.email);
        } catch (Exception e) {
            throw new Forbidden("JWT user not mapped to DB user");
        }
        if (isBlank(callerSid)) throw new Forbidden("JWT user not mapped to DB user");
        if (!callerSid.equals(targetUserId)) throw new Forbidden("Not allowed");
    }

}
