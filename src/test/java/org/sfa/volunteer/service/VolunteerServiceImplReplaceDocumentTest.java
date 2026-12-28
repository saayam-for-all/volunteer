package org.sfa.volunteer.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sfa.volunteer.exception.VolunteerException;
import org.sfa.volunteer.model.Volunteer;
import org.sfa.volunteer.repository.VolunteerRepository;
import org.sfa.volunteer.service.impl.VolunteerServiceImpl;

import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Each slot's path, name and expiry are replaced together, without touching the other slot (#118). */
@ExtendWith(MockitoExtension.class)
class VolunteerServiceImplReplaceDocumentTest {

    private static final String USER_ID = "SID-001";
    private static final LocalDate EXPIRY = LocalDate.of(2099, 1, 1);

    @Mock private VolunteerRepository volunteerRepository;

    @InjectMocks private VolunteerServiceImpl service;

    @Test
    void replacesSlotOneOnly() throws Exception {
        Volunteer volunteer = new Volunteer();
        when(volunteerRepository.findById(USER_ID)).thenReturn(Optional.of(volunteer));

        service.replaceGovtIdDocument(USER_ID, 1, "s3://b/one", "one.pdf", EXPIRY);

        assertEquals("s3://b/one", volunteer.getGovtIdPath1());
        assertEquals("one.pdf", volunteer.getGovtIdName1());
        assertEquals(EXPIRY, volunteer.getGovtIdExpiry1());
        assertNotNull(volunteer.getPath1UpdatedAt());
        assertNull(volunteer.getGovtIdPath2());
        verify(volunteerRepository).save(volunteer);
    }

    @Test
    void replacesSlotTwoOnly() throws Exception {
        Volunteer volunteer = new Volunteer();
        when(volunteerRepository.findById(USER_ID)).thenReturn(Optional.of(volunteer));

        service.replaceGovtIdDocument(USER_ID, 2, "s3://b/two", "two.pdf", null);

        assertEquals("s3://b/two", volunteer.getGovtIdPath2());
        assertEquals("two.pdf", volunteer.getGovtIdName2());
        assertNull(volunteer.getGovtIdExpiry2());
        assertNotNull(volunteer.getPath2UpdatedAt());
        assertNull(volunteer.getGovtIdPath1());
        verify(volunteerRepository).save(volunteer);
    }

    @Test
    void rejectsUnknownVolunteer() {
        when(volunteerRepository.findById(USER_ID)).thenReturn(Optional.empty());

        assertThrows(VolunteerException.class,
                () -> service.replaceGovtIdDocument(USER_ID, 1, "s3://b/one", "one.pdf", null));
    }
}
