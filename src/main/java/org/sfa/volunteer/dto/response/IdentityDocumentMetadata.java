package org.sfa.volunteer.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import org.sfa.volunteer.model.DocumentStatus;

import java.time.LocalDate;

public record IdentityDocumentMetadata(
        String documentName,
        @JsonFormat(pattern = "yyyy-MM-dd") LocalDate expiresOn,
        DocumentStatus status
) {}