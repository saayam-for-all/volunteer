package org.sfa.volunteer.repository;

import java.util.List;

import org.sfa.volunteer.model.UserSkillId;
import org.sfa.volunteer.model.UserSkills;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface UserSkillRepository extends JpaRepository<UserSkills, UserSkillId> {

    List<UserSkills> findByIdUserIdOrderByIdCatIdAsc(String userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from UserSkills s where s.id.userId = :userId")
    void deleteByIdUserId(@Param("userId") String userId);
}
