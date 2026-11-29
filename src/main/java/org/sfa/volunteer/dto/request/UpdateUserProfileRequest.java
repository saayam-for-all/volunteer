package org.sfa.volunteer.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;

import java.awt.*;
import java.time.ZonedDateTime;
import java.time.LocalDate;

@Builder
public record UpdateUserProfileRequest(
        String userId,
        String countryCode,
        @JsonProperty("is_eu") Boolean isEu,
        @JsonProperty("state_code") String stateCode,
        String firstName,
        String middleName,
        String lastName,
        String email,
        String phoneNumber,
        String timeZone,
        String gender,
        Long language1,
        Long language2,
        Long language3,
        String addressLine1,
        String addressLine2,
        String addressLine3,
        String cityName,
        String zipCode,
        LocalDate dob
    )
        {
}
