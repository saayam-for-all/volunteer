package org.sfa.volunteer.service.impl;

import jakarta.transaction.Transactional;
import org.sfa.volunteer.dto.request.SaveUserSkillsRequest;
import org.sfa.volunteer.dto.response.UserSkillsResponse;
import org.sfa.volunteer.exception.UserNotFoundException;
import org.sfa.volunteer.model.SkillLevel;
import org.sfa.volunteer.model.UserSkillId;
import org.sfa.volunteer.model.UserSkills;
import org.sfa.volunteer.repository.UserRepository;
import org.sfa.volunteer.repository.UserSkillRepository;
import org.sfa.volunteer.service.SkillsService;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Service
@Transactional
public class SkillsServiceImpl implements SkillsService {

    private static final int WIZARD_STAGE = 3;
    // Accepts "1.1", "4.3.1", "0.1" but rejects plain integers like "1"
    private static final Pattern CAT_ID_PATTERN = Pattern.compile("\\d+(\\.\\d+)+");

    private final UserRepository userRepository;
    private final UserSkillRepository userSkillRepository;

    public SkillsServiceImpl(UserRepository userRepository, UserSkillRepository userSkillRepository) {
        this.userRepository = userRepository;
        this.userSkillRepository = userSkillRepository;
    }

    @Override
    public UserSkillsResponse saveUserSkills(SaveUserSkillsRequest request) {
        String userId = request.userId();
        List<String> catIds = request.catIds();

        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId is required");
        }
        if (catIds == null) {
            throw new IllegalArgumentException("catIds is required");
        }
        if (catIds.isEmpty()) {
            throw new IllegalArgumentException("catIds must not be empty");
        }

        List<String> invalid = catIds.stream()
                .filter(id -> id == null || !CAT_ID_PATTERN.matcher(id).matches())
                .toList();
        if (!invalid.isEmpty()) {
            throw new IllegalArgumentException("Invalid category id: " + invalid.get(0));
        }

        if (!userRepository.existsById(userId)) {
            throw new UserNotFoundException(userId);
        }

        userSkillRepository.deleteByIdUserId(userId);

        List<UserSkills> skills = catIds.stream()
                .map(catId -> UserSkills.builder().id(new UserSkillId(userId, catId)).build())
                .toList();
        userSkillRepository.saveAll(skills);

        userRepository.advanceVolunteerStage(userId, WIZARD_STAGE, ZonedDateTime.now(ZoneId.of("UTC")));

        Map<String, SkillLevel> skillLevels = new LinkedHashMap<>();
        catIds.forEach(id -> skillLevels.put(id, null));
        return new UserSkillsResponse(userId, List.copyOf(catIds), skillLevels);
    }
}
