package org.sfa.volunteer.service;

import org.sfa.volunteer.dto.request.CheckUserExistsRequest;
import org.sfa.volunteer.dto.request.CreateUserRequest;
import org.sfa.volunteer.dto.request.UpdateOrganizationRequest;
import org.sfa.volunteer.dto.request.UpdateUserProfileRequest;
import org.sfa.volunteer.config.db.DbRegion;
import org.sfa.volunteer.model.User;

import org.sfa.volunteer.dto.response.*;

import java.util.List;

public interface UserService {

    PaginationResponse<UserProfileResponse> findAllUsersWithPagination(Integer pageNumber, Integer pageSize);

    UserProfileResponse getUserProfileById(String userId);

    ProfileCompletenessResponse validateProfileCompleteness(String userId);
    
    WizardStatusResponse getWizardStatus(String userId);
    
    AddressStatusResponse getAddressStatus(String userId);

    List<UserProfileResponse> getUserProfileByEmail(String email);

    CreateUserResponse createUser(CreateUserRequest createUserRequest);

    UserProfileResponse updateUserProfile(String userId, UpdateUserProfileRequest updateUserProfileRequest);

    UserProfileResponse moveUserProfile(User sourceUser, UpdateUserProfileRequest request,
                                        DbRegion sourceRegion, DbRegion targetRegion);

    OrganizationResponse updateUserOrganization(String userId, UpdateOrganizationRequest request);

    OrganizationResponse getOrganizationByUserId(String userId);
    UserExistsResponse checkUserExists(CheckUserExistsRequest request);
    // Profile Pic Upload
    // AWS (S3 URI <-> DB)
    void setProfilePicturePath(String userId, String s3Uri);
    java.util.Optional<String> getProfilePicturePath(String userId);
    boolean userExists(String userId);
    boolean getIsEuMember(String countryCode);
    String getUserIdByEmailForAuth(String email);
}
