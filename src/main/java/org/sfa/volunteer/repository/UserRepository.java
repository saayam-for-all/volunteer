package org.sfa.volunteer.repository;
import org.sfa.volunteer.model.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, String> {


    @EntityGraph(attributePaths = {
            "country",
            "userStatus"
    })
    @Query("SELECT u FROM User u WHERE u.id = :userId")
    Optional<User> findByIdWithDetails(
            @Param("userId") String userId);

    List<User> findByPrimaryEmailAddress(String email);

    @Query("SELECT u FROM User u LEFT JOIN FETCH u.country WHERE LOWER(u.firstName) = LOWER(:firstName) AND LOWER(u.lastName) = LOWER(:lastName)")
    List<User> findByFirstNameAndLastNameIgnoreCase(@Param("firstName") String firstName, @Param("lastName") String lastName);

    @Query("SELECT u FROM User u LEFT JOIN FETCH u.country WHERE LOWER(u.firstName) = LOWER(:firstName)")
    List<User> findByFirstNameIgnoreCase(@Param("firstName") String firstName);
    List<User> findFirstByPrimaryEmailAddressIgnoreCase(String email);

    boolean existsByPrimaryEmailAddressIgnoreCase(String email);

    boolean existsByPrimaryEmailAddressIgnoreCaseAndIdNot(String email, String id);

    boolean existsByPrimaryPhoneNumber(String phoneNumber);

    boolean existsByPrimaryPhoneNumberAndIdNot(String phoneNumber, String id);

    Optional<User> findFirstByPrimaryEmailAddressOrderByLastUpdateDateDesc(String email);
    // fallback if lastUpdateDate is null/old data
    Optional<User> findFirstByPrimaryEmailAddressOrderByIdDesc(String email);
}
