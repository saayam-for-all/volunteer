package org.sfa.volunteer.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Builder;

import java.time.LocalDate;

@Builder
public record CreateUserRequest(
        @NotBlank String firstName,
        String middleName,
        String lastName,
        @NotBlank @Email String email,
        String phoneNumber,
        String countryCode,
        String external_auth_provider
) {
}
