package org.sfa.volunteer.repository;

import org.sfa.volunteer.entities.MeetingParticipant;
import org.sfa.volunteer.entities.MeetingParticipantId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface MeetingParticipantRepository extends JpaRepository<MeetingParticipant, MeetingParticipantId> {
}
