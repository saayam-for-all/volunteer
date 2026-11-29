package org.sfa.volunteer.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.ZonedDateTime;

@Entity
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "user_category_map")
@IdClass(UserCategoryMapId.class)
public class UserCategoryMap {

    @Id
    @Column(name = "user_id", nullable = false)
    private String userId;

    @Id
    @Column(name = "user_category_id", nullable = false)
    private Long userCategoryId;

    @Column(name = "last_updated_at")
    private ZonedDateTime lastUpdatedAt;
}