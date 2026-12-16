package org.sfa.volunteer.service.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sfa.volunteer.dto.request.SaveUserSkillsRequest;
import org.sfa.volunteer.dto.response.UserSkillsResponse;
import org.sfa.volunteer.exception.UserNotFoundException;
import org.sfa.volunteer.model.UserSkills;
import org.sfa.volunteer.repository.UserRepository;
import org.sfa.volunteer.repository.UserSkillRepository;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SkillsServiceImplTest {

    private static final String USER_ID = "SID-1";

    @Mock
    private UserRepository userRepository;
    @Mock
    private UserSkillRepository userSkillRepository;

    @InjectMocks
    private SkillsServiceImpl service;

    private static SaveUserSkillsRequest request(String userId, List<String> catIds) {
        return SaveUserSkillsRequest.builder().step(2).userId(userId).catIds(catIds).build();
    }

    // ── Happy path ────────────────────────────────────────────────────────────

    @Test
    void savesSkillsAndReturnsResponse() {
        when(userRepository.existsById(USER_ID)).thenReturn(true);
        List<String> catIds = List.of("1.1", "4.3", "0.1.2");

        UserSkillsResponse response = service.saveUserSkills(request(USER_ID, catIds));

        assertThat(response.getUserId()).isEqualTo(USER_ID);
        assertThat(response.getSkills()).containsExactlyElementsOf(catIds);
        assertThat(response.getSkillLevels()).containsOnlyKeys("1.1", "4.3", "0.1.2");
        assertThat(response.getSkillLevels().values()).containsOnlyNulls();
    }

    @Test
    void deletesExistingSkillsBeforeSaving() {
        when(userRepository.existsById(USER_ID)).thenReturn(true);

        service.saveUserSkills(request(USER_ID, List.of("1.1")));

        verify(userSkillRepository).deleteByIdUserId(USER_ID);
    }

    @Test
    void savesAllCatIdsAsUserSkillEntities() {
        when(userRepository.existsById(USER_ID)).thenReturn(true);
        List<String> catIds = List.of("1.1", "4.3");

        service.saveUserSkills(request(USER_ID, catIds));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<UserSkills>> captor = ArgumentCaptor.forClass(List.class);
        verify(userSkillRepository).saveAll(captor.capture());
        List<UserSkills> saved = captor.getValue();
        assertThat(saved).hasSize(2);
        assertThat(saved.get(0).getId().getUserId()).isEqualTo(USER_ID);
        assertThat(saved.get(0).getId().getCatId()).isEqualTo("1.1");
        assertThat(saved.get(1).getId().getCatId()).isEqualTo("4.3");
    }

    @Test
    void advancesWizardStageToThree() {
        when(userRepository.existsById(USER_ID)).thenReturn(true);

        service.saveUserSkills(request(USER_ID, List.of("1.1")));

        verify(userRepository).advanceVolunteerStage(eq(USER_ID), eq(3), any());
    }

    // ── catId format validation ───────────────────────────────────────────────

    @ParameterizedTest
    @ValueSource(strings = {"1.1", "4.3", "0.1", "4.3.1", "10.20.30"})
    void acceptsValidCatIdFormats(String catId) {
        when(userRepository.existsById(USER_ID)).thenReturn(true);

        UserSkillsResponse response = service.saveUserSkills(request(USER_ID, List.of(catId)));

        assertThat(response.getSkills()).containsExactly(catId);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "0", "123", "abc", "1.", ".1", "1.1.1a"})
    void rejectsNonLeafCatIds(String badCatId) {
        assertThatThrownBy(() -> service.saveUserSkills(request(USER_ID, List.of(badCatId))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid category id");

        verify(userRepository, never()).existsById(any());
    }

    @Test
    void rejectsFirstInvalidIdInMixedList() {
        assertThatThrownBy(() ->
                service.saveUserSkills(request(USER_ID, List.of("1.1", "2", "3.1"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("2");
    }

    // ── userId validation ─────────────────────────────────────────────────────

    @Test
    void rejectsNullUserId() {
        assertThatThrownBy(() -> service.saveUserSkills(request(null, List.of("1.1"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId is required");

        verify(userRepository, never()).existsById(any());
    }

    @Test
    void rejectsBlankUserId() {
        assertThatThrownBy(() -> service.saveUserSkills(request("  ", List.of("1.1"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId is required");

        verify(userRepository, never()).existsById(any());
    }

    // ── catIds validation ─────────────────────────────────────────────────────

    @Test
    void rejectsNullCatIds() {
        assertThatThrownBy(() -> service.saveUserSkills(request(USER_ID, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("catIds is required");

        verify(userRepository, never()).existsById(any());
    }

    @Test
    void rejectsEmptyCatIds() {
        assertThatThrownBy(() -> service.saveUserSkills(request(USER_ID, List.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("catIds must not be empty");

        verify(userRepository, never()).existsById(any());
    }

    // ── user existence ────────────────────────────────────────────────────────

    @Test
    void throwsUserNotFoundWhenUserDoesNotExist() {
        when(userRepository.existsById(USER_ID)).thenReturn(false);

        assertThatThrownBy(() -> service.saveUserSkills(request(USER_ID, List.of("1.1"))))
                .isInstanceOf(UserNotFoundException.class);

        verify(userSkillRepository, never()).deleteByIdUserId(any());
        verify(userSkillRepository, never()).saveAll(any());
        verify(userRepository, never()).advanceVolunteerStage(any(), anyInt(), any());
    }
}
