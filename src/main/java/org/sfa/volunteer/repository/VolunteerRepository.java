package org.sfa.volunteer.repository;

import org.sfa.volunteer.model.Volunteer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface VolunteerRepository extends JpaRepository<Volunteer, String> {

    Volunteer findVolunteerByUserId(String userId);
    Optional<Volunteer> findByUser_Id(String userId);
}
