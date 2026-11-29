package org.sfa.volunteer.repository;

import org.sfa.volunteer.model.UserCategoryMap;
import org.sfa.volunteer.model.UserCategoryMapId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserCategoryMapRepository
        extends JpaRepository<UserCategoryMap, UserCategoryMapId> {

    Optional<UserCategoryMap> findByUserId(String userId);

    boolean existsByUserId(String userId);

    void deleteByUserId(String userId);
}