package org.sfa.volunteer.dto.request;

import jakarta.validation.constraints.NotBlank;
import com.fasterxml.jackson.annotation.JsonAlias;
import lombok.Builder;

@Builder
public record CheckUserExistsRequest(
        @NotBlank(message = "First name is required") String firstName,
        String email,
        String phone,
        @JsonAlias("country") String countryCode
) {
}
