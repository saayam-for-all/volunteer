package org.sfa.volunteer.handler;

import com.amazonaws.serverless.proxy.spring.AwsSpringWebRuntimeInitializer;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sfa.volunteer.exception.UserNotFoundException;
import org.sfa.volunteer.exception.VolunteerException;
import org.sfa.volunteer.service.IdentityDocumentStorageService;
import org.sfa.volunteer.service.UserService;
import org.sfa.volunteer.service.VolunteerService;
import org.sfa.volunteer.util.MessageSourceUtil;
import org.sfa.volunteer.util.ResponseBuilder;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** Error responses, caller claims and Spring startup of the identity document Lambda (#118). */
@ExtendWith(MockitoExtension.class)
class IdentityDocumentHandlerErrorTest {

    private static final String METADATA = "/identity-document/metadata";
    private static final String USER_ID = "SID-001";
    private static final String EMAIL = "owner@example.org";
    private static final String BODY = "{\"userId\":\"SID-001\",\"documentSlot\":1}";
    private static final String CONTEXT_FIELD = "springContext";
    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    @Mock private UserService userService;
    @Mock private VolunteerService volunteerService;
    @Mock private IdentityDocumentStorageService storage;
    @Mock private MessageSourceUtil messages;

    private IdentityDocumentHandler handler;
    private Object originalContext;

    @BeforeEach
    void setUp() {
        originalContext = ReflectionTestUtils.getField(IdentityDocumentHandler.class, CONTEXT_FIELD);
        handler = new IdentityDocumentHandler(userService, volunteerService, storage,
                new ResponseBuilder(messages), messages, VALIDATOR);
    }

    @AfterEach
    void restoreContext() {
        ReflectionTestUtils.setField(IdentityDocumentHandler.class, CONTEXT_FIELD, originalContext);
    }

    private APIGatewayProxyResponseEvent post(Object claims, String body) {
        var context = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        context.setAuthorizer(Map.of("claims", claims));
        return handler.handleRequest(new APIGatewayProxyRequestEvent()
                .withHttpMethod("POST")
                .withResource(METADATA)
                .withBody(body)
                .withRequestContext(context), null);
    }

    private APIGatewayProxyResponseEvent postAsOwner() {
        return post(Map.of("email", EMAIL), BODY);
    }

    private void metadataFailsWith(Exception error) throws Exception {
        when(userService.isEmailOwnedByUser(USER_ID, EMAIL)).thenReturn(true);
        when(volunteerService.getIdentityDocumentMetadata(USER_ID, 1)).thenThrow(error);
    }

    @Test
    void missingEventReturns400() {
        assertEquals(400, handler.handleRequest(null, null).getStatusCode());
    }

    @Test
    void unknownUserReturns404() {
        when(userService.isEmailOwnedByUser(USER_ID, EMAIL)).thenThrow(new UserNotFoundException(USER_ID));

        assertEquals(404, postAsOwner().getStatusCode());
    }

    @Test
    void otherVolunteerErrorReturns500() throws Exception {
        metadataFailsWith(new VolunteerException("VOLUNTEER_EXISTS", USER_ID));

        assertEquals(500, postAsOwner().getStatusCode());
    }

    @Test
    void clientErrorKeepsItsStatusAndReason() throws Exception {
        metadataFailsWith(new ResponseStatusException(HttpStatus.CONFLICT, "Try again"));

        APIGatewayProxyResponseEvent response = postAsOwner();

        assertEquals(409, response.getStatusCode());
        assertTrue(response.getBody().contains("Try again"));
    }

    @Test
    void serverErrorHidesItsReason() throws Exception {
        metadataFailsWith(new ResponseStatusException(HttpStatus.BAD_GATEWAY, "internal detail"));

        APIGatewayProxyResponseEvent response = postAsOwner();

        assertEquals(502, response.getStatusCode());
        assertFalse(response.getBody().contains("internal detail"));
    }

    @Test
    void unexpectedErrorReturns500WithoutDetails() throws Exception {
        metadataFailsWith(new IllegalStateException("internal detail"));

        APIGatewayProxyResponseEvent response = postAsOwner();

        assertEquals(500, response.getStatusCode());
        assertFalse(response.getBody().contains("internal detail"));
    }

    @Test
    void unreadableClaimsReturn403() {
        assertEquals(403, post("not a map", BODY).getStatusCode());
        verifyNoInteractions(userService, volunteerService);
    }

    @Test
    void missingEmailClaimReturns403() {
        assertEquals(403, post(Map.of("sub", "123"), BODY).getStatusCode());
        verifyNoInteractions(userService, volunteerService);
    }

    @Test
    void groupsSentAsAListAreRecognised() throws Exception {
        APIGatewayProxyResponseEvent response = post(
                Map.of("email", "admin@example.org", "cognito:groups", List.of("Volunteers", "Admins")), BODY);

        assertEquals(204, response.getStatusCode());
        verify(volunteerService).getIdentityDocumentMetadata(USER_ID, 1);
        verifyNoInteractions(userService);
    }

    @Test
    void nullJsonBodyReturns400() {
        assertEquals(400, post(Map.of("email", EMAIL), "null").getStatusCode());
    }

    /** The AWS initializer prints the Lambda's environment, including DB passwords, to the logs. */
    @Test
    void startsSpringOnceWithoutTheInitializerThatLogsTheEnvironment() {
        ReflectionTestUtils.setField(IdentityDocumentHandler.class, CONTEXT_FIELD, null);
        ConfigurableApplicationContext context = mock(ConfigurableApplicationContext.class);
        SpringApplication application = mock(SpringApplication.class);
        ApplicationContextInitializer<?> kept = mock(ApplicationContextInitializer.class);
        doReturn(Set.of(kept, mock(AwsSpringWebRuntimeInitializer.class))).when(application).getInitializers();
        when(application.run()).thenReturn(context);

        try (MockedConstruction<SpringApplicationBuilder> builders = mockConstruction(
                SpringApplicationBuilder.class,
                withSettings().defaultAnswer(RETURNS_SELF),
                (builder, settings) -> doReturn(application).when(builder).build())) {

            new IdentityDocumentHandler();
            new IdentityDocumentHandler();

            assertEquals(1, builders.constructed().size());
        }
        verify(application).setInitializers(List.of(kept));
        verify(application).run();
    }
}
