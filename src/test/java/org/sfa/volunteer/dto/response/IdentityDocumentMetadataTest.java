package org.sfa.volunteer.dto.response;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.sfa.volunteer.model.DocumentStatus;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class IdentityDocumentMetadataTest {

    // Same mapper setup as IdentityDocumentHandler;
    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void expiresOnIsSerializedAsIsoDateString() throws Exception {
        IdentityDocumentMetadata metadata = new IdentityDocumentMetadata(
                "passport.pdf", LocalDate.of(2027, 12, 31), DocumentStatus.VALID);

        String json = mapper.writeValueAsString(metadata);

        assertThat(json).contains("\"expiresOn\":\"2027-12-31\"");
    }
}
