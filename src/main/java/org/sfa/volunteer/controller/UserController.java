package org.sfa.volunteer.controller;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import org.sfa.volunteer.config.db.DbRegion;
import org.sfa.volunteer.config.db.DbRegionContext;
import org.sfa.volunteer.dto.common.SaayamResponse;
import org.sfa.volunteer.dto.common.SaayamStatusCode;
import org.sfa.volunteer.dto.request.*;
import org.sfa.volunteer.dto.response.*;
import org.sfa.volunteer.exception.UserNotFoundException;
import org.sfa.volunteer.model.User;
import org.sfa.volunteer.repository.UserRepository;
import org.sfa.volunteer.service.IdFileStorageService;
import org.sfa.volunteer.service.UserService;
import org.sfa.volunteer.util.ResponseBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Base64;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/0.0.1/users")

public class UserController {
    private final UserService userService;
    private final ResponseBuilder responseBuilder;
    private final UserRepository userRepository;


    private static final String HDR_REGION  = "X-Dev-Region";

    private static final Logger log = LoggerFactory.getLogger(UserController.class);
    @Autowired
    public UserController(UserService userService, ResponseBuilder responseBuilder,
                          UserRepository userRepository) {
        this.userService = userService;
        this.responseBuilder = responseBuilder;
        this.userRepository = userRepository;
    }

    @PostMapping
    public SaayamResponse<CreateUserResponse> createUser(@Valid @RequestBody CreateUserRequest request) {

        DbRegion region = DbRegion.US;

        try {
            String countryCode = request.countryCode();
            if (countryCode == null || countryCode.isBlank()) {
                region = DbRegion.US;
            } else {
                boolean isEuMember = userService.getIsEuMember(countryCode.trim());
                region = isEuMember ? DbRegion.EU : DbRegion.US;
            }

            log.info("CreateUser request received. UserId: {}, Country: {}, Selected Region: {}",
                    request.email(), request.countryCode(), region);

            DbRegionContext.set(region);
            log.info("DbRegionContext set to {}", region);

            CreateUserResponse response = userService.createUser(request);

            log.info("User created successfully. UserId: {}", response.userId());

            log.info("User created successfully. response: {}", response);

            return responseBuilder.buildSuccessResponse(
                    SaayamStatusCode.USER_CREATED, new Object[]{response.userId()}, response);

        } catch (Exception e) {
            log.error("Error creating user. UserId: {}, Region: {}",
                    request, region, e);
            throw e;
        } finally {
            DbRegionContext.clear();
            log.info("DbRegionContext cleared for UserId: {}", request);
        }
    }

    @GetMapping
    public SaayamResponse<PaginationResponse<UserProfileResponse>> getUsersWithPagination(
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {
        PaginationResponse<UserProfileResponse> response = userService.findAllUsersWithPagination(page, size);
        return responseBuilder.buildSuccessResponse(SaayamStatusCode.SUCCESS, response);
    }

    @PostMapping("/profile/email")
    public SaayamResponse<List<UserProfileResponse>> getUserProfileByEmail(
            @Valid @RequestBody FindUserProfileUsingEmail request) {

        String email = request.email();
        String countryCode = request.countryCode();

        try {
            // No country means the Virginia (US) database.
            DbRegion region = countryCode == null || countryCode.isBlank()
                    ? DbRegion.US
                    : (userService.getIsEuMember(countryCode.trim()) ? DbRegion.EU : DbRegion.US);
            DbRegionContext.set(region);
            List<UserProfileResponse> response = userService.getUserProfileByEmail(email);
            return responseBuilder.buildSuccessResponse(
                    SaayamStatusCode.SUCCESS, new Object[]{email}, response);
        } finally {
            DbRegionContext.clear();
        }
    }

    @PostMapping("/profile/validate")
    public SaayamResponse<ProfileCompletenessResponse> validateProfileCompleteness(
            @Valid @RequestBody ValidateProfileRequest request) {

        String userId = request.userId();
        Boolean isEu = request.isEu();

        DbRegion region = Boolean.TRUE.equals(isEu)
                ? DbRegion.EU
                : DbRegion.US;
        try {
            DbRegionContext.set(region);
            ProfileCompletenessResponse response = userService.validateProfileCompleteness(userId);
            return responseBuilder.buildSuccessResponse(SaayamStatusCode.SUCCESS,
                    new Object[]{userId}, response);
        } finally {
            DbRegionContext.clear();
        }
    }

    @GetMapping("/profile/{userId}")
    public SaayamResponse<UserProfileResponse> getUserProfile(@PathVariable String userId) {
        UserProfileResponse response = userService.getUserProfileById(userId);
        return responseBuilder.buildSuccessResponse(SaayamStatusCode.SUCCESS, new Object[]{userId}, response);
    }

    @GetMapping("/wizard/{userId}")
    public SaayamResponse<WizardStatusResponse> getWizardStatus(@PathVariable String userId) {
        WizardStatusResponse response = userService.getWizardStatus(userId);
        return responseBuilder.buildSuccessResponse(SaayamStatusCode.SUCCESS, new Object[]{userId}, response);
    }
    
    @GetMapping("/addressStatus/{userId}")
    public SaayamResponse<AddressStatusResponse> getAddressStatus(@PathVariable String userId) {
    	AddressStatusResponse response = userService.getAddressStatus(userId);
        return responseBuilder.buildSuccessResponse(SaayamStatusCode.SUCCESS, new Object[]{userId}, response);
    } 

    @GetMapping("/login/{email}")
    public SaayamResponse<List<UserProfileResponse>> getUserProfileAfterLogin(@PathVariable String email) {
        List<UserProfileResponse> response = userService.getUserProfileByEmail(email);
        return responseBuilder.buildSuccessResponse(SaayamStatusCode.SUCCESS, new Object[]{email}, response);
    }

    @PostMapping("/profile/update")
    public SaayamResponse<UserProfileResponse> updateUserProfile(
            @RequestBody UpdateUserProfileRequest request) {
        String userId = request.userId();

        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId is required");
        }

        if (request.isEu() == null) {
            throw new IllegalArgumentException("isEu is required and must be a boolean");
        }

        // Determine user's current region
        DbRegion userRegion = Boolean.TRUE.equals(request.isEu())
                ? DbRegion.EU
                : DbRegion.US;


        try {

//
//            if (user.getCountry() == null) {
////
////                if (user.getCountry() != null) {
////                    throw new IllegalArgumentException(
////                            "Country update is not possible for this user");
////                }
//
//                boolean isEuMember = userService.getIsEuMember(request.countryCode());
//
//                DbRegion sentRegion = Boolean.TRUE.equals(isEuMember)
//                        ? DbRegion.EU
//                        : DbRegion.US;
//                log.info("Sent Region: {}", sentRegion);
//                log.info("User Region: {}", userRegion);
//
//                response = userService.moveUserProfile(
//                        user,
//                        request,
//                        userRegion,
//                        sentRegion
//                );
//
//
//            } else {

                DbRegionContext.set(userRegion);

            UserProfileResponse response = userService.updateUserProfile(
                        userId,
                        request
                );


            return responseBuilder.buildSuccessResponse(
                    SaayamStatusCode.USER_ACCOUNT_UPDATED,
                    new Object[]{userId},
                    response
            );
        } catch (Exception e) {

            log.error("User profile update failed for userId: {}", userId, e);

            throw e;

        } finally {
            DbRegionContext.clear();
        }
    }

    @PutMapping("/organization/{userId}")
    public SaayamResponse<OrganizationResponse> updateUserOrganization(
            @PathVariable String userId,
            @RequestBody UpdateOrganizationRequest request) {
        OrganizationResponse response = userService.updateUserOrganization(userId, request);
        return responseBuilder.buildSuccessResponse(SaayamStatusCode.SUCCESS, new Object[]{userId}, response);
    }

    @GetMapping("/organization/{userId}")
    public SaayamResponse<OrganizationResponse> getOrganizationByUserId(@PathVariable String userId) {
        OrganizationResponse organization = userService.getOrganizationByUserId(userId);
        return responseBuilder.buildSuccessResponse(SaayamStatusCode.SUCCESS, new Object[]{userId}, organization);
    }

    @PostMapping("/checkUserExist")
    public SaayamResponse<UserExistsResponse> doesUserExist(@Valid @RequestBody CheckUserExistsRequest request) {
        String countryCode = request.countryCode();
        DbRegion region = countryCode == null || countryCode.isBlank()
                ? DbRegion.US
                : (userService.getIsEuMember(countryCode.trim()) ? DbRegion.EU : DbRegion.US);
        try {
            DbRegionContext.set(region);
            UserExistsResponse response = userService.checkUserExists(request);
            return responseBuilder.buildSuccessResponse(SaayamStatusCode.USER_EXISTS_CHECK, response);
        } finally {
            DbRegionContext.clear();
        }
    }

    private DbRegion resolveRegion(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId is required");
        }
        if (userId.startsWith("SID-EU-")) {
            return DbRegion.EU;
        }
        if (userId.startsWith("SID-00-000-020-")) {
            return DbRegion.EU;
        }
        if (userId.startsWith("SID")) {
            return DbRegion.US;
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown user ID format: " + userId);
    }
    /* Profile Pic Upload */
    // Helper
    private String regionHint(HttpServletRequest req) {
        String r = req.getHeader(HDR_REGION);
        return (r == null || r.isBlank()) ? "us-east-1" : r;
    }

    private static final String HDR_CALLER_USER_ID = "X-Caller-UserId";
    private static final String HDR_CALLER_GROUPS  = "X-Caller-Groups"; // "admins,superadmins"

    private void authorize(HttpServletRequest req, String targetUserId) {
        String callerUserId = req.getHeader(HDR_CALLER_USER_ID);
        String groups = req.getHeader(HDR_CALLER_GROUPS);

        if (callerUserId == null || callerUserId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Missing caller identity");
        }

        if (callerUserId.equals(targetUserId)) return;

        String g = (groups == null) ? "" : groups.toLowerCase();
        boolean isAdmin = g.contains("admin");

        if (!isAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Not allowed to modify another user's profile image");
        }
    }

}
