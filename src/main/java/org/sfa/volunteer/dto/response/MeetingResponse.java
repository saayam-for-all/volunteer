package org.sfa.volunteer.dto.response;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public record MeetingResponse(
        String meetingId,
        String topic,
        String joinUrl,
        String startUrl,
        String password,
        LocalDate meetingDate,
        LocalTime startTime,
        LocalTime endTime,
        Integer durationMinutes,
        String hostUserId,
        List<String> attendeeEmails
) {}
