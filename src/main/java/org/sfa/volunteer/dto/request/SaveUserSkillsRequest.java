package org.sfa.volunteer.dto.request;

import lombok.Builder;

import java.util.List;

@Builder
public record SaveUserSkillsRequest(
        Integer step,
        String userId,
        List<String> catIds
) {}
