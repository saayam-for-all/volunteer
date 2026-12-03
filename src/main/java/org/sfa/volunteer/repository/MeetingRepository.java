package org.sfa.volunteer.repository;

import org.sfa.volunteer.entities.Meeting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface MeetingRepository extends JpaRepository<Meeting, String> {

    /** Projection used to turn attendee emails into users.user_id values. */
    interface UserIdEmail {
        String getUserId();
        String getEmail();
    }

    // Native query on purpose: only reads user_id and email, so it does not depend on
    // every column of the User entity matching the users table.
    @Query(value = """
            SELECT user_id AS userId, primary_email_address AS email
            FROM users
            WHERE LOWER(primary_email_address) IN (:emails)
            """, nativeQuery = true)
    List<UserIdEmail> findUserIdsByEmails(@Param("emails") Collection<String> lowerCaseEmails);

    @Query(value = "SELECT COUNT(*) > 0 FROM users WHERE user_id = :userId", nativeQuery = true)
    boolean userExists(@Param("userId") String userId);
}
