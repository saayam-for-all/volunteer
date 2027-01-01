package org.sfa.volunteer.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sfa.volunteer.dto.request.VolunteerRequest;
import org.sfa.volunteer.dto.response.VolunteerResponse;
import org.sfa.volunteer.exception.UserNotFoundException;
import org.sfa.volunteer.model.User;
import org.sfa.volunteer.model.Volunteer;
import org.sfa.volunteer.repository.UserRepository;
import org.sfa.volunteer.repository.VolunteerRepository;
import org.sfa.volunteer.repository.VolunteerUserAvailabilityRepository;
import org.sfa.volunteer.service.impl.VolunteerServiceImpl;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VolunteerStep1ServiceTest {

    private static final String USER_ID = "SID-001";

    @Mock
    private VolunteerRepository volunteerRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private VolunteerUserAvailabilityRepository userAvailabilityRepository;

    @InjectMocks
    private VolunteerServiceImpl service;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "userAvailabilityRepository", userAvailabilityRepository);
    }

    private static VolunteerRequest accepted() {
        return VolunteerRequest.builder().step(1).userId(USER_ID).termsAndConditions(true).build();
    }

    private static User userAtStage(Integer stage) {
        User user = new User();
        user.setId(USER_ID);
        user.setVolunteerStage(stage);
        return user;
    }

    private void saveReturnsArgument() {
        when(volunteerRepository.saveAndFlush(any(Volunteer.class))).thenAnswer(inv -> {
            Volunteer volunteer = inv.getArgument(0);
            // Mirror the @MapsId assignment that happens when JPA flushes a new volunteer.
            volunteer.setId(volunteer.getUser().getId());
            return volunteer;
        });
    }

    @Test
    void createsVolunteerAndSetsProgressToOneOnFirstSubmit() {
        User user = userAtStage(null);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(volunteerRepository.findById(USER_ID)).thenReturn(Optional.empty());
        saveReturnsArgument();

        VolunteerResponse response = service.saveVolunteerStep1(accepted());

        ArgumentCaptor<Volunteer> saved = ArgumentCaptor.forClass(Volunteer.class);
        verify(volunteerRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getUser()).isSameAs(user);
        assertThat(saved.getValue().getTermsAndConditions()).isTrue();
        assertThat(saved.getValue().getTermsAcceptedAt()).isNotNull();
        assertThat(user.getVolunteerStage()).isEqualTo(1);
        assertThat(user.getVolunteerUpdateDate()).isNotNull();
        verify(userRepository).save(user);
        assertThat(response.userId()).isEqualTo(USER_ID);
        assertThat(response.termsAndConditions()).isTrue();
    }

    @Test
    void updatesExistingVolunteerOnResubmit() {
        User user = userAtStage(1);
        Volunteer existing = Volunteer.builder().user(user).termsAndConditions(true)
                .termsAcceptedAt(LocalDateTime.of(2026, 1, 1, 0, 0)).build();
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(volunteerRepository.findById(USER_ID)).thenReturn(Optional.of(existing));
        saveReturnsArgument();

        service.saveVolunteerStep1(accepted());

        verify(volunteerRepository).saveAndFlush(existing);
        assertThat(existing.getTermsAndConditions()).isTrue();
        assertThat(user.getVolunteerStage()).isEqualTo(1);
    }

    @Test
    void keepsOriginalAcceptanceDateOnResubmit() {
        LocalDateTime firstAccepted = LocalDateTime.of(2026, 1, 1, 0, 0);
        User user = userAtStage(1);
        Volunteer existing = Volunteer.builder().user(user).termsAndConditions(true)
                .termsAcceptedAt(firstAccepted).build();
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(volunteerRepository.findById(USER_ID)).thenReturn(Optional.of(existing));
        saveReturnsArgument();

        service.saveVolunteerStep1(accepted());

        assertThat(existing.getTermsAcceptedAt()).isEqualTo(firstAccepted);
    }

    @Test
    void setsAcceptanceDateWhenRecordExistsButTermsWereNotAccepted() {
        User user = userAtStage(null);
        Volunteer existing = Volunteer.builder().user(user).termsAndConditions(false).build();
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(volunteerRepository.findById(USER_ID)).thenReturn(Optional.of(existing));
        saveReturnsArgument();

        service.saveVolunteerStep1(accepted());

        assertThat(existing.getTermsAndConditions()).isTrue();
        assertThat(existing.getTermsAcceptedAt()).isNotNull();
        assertThat(user.getVolunteerStage()).isEqualTo(1);
    }

    @Test
    void keepsLaterProgressWhenStepOneIsResubmitted() {
        User user = userAtStage(3);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(volunteerRepository.findById(USER_ID))
                .thenReturn(Optional.of(Volunteer.builder().user(user).build()));
        saveReturnsArgument();

        service.saveVolunteerStep1(accepted());

        assertThat(user.getVolunteerStage()).isEqualTo(3);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = false)
    void rejectsWhenTermsNotAccepted(Boolean terms) {
        VolunteerRequest request = VolunteerRequest.builder().step(1).userId(USER_ID).termsAndConditions(terms).build();

        assertThatThrownBy(() -> service.saveVolunteerStep1(request))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(volunteerRepository, userRepository);
    }

    @Test
    void throwsWhenUserNotFound() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.saveVolunteerStep1(accepted()))
                .isInstanceOf(UserNotFoundException.class);
        verify(volunteerRepository, never()).saveAndFlush(any());
    }
}
