package org.sfa.volunteer.dto.response;

import lombok.Builder;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.awt.*;
import java.time.LocalDate;
import java.time.ZonedDateTime;

@Builder
public record UserProfileResponse(
        String id,
        String firstName,
        String middleName,
        String lastName,
        String fullName,
        String emailAddress,
        String phoneNumber,
        String timeZone,
        @JsonProperty("is_eu") Boolean isEu,
        @JsonProperty("external_auth_provider") String externalAuthProvider,
        String profilePicturePath,
        String addressLine1,
        String addressLine2,
        String addressLine3,
        String city,
        String zipCode,
        ZonedDateTime lastUpdateDate,
        String stateName,
        String countryName,
        String userStatus,
        String userCategory,
        Point  lastLocation,
        String gender,
        @JsonFormat(pattern = "yyyy-MM-dd") LocalDate dob,
        Long language1,
        Long language2,
        Long language3,
        Integer promotionWizardStage,
        ZonedDateTime promotionWizardLastUpdateDate) {
}
