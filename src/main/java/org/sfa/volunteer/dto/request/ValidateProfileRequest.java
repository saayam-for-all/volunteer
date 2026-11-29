package org.sfa.volunteer.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ValidateProfileRequest(
        @NotBlank String userId,
        @NotNull @JsonProperty("is_eu") Boolean isEu) {
}
