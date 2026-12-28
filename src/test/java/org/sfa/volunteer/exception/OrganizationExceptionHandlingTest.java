package org.sfa.volunteer.exception;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sfa.volunteer.dto.common.SaayamStatusCode;
import org.sfa.volunteer.util.MessageSourceUtil;
import org.sfa.volunteer.util.ResponseBuilder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Error responses added to GlobalExceptionHandler for the organization APIs (#74). */
class OrganizationExceptionHandlingTest {

    private final FailureController controller = new FailureController();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var source = new ResourceBundleMessageSource();
        source.setBasename("lang/messages");
        var messages = new MessageSourceUtil(source);
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler(messages, new ResponseBuilder(messages)))
                .build();
    }

    @Test
    void unknownOrganizationReturns404() throws Exception {
        controller.error = new OrganizationNotFoundException("ORG-1");

        mvc.perform(get("/test/failure"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.saayamCode").value(SaayamStatusCode.ORGANIZATION_NOT_FOUND.getCode()));
    }

    @Test
    void invalidArgumentReturns400WithItsMessage() throws Exception {
        controller.error = new IllegalArgumentException("Invalid organization type");

        mvc.perform(get("/test/failure"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.saayamCode").value(SaayamStatusCode.BAD_REQUEST.getCode()))
                .andExpect(jsonPath("$.message").value("Invalid organization type"));
    }

    @RestController
    static class FailureController {
        RuntimeException error;

        @GetMapping("/test/failure")
        public void fail() {
            throw error;
        }
    }
}
