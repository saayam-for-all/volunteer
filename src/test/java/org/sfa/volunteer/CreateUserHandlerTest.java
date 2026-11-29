package org.sfa.volunteer;

//package org.sfa.volunteer.handler;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import org.junit.jupiter.api.Test;
import org.sfa.volunteer.handler.CreateUserHandler;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CreateUserHandlerTest {

    @Test
    void testCreateUser() {

        // Arrange
        String requestBody = """
                {
                    "countryCode": "IN",
                    "firstName": "John",
                    "lastName": "Doe",
                    "primaryEmailAddress": "john.doe@example.com",
                    "primaryPhoneNumber": "9876543210"
                }
                """;

        APIGatewayProxyRequestEvent request =
                new APIGatewayProxyRequestEvent();

        request.setBody(requestBody);

        request.setHeaders(
                Map.of(
                        "Accept-Language", "en"
                )
        );

        // Act
        CreateUserHandler handler =
                new CreateUserHandler();

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(request, null);

        // Print result
        System.out.println("=================================");
        System.out.println("STATUS : " + response.getStatusCode());
        System.out.println("BODY   : " + response.getBody());
        System.out.println("=================================");

        // Assert
        assertNotNull(response);
        assertNotNull(response.getBody());
    }
}