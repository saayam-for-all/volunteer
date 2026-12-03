package org.sfa.volunteer.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import org.sfa.volunteer.dto.request.CreateMeetingRequest;
import org.sfa.volunteer.dto.response.MeetingResponse;
import org.sfa.volunteer.entities.Meeting;
import org.sfa.volunteer.entities.MeetingParticipant;
import org.sfa.volunteer.repository.MeetingParticipantRepository;
import org.sfa.volunteer.repository.MeetingRepository;
import org.sfa.volunteer.service.EmailService;
import org.sfa.volunteer.service.ZoomService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class ZoomServiceImpl implements ZoomService {

    private static final String ZOOM_TIMEZONE = "America/New_York";

    private final WebClient zoomWebClient;
    private final MeetingRepository meetingRepository;
    private final MeetingParticipantRepository participantRepository;
    private final EmailService emailService;
    private final TransactionTemplate transactionTemplate;

    @Value("${zoom.oauth.account-id}")
    private String accountId;

    @Value("${zoom.oauth.client-id}")
    private String clientId;

    @Value("${zoom.oauth.client-secret}")
    private String clientSecret;

    public ZoomServiceImpl(WebClient zoomWebClient,
                           MeetingRepository meetingRepository,
                           MeetingParticipantRepository participantRepository,
                           EmailService emailService,
                           TransactionTemplate transactionTemplate) {
        this.zoomWebClient = zoomWebClient;
        this.meetingRepository = meetingRepository;
        this.participantRepository = participantRepository;
        this.emailService = emailService;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public String getAccessToken() {
        String credentials = Base64.getEncoder()
                .encodeToString((clientId + ":" + clientSecret).getBytes());

        JsonNode response = WebClient.create("https://zoom.us")
                .post()
                .uri(uriBuilder -> uriBuilder
                        .path("/oauth/token")
                        .queryParam("grant_type", "account_credentials")
                        .queryParam("account_id", accountId)
                        .build())
                .header("Authorization", "Basic " + credentials)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .retrieve()
                .bodyToMono(JsonNode.class)
                .block();

        if (response == null || !response.hasNonNull("access_token")) {
            throw new IllegalStateException("Zoom did not return an access token");
        }
        return response.get("access_token").asText();
    }

    @Override
    public MeetingResponse createMeeting(CreateMeetingRequest request) {
        // 1. Validate everything that the meetings / meeting_participants tables require
        //    BEFORE creating anything in Zoom, so a bad request never leaves an orphan Zoom meeting.
        LocalDateTime start = request.startTime();
        LocalDateTime end = start.plusMinutes(request.durationMinutes());
        if (!end.toLocalDate().equals(start.toLocalDate())) {
            // meetings stores one meeting_date with start_time/end_time and checks end_time > start_time
            throw new IllegalArgumentException("Meeting must start and end on the same day");
        }

        if (!meetingRepository.userExists(request.hostUserId())) {
            throw new IllegalArgumentException("hostUserId does not match an existing user: " + request.hostUserId());
        }

        List<String> attendeeEmails = request.attendeeEmails().stream()
                .map(e -> e.trim())
                .distinct()
                .toList();
        Map<String, String> userIdByEmail = resolveParticipantUserIds(attendeeEmails);

        // 2. Create the meeting in Zoom
        String accessToken = getAccessToken();

        Map<String, Object> settings = new HashMap<>();
        settings.put("host_video", true);
        settings.put("participant_video", true);
        settings.put("join_before_host", false);
        settings.put("mute_upon_entry", true);
        settings.put("audio", "both");

        Map<String, Object> meetingData = new HashMap<>();
        meetingData.put("topic", request.topic());
        meetingData.put("type", 2); // Scheduled meeting
        meetingData.put("start_time", start.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        meetingData.put("duration", request.durationMinutes());
        meetingData.put("timezone", ZOOM_TIMEZONE);
        meetingData.put("settings", settings);

        JsonNode zoomMeeting = zoomWebClient.post()
                .uri("/users/me/meetings")
                .header("Authorization", "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(meetingData)
                .retrieve()
                .bodyToMono(JsonNode.class)
                .block();

        if (zoomMeeting == null || !zoomMeeting.hasNonNull("id")) {
            throw new IllegalStateException("Zoom did not return a meeting id");
        }

        String meetingId = zoomMeeting.get("id").asText();
        String joinUrl = zoomMeeting.path("join_url").asText(null);
        String startUrl = zoomMeeting.path("start_url").asText(null);
        String password = zoomMeeting.path("password").asText("");

        // 3. Save the meeting and its participants together
        Meeting meeting = Meeting.builder()
                .meetingId(meetingId)
                .meetingDate(start.toLocalDate())
                .startTime(start.toLocalTime())
                .endTime(end.toLocalTime())
                .cohostId(request.hostUserId())
                .joinUrl(joinUrl)
                .startUrl(startUrl)
                .build();

        transactionTemplate.executeWithoutResult(status -> {
            meetingRepository.save(meeting);
            List<MeetingParticipant> participants = new ArrayList<>();
            for (String userId : new LinkedHashSet<>(userIdByEmail.values())) {
                participants.add(new MeetingParticipant(meetingId, userId));
            }
            participantRepository.saveAll(participants);
        });

        // 4. Email the invites after the meeting is saved
        emailService.sendMeetingInvites(attendeeEmails, request.topic(), joinUrl, start.toString());

        return new MeetingResponse(
                meetingId,
                request.topic(),
                joinUrl,
                startUrl,
                password,
                meeting.getMeetingDate(),
                meeting.getStartTime(),
                meeting.getEndTime(),
                request.durationMinutes(),
                request.hostUserId(),
                attendeeEmails);
    }

    /**
     * meeting_participants.participant_id must be a users.user_id, so every attendee email
     * has to belong to a registered user. Returns email -> user_id in request order.
     */
    private Map<String, String> resolveParticipantUserIds(List<String> attendeeEmails) {
        Set<String> lowerCaseEmails = new LinkedHashSet<>();
        attendeeEmails.forEach(e -> lowerCaseEmails.add(e.toLowerCase(Locale.ROOT)));

        Map<String, String> userIdByLowerEmail = new HashMap<>();
        for (MeetingRepository.UserIdEmail row : meetingRepository.findUserIdsByEmails(lowerCaseEmails)) {
            // if two users share an email, keep the first one returned
            userIdByLowerEmail.putIfAbsent(row.getEmail().toLowerCase(Locale.ROOT), row.getUserId());
        }

        Map<String, String> result = new LinkedHashMap<>();
        List<String> unknown = new ArrayList<>();
        for (String email : attendeeEmails) {
            String userId = userIdByLowerEmail.get(email.toLowerCase(Locale.ROOT));
            if (userId == null) {
                unknown.add(email);
            } else {
                result.put(email, userId);
            }
        }
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException("These attendee emails do not belong to registered users: "
                    + String.join(", ", unknown));
        }
        return result;
    }
}
