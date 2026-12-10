package org.sfa.volunteer;

import org.junit.jupiter.api.Test;
import org.sfa.volunteer.util.Cors;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CorsTest {

    @Test
    void headersContainHandlerCorsPolicy() {
        Map<String, String> headers = Cors.headers("POST,OPTIONS");

        assertEquals("*", headers.get("Access-Control-Allow-Origin"));
        assertEquals("POST,OPTIONS", headers.get("Access-Control-Allow-Methods"));

        String allowedHeaders = headers.get("Access-Control-Allow-Headers");
        assertTrue(allowedHeaders.contains("Content-Type"));
        assertTrue(allowedHeaders.contains("Authorization"));
        assertTrue(allowedHeaders.contains("Accept-Language"));
    }
}
