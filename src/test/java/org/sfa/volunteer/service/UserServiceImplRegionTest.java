package org.sfa.volunteer.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sfa.volunteer.dto.request.CreateUserRequest;
import org.sfa.volunteer.exception.UserNotFoundException;
import org.sfa.volunteer.model.Country;
import org.sfa.volunteer.model.User;
import org.sfa.volunteer.model.UserCategory;
import org.sfa.volunteer.model.UserStatus;
import org.sfa.volunteer.repository.CountryRepository;
import org.sfa.volunteer.repository.StateRepository;
import org.sfa.volunteer.repository.UserAdditionalDetailRepository;
import org.sfa.volunteer.repository.UserCategoryRepository;
import org.sfa.volunteer.repository.UserRepository;
import org.sfa.volunteer.repository.UserSignOffReasonRepository;
import org.sfa.volunteer.repository.UserStatusRepository;
import org.sfa.volunteer.service.impl.UserServiceImpl;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** users.is_eu and document ownership checks (#118). */
@ExtendWith(MockitoExtension.class)
class UserServiceImplRegionTest {

    private static final String USER_ID = "SID-00-000-000-001";

    @Mock private UserRepository userRepository;
    @Mock private UserStatusRepository userStatusRepository;
    @Mock private UserCategoryRepository userCategoryRepository;
    @Mock private CountryRepository countryRepository;
    @Mock private StateRepository stateRepository;
    @Mock private UserSignOffReasonRepository userSignOffReasonRepository;
    @Mock private UserAdditionalDetailRepository userAdditionalDetailRepository;

    @InjectMocks private UserServiceImpl service;

    @ParameterizedTest
    @CsvSource(value = {"true,true", "false,false", "NULL,false"}, nullValues = "NULL")
    void createUserSetsRegionFromCountry(Boolean euMember, boolean expected) {
        Country country = mock(Country.class);
        when(country.getIsEuMember()).thenReturn(euMember);
        CreateUserRequest request = CreateUserRequest.builder()
                .name("Test User").email("a@b.com").phoneNumber("555").country("Somewhere").build();
        when(countryRepository.findByCountryName("Somewhere")).thenReturn(Optional.of(country));
        when(userStatusRepository.findById(any())).thenReturn(Optional.of(mock(UserStatus.class)));
        when(userCategoryRepository.findById(any())).thenReturn(Optional.of(mock(UserCategory.class)));
        when(userRepository.save(any(User.class))).thenAnswer(call -> call.getArgument(0));

        service.createUser(request);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        assertEquals(expected, saved.getValue().getIsEu());
    }

    @Test
    void getIsEuReturnsStoredRegion() {
        when(userRepository.existsById(USER_ID)).thenReturn(true);
        when(userRepository.findIsEuById(USER_ID)).thenReturn(true);

        assertTrue(service.getIsEu(USER_ID));
    }

    @Test
    void getIsEuRejectsUnknownUser() {
        when(userRepository.existsById(USER_ID)).thenReturn(false);

        assertThrows(UserNotFoundException.class, () -> service.getIsEu(USER_ID));
    }

    @Test
    void ownershipCheckTrimsTheEmail() {
        when(userRepository.existsByIdAndPrimaryEmailAddressIgnoreCase(USER_ID, "a@b.com")).thenReturn(true);

        assertTrue(service.isEmailOwnedByUser(USER_ID, " a@b.com "));
    }

    @Test
    void ownershipCheckRejectsMissingValues() {
        assertFalse(service.isEmailOwnedByUser(null, "a@b.com"));
        assertFalse(service.isEmailOwnedByUser(" ", "a@b.com"));
        assertFalse(service.isEmailOwnedByUser(USER_ID, null));
        assertFalse(service.isEmailOwnedByUser(USER_ID, " "));
        verifyNoInteractions(userRepository);
    }
}
