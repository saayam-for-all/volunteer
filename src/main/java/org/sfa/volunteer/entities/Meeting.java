package org.sfa.volunteer.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Maps to virginia_dev_saayam_rdbms.meetings (ba#80 Zoom meetings).
 * meeting_id stores the Zoom meeting id. last_updated_at is filled by the DB default.
 */
@Entity
@Table(name = "meetings")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Meeting {

    @Id
    @Column(name = "meeting_id", nullable = false, length = 255)
    private String meetingId;

    @Column(name = "meeting_date", nullable = false)
    private LocalDate meetingDate;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    @Column(name = "cohost_id", nullable = false, length = 255)
    private String cohostId;

    @Column(name = "join_url", columnDefinition = "text")
    private String joinUrl;

    @Column(name = "start_url", columnDefinition = "text")
    private String startUrl;
}
