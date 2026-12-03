package org.sfa.volunteer.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.LocalDateTime;
import java.util.List;

public record CreateMeetingRequest(
        @NotBlank(message = "topic is required")
        String topic,

        @NotNull(message = "startTime is required")
        @Future(message = "startTime must be in the future")
        LocalDateTime startTime,

        @NotNull(message = "durationMinutes is required")
        @Positive(message = "durationMinutes must be greater than 0")
        @Max(value = 1440, message = "durationMinutes must be at most 1440")
        Integer durationMinutes,

        @NotBlank(message = "hostUserId is required")
        String hostUserId,

        @NotEmpty(message = "attendeeEmails must contain at least one email")
        List<@NotBlank(message = "attendee email cannot be blank") @Email(message = "attendee email is invalid") String> attendeeEmails
) {}
