package org.sfa.volunteer.model;

import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class UserCategoryMapId implements Serializable {

    private String userId;
    private Long userCategoryId;
}