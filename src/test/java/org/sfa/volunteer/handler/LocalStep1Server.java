package org.sfa.volunteer.handler;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Local-only test server for Postman. NOT part of the Lambda jar (it lives under src/test).
 * <p>
 * Runs the real {@link UpdateVolunteerStep1Handler} on http://localhost:8085/VolunteerStep1
 * (or the port given as the first argument),
 * turning each HTTP request into the same event API Gateway sends to the Lambda.
 * <p>
 * API Gateway's Cognito authorizer can't run locally, so the signed-in user's email is taken
 * from the {@code X-Test-Email} header and placed where the authorizer would put it
 * (requestContext.authorizer.claims.email). Leave the header out to test the 401.
 * <p>
 * Uses the database in src/main/resources/application.properties, so requests that succeed
 * really save data there.
 */
public final class LocalStep1Server {

    private static final int DEFAULT_PORT = 8085;

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : DEFAULT_PORT;
        System.out.println("Starting Spring (connecting to the database)...");
        UpdateVolunteerStep1Handler handler = new UpdateVolunteerStep1Handler();

        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", port), 0);
        server.createContext("/VolunteerStep1", exchange -> handle(handler, exchange));
        server.start();
        System.out.println("Ready: http://localhost:" + port + "/VolunteerStep1   (Ctrl+C to stop)");
    }

    private static void handle(UpdateVolunteerStep1Handler handler, HttpExchange exchange) throws IOException {
        try {
            APIGatewayProxyRequestEvent event = toEvent(exchange);
            APIGatewayProxyResponseEvent response = handler.handleRequest(event, null);

            if (response.getHeaders() != null) {
                response.getHeaders().forEach((k, v) -> exchange.getResponseHeaders().add(k, v));
            }
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            byte[] body = response.getBody() == null ? new byte[0]
                    : response.getBody().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(response.getStatusCode(), body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            }
        } finally {
            exchange.close();
        }
    }

    private static APIGatewayProxyRequestEvent toEvent(HttpExchange exchange) throws IOException {
        Map<String, String> headers = new HashMap<>();
        exchange.getRequestHeaders().forEach((k, v) -> headers.put(k, String.join(",", v)));

        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);

        var context = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        String email = exchange.getRequestHeaders().getFirst("X-Test-Email");
        if (email != null && !email.isBlank()) {
            context.setAuthorizer(Map.of("claims", Map.of("email", email)));
        }

        return new APIGatewayProxyRequestEvent()
                .withHttpMethod(exchange.getRequestMethod())
                .withPath(exchange.getRequestURI().getPath())
                .withHeaders(headers)
                .withQueryStringParameters(query(exchange.getRequestURI().getRawQuery()))
                .withBody(body.isEmpty() ? null : body)
                .withIsBase64Encoded(false)
                .withRequestContext(context);
    }

    private static Map<String, String> query(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) return null;
        Map<String, String> params = new HashMap<>();
        for (String pair : rawQuery.split("&")) {
            int eq = pair.indexOf('=');
            String key = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8);
            String value = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
            params.put(key, value);
        }
        return params;
    }
}
