package org.sfa.volunteer.dto.response;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;

import java.time.LocalDate;

@Builder
public record CreateUserResponse(
        @NotBlank String firstName,
        String middleName,
        String lastName,
        @NotBlank @Email String email,
        String phoneNumber,
        @NotBlank String userId,
        String countryName,
        @JsonProperty("is_eu") Boolean isEu,
        @JsonProperty("external_auth_provider") String externalAuthProvider
) {
}
