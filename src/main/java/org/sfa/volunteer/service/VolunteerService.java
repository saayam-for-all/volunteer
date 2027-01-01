package org.sfa.volunteer.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.sfa.volunteer.dto.request.OnboardingAvailabilitySaveRequest;
import org.sfa.volunteer.dto.request.VolunteerRequest;
import org.sfa.volunteer.dto.response.IdentityDocumentMetadata;
import org.sfa.volunteer.dto.response.OnboardingAvailabilityResponse;
import org.sfa.volunteer.dto.response.PaginationResponse;
import org.sfa.volunteer.dto.response.VolunteerResponse;
import org.sfa.volunteer.model.Volunteer;

//import org.sfa.volunteer.dto.request.UserVolunteerSkillsRequest;
//import org.sfa.volunteer.dto.response.UserVolunteerSkillsResponse;
//import org.sfa.volunteer.model.UserVolunteerSkills;


public interface VolunteerService {
    record AvailabilityView(Integer stage, JsonNode days,
            JsonNode times, boolean migrationRequired) {}

    Map<String, AvailabilityView> getAvailabilityViews(List<Volunteer> volunteers);

    OnboardingAvailabilityResponse updateVolunteerStep4(OnboardingAvailabilitySaveRequest request);

    OnboardingAvailabilityResponse getOnboardingAvailability(String userId);

    void requireOnboardingAvailabilityReady();

    PaginationResponse<VolunteerResponse> findAllVolunteersWithPagination(Integer pageNumber, Integer pageSize);
    

    String getGovtIdPath(String userId, int documentSlot) throws Exception;

    VolunteerResponse createVolunteer(VolunteerRequest volunteerRequest) throws Exception;

    VolunteerResponse updateVolunteer(VolunteerRequest volunteerRequest) throws Exception;

    VolunteerResponse updateVolunteerStep1(VolunteerRequest volunteerRequest) throws Exception;

    /**
     * Saves Step 1 (terms and conditions) of the volunteer wizard. Creates the volunteer
     * record on the first submit and updates it on later submits. Wizard progress is
     * raised to 1 but never lowered, so resubmitting Step 1 keeps later progress.
     */
    VolunteerResponse saveVolunteerStep1(VolunteerRequest volunteerRequest);

    VolunteerResponse updateVolunteerStep2(VolunteerRequest volunteerRequest) throws Exception;

    VolunteerResponse updateVolunteerStep3(VolunteerRequest volunteerRequest) throws Exception;

    VolunteerResponse updateVolunteerStep4(VolunteerRequest volunteerRequest) throws Exception;

    VolunteerResponse updateVolunteerCompletion(VolunteerRequest volunteerRequest);

    VolunteerResponse getVolunteerByUserId(String userId) throws Exception;
    
    IdentityDocumentMetadata getIdentityDocumentMetadata(String userId, int documentSlot) throws Exception;

//    UserVolunteerSkillsResponse updateSkills(UserVolunteerSkillsRequest request) throws Exception;

//    UserVolunteerSkillsResponse findSkillsList() throws Exception;

    void updateGovtIdPath(String userId, int documentSlot, String s3Path) throws Exception;
    
    void updateGovtIdMetadata(String userId, int documentSlot, String documentName, LocalDate expiresOn) throws Exception;

    void replaceGovtIdDocument(String userId, int documentSlot, String s3Path,
                           String documentName, LocalDate expiresOn) throws Exception;
}
