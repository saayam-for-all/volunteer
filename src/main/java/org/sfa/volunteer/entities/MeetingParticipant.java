package org.sfa.volunteer.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Maps to virginia_dev_saayam_rdbms.meeting_participants (PK: meeting_id + participant_id).
 * participant_id is a users.user_id. last_updated_at is filled by the DB default.
 */
@Entity
@Table(name = "meeting_participants")
@IdClass(MeetingParticipantId.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class MeetingParticipant {

    @Id
    @Column(name = "meeting_id", nullable = false, length = 255)
    private String meetingId;

    @Id
    @Column(name = "participant_id", nullable = false, length = 255)
    private String participantId;
}
