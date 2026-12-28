package org.sfa.volunteer.handler;

import com.amazonaws.serverless.proxy.spring.AwsSpringWebRuntimeInitializer;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sfa.volunteer.service.OrganizationService;
import org.sfa.volunteer.util.MessageSourceUtil;
import org.sfa.volunteer.util.ResponseBuilder;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** The router as Lambda creates it: one Spring context shared by all organization handlers (#74). */
@ExtendWith(MockitoExtension.class)
class OrganizationHandlerStartupTest {

    private static final String CONTEXT_FIELD = "springContext";
    private static final String ORGANIZATION = "{\"orgName\":\"Food Bank\",\"zipCode\":\"21250\"}";

    @Mock private ConfigurableApplicationContext context;
    @Mock private OrganizationService organizationService;
    @Mock private ResponseBuilder responseBuilder;
    @Mock private MessageSourceUtil messages;

    private Object originalContext;

    @BeforeEach
    void setUp() {
        originalContext = ReflectionTestUtils.getField(OrganizationHandlerBase.class, CONTEXT_FIELD);
        when(context.getBean(OrganizationService.class)).thenReturn(organizationService);
        when(context.getBean(ResponseBuilder.class)).thenReturn(responseBuilder);
        when(context.getBean(MessageSourceUtil.class)).thenReturn(messages);
    }

    @AfterEach
    void restoreContext() {
        ReflectionTestUtils.setField(OrganizationHandlerBase.class, CONTEXT_FIELD, originalContext);
    }

    private OrganizationRouterHandler routerWithRunningContext() {
        ReflectionTestUtils.setField(OrganizationHandlerBase.class, CONTEXT_FIELD, context);
        return new OrganizationRouterHandler();
    }

    private static APIGatewayProxyRequestEvent event(String method, String resource, String body) {
        return new APIGatewayProxyRequestEvent().withHttpMethod(method).withResource(resource).withBody(body);
    }

    @Test
    void createReturns201() {
        APIGatewayProxyResponseEvent response = routerWithRunningContext()
                .handleRequest(event("POST", "/organizations", ORGANIZATION), null);

        assertEquals(201, response.getStatusCode());
        verify(organizationService).createOrganization(any());
    }

    @Test
    void updateReadsBase64BodyAndReturns200() {
        String encoded = Base64.getEncoder().encodeToString(ORGANIZATION.getBytes(StandardCharsets.UTF_8));

        APIGatewayProxyResponseEvent response = routerWithRunningContext()
                .handleRequest(event("PUT", "/organizations/{orgId}", encoded)
                        .withIsBase64Encoded(true)
                        .withPathParameters(Map.of("orgId", "ORG-1")), null);

        assertEquals(200, response.getStatusCode());
        verify(organizationService).updateOrganization(eq("ORG-1"), any());
    }

    /** The AWS initializer prints the Lambda's environment, including DB passwords, to the logs. */
    @Test
    void startsSpringOnceWithoutTheInitializerThatLogsTheEnvironment() {
        ReflectionTestUtils.setField(OrganizationHandlerBase.class, CONTEXT_FIELD, null);
        SpringApplication application = mock(SpringApplication.class);
        ApplicationContextInitializer<?> kept = mock(ApplicationContextInitializer.class);
        doReturn(Set.of(kept, mock(AwsSpringWebRuntimeInitializer.class))).when(application).getInitializers();
        when(application.run()).thenReturn(context);

        try (MockedConstruction<SpringApplicationBuilder> builders = mockConstruction(
                SpringApplicationBuilder.class,
                withSettings().defaultAnswer(RETURNS_SELF),
                (builder, settings) -> doReturn(application).when(builder).build())) {

            new OrganizationRouterHandler();

            assertEquals(1, builders.constructed().size());
        }
        verify(application).setInitializers(List.of(kept));
        verify(application).run();
    }
}
