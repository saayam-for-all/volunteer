package org.sfa.volunteer.service.impl;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.Null;
import org.sfa.volunteer.dto.request.CheckUserExistsRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.antlr.v4.runtime.misc.LogManager;
import org.sfa.volunteer.config.db.DbRegion;
import org.sfa.volunteer.config.db.DbRegionContext;
import org.sfa.volunteer.controller.UserController;
import org.sfa.volunteer.dto.request.CreateUserRequest;
import org.sfa.volunteer.dto.request.UpdateOrganizationRequest;
import org.sfa.volunteer.dto.request.UpdateUserProfileRequest;
import org.sfa.volunteer.dto.response.*;
import org.sfa.volunteer.exception.UserCategoryNotFoundException;
import org.sfa.volunteer.exception.UserNotFoundException;
import org.sfa.volunteer.exception.UserOrganizationNotFoundException;
import org.sfa.volunteer.exception.*;
import org.sfa.volunteer.model.*;
import org.sfa.volunteer.repository.*;
import org.sfa.volunteer.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.sfa.volunteer.model.UserCategoryMap;
import org.sfa.volunteer.repository.UserCategoryMapRepository;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.ArrayList;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.Optional;

@Service
@Transactional
public class UserServiceImpl implements UserService {
    private final UserRepository userRepository;
    private final UserStatusRepository userStatusRepository;
    private final OrganizationRepository organizationRepository;

    private final UserCategoryRepository userCategoryRepository;
    private final CountryRepository countryRepository;
    private final StateRepository stateRepository;

    private static final int DEFAULT_PAGE = 0;
    private static final int DEFAULT_SIZE = 10;

    // Default IDs for user status and category
    private static final Integer DEFAULT_USER_STATUS_ID = 1; // Active user
    private static final Integer DEFAULT_USER_CATEGORY_ID = 1; // User Category: common user
    private static final Integer VOLUNTEER_CATEGORY_ID = 2; // User Category: volunteer
    private final UserCategoryMapRepository userCategoryMapRepository;
    private final PlatformTransactionManager transactionManager;
    private static final Logger log = LoggerFactory.getLogger(UserController.class);

    @Autowired
    public UserServiceImpl(UserRepository userRepository, UserStatusRepository userStatusRepository, OrganizationRepository organizationRepository, UserCategoryRepository userCategoryRepository,
                           CountryRepository countryRepository, StateRepository stateRepository,
                           UserCategoryMapRepository userCategoryMapRepository,
                           PlatformTransactionManager transactionManager) {
        this.userRepository = userRepository;
        this.userStatusRepository = userStatusRepository;
        this.organizationRepository = organizationRepository;
        this.userCategoryRepository = userCategoryRepository;
        this.countryRepository = countryRepository;
        this.stateRepository = stateRepository;
        this.userCategoryMapRepository = userCategoryMapRepository;
        this.transactionManager = transactionManager;
    }

    @Override
    public CreateUserResponse createUser(CreateUserRequest request) {

        UserStatus userStatus = userStatusRepository.findById(DEFAULT_USER_STATUS_ID)
                .orElseThrow(() -> new UserStatusNotFoundException(DEFAULT_USER_STATUS_ID));

        System.out.println("userStatus = "+userStatus);
        UserCategory userCategory = userCategoryRepository.findById(DEFAULT_USER_CATEGORY_ID)
                .orElseThrow(() -> new UserCategoryNotFoundException(DEFAULT_USER_CATEGORY_ID));
        System.out.println("userCategory"+userCategory);

        String countryCode = request.countryCode();
        Boolean  isEu;
        Country country;

        if (countryCode == null || countryCode.isBlank()) {
            country = null;
            isEu = false;
        } else {

            country = countryRepository.findByCountryCode(request.countryCode())
                    .orElseThrow(() -> new CountryNotFoundException(request.countryCode()));
            System.out.println("country" + country);
            isEu = country.getIsEuMember();
        }

        // Create a new User entity from the request data
        User user = User.builder()
                .firstName(request.firstName())
                .middleName(request.middleName())
                .lastName(request.lastName())
                .fullName(buildFullName(request.firstName(), request.middleName(), request.lastName()))
                .primaryEmailAddress(request.email())
                .primaryPhoneNumber(request.phoneNumber())
                .isEu(isEu)
                .externalAuthProvider(request.external_auth_provider())
                .lastUpdateDate(ZonedDateTime.now(ZoneId.of("UTC")))
                .userStatus(userStatus)
                .country(country)
                .build();
        System.out.println("userCategory = " + userCategory);
        // Save the User entity to the database
        try {
            // Flush now so a database-level unique constraint also protects
            // concurrent requests that pass the pre-insert checks above.
            user = userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException exception) {
            String duplicateField = duplicateContactField(exception);
            if (duplicateField != null) {
                throw new DuplicateUserException(duplicateField);
            }
            throw exception;
        }

        UserCategoryMap map = UserCategoryMap.builder()
                .userId(user.getId())
                .userCategoryId(Long.valueOf(DEFAULT_USER_CATEGORY_ID))
                .lastUpdatedAt(ZonedDateTime.now())
                .build();

        userCategoryMapRepository.save(map);

        // Create a response object from the saved User entity
        return CreateUserResponse.builder()
                .firstName(user.getFirstName())
                .middleName(user.getMiddleName())
                .lastName(user.getLastName())
                .email(user.getPrimaryEmailAddress())
                .phoneNumber(user.getPrimaryPhoneNumber())
                .isEu(user.getIsEu())
                .userId(user.getId())
                .countryName(user.getCountry() != null ? user.getCountry().getCountryName() : null)
                .isEu(user.getIsEu())
                .externalAuthProvider(user.getExternalAuthProvider())
                .build();
    }

    private String duplicateContactField(DataIntegrityViolationException exception) {
        String message = exception.toString().toLowerCase();
        if (message.contains("users_primary_email_unique")
                || (message.contains("duplicate key") && message.contains("primary_email_address"))) {
            return "email";
        }
        if (message.contains("users_primary_phone_unique")
                || (message.contains("duplicate key") && message.contains("primary_phone_number"))) {
            return "phone number";
        }
        return null;
    }

    private String buildFullName(String firstName, String middleName, String lastName) {
        return java.util.stream.Stream.of(firstName, middleName, lastName)
                .filter(value -> value != null && !value.isBlank())
                .collect(Collectors.joining(" "));
    }

    @Override
    public boolean getIsEuMember(String countryCode) {

        try {
            DbRegionContext.set(DbRegion.US);

            Country country = countryRepository.findByCountryCode(countryCode)
                    .orElseThrow(() ->
                            new CountryNotFoundException(countryCode));

            log.info("country: {}", country);

            return Boolean.TRUE.equals(country.getIsEuMember());

        } finally {
            DbRegionContext.clear();
        }
    }

    @Override
    public UserProfileResponse updateUserProfile(String userId, UpdateUserProfileRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException(userId));

        if (request.stateCode() != null) {
            if (request.stateCode().isBlank()) {
                throw new StateNotFoundException(request.stateCode());
            }
            State state = stateRepository.findByStateCodeIgnoreCase(request.stateCode().trim())
                    .orElseThrow(() -> new StateNotFoundException(request.stateCode()));
            user.setState(state);
        }

        if (request.email() != null && !request.email().equalsIgnoreCase(user.getPrimaryEmailAddress())
                && userRepository.existsByPrimaryEmailAddressIgnoreCaseAndIdNot(request.email(), userId)) {
            throw new DuplicateUserException("email");
        }
        if (request.phoneNumber() != null && !request.phoneNumber().equals(user.getPrimaryPhoneNumber())
                && userRepository.existsByPrimaryPhoneNumberAndIdNot(request.phoneNumber(), userId)) {
            throw new DuplicateUserException("phone number");
        }

        if (request.firstName() != null) user.setFirstName(request.firstName());
        if (request.middleName() != null) user.setMiddleName(request.middleName());
        if (request.lastName() != null) user.setLastName(request.lastName());
        if (request.firstName() != null || request.middleName() != null || request.lastName() != null) {
            user.setFullName(buildFullName(user.getFirstName(), user.getMiddleName(), user.getLastName()));
        }
        if (request.email() != null) user.setPrimaryEmailAddress(request.email());
        if (request.phoneNumber() != null) user.setPrimaryPhoneNumber(request.phoneNumber());
        if (request.timeZone() != null) user.setTimeZone(request.timeZone());
        if (request.gender() != null) user.setGender(request.gender());
        if (request.language1() != null) user.setLanguage1(request.language1());
        if (request.language2() != null) user.setLanguage2(request.language2());
        if (request.language3() != null) user.setLanguage3(request.language3());
        if (request.addressLine1() != null) user.setAddressLine1(request.addressLine1());
        if (request.addressLine2() != null) user.setAddressLine2(request.addressLine2());
        if (request.addressLine3() != null) user.setAddressLine3(request.addressLine3());
        if (request.cityName() != null) user.setCity(request.cityName());
        if (request.zipCode() != null) user.setZipCode(request.zipCode());
        if (request.dob() != null) user.setDob(request.dob());
        user.setLastUpdateDate(ZonedDateTime.now(ZoneId.of("UTC")));

        User updatedUser;
        try {
            updatedUser = userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException exception) {
            String duplicateField = duplicateContactField(exception);
            if (duplicateField != null) throw new DuplicateUserException(duplicateField);
            throw exception;
        }

        return mapToUserProfileResponse(updatedUser);
    }

    @Override
    @Transactional(Transactional.TxType.NOT_SUPPORTED)
    public UserProfileResponse moveUserProfile(
            User sourceUser,
            UpdateUserProfileRequest request,
            DbRegion sourceRegion,
            DbRegion targetRegion) {

        String userId = sourceUser.getId();
        boolean targetCreated = false;

        log.info("Moving user {} from {} to {}",
                userId, sourceRegion, targetRegion);

        if (sourceRegion == targetRegion) {
            // This method is invoked through self-invocation, so the class-level
            // transaction proxy is not applied to updateUserProfile(). Start the
            // regional transaction explicitly instead.
            return executeInRegion(sourceRegion,
                    () -> updateUserProfile(userId, request));
        }

        try {
            // STEP 1: Fetch user from source region
            User currentSourceUser = executeInRegion(
                    sourceRegion,
                    () -> userRepository.findById(userId)
                            .orElseThrow(() ->
                                    new UserNotFoundException(userId))
            );

            // STEP 2: Create user in target region
            UserProfileResponse response = executeInRegion(
                    targetRegion,
                    () -> {

                        if (userRepository.existsById(userId)) {
                            throw new IllegalStateException(
                                    "User already exists in target region");
                        }

                        User newUser = copyUserForTargetRegion(
                                currentSourceUser, request);

                        User savedUser =
                                userRepository.saveAndFlush(newUser);

                        User updatedUser = userRepository
                                .findByIdWithDetails(savedUser.getId())
                                .orElseThrow(() ->
                                        new UserNotFoundException(userId));

                        return mapToUserProfileResponse(updatedUser);
                    }
            );

            // Target transaction has committed successfully
            targetCreated = true;

            log.info("User {} created in target region {}",
                    userId, targetRegion);

            // STEP 3: Delete user from source region
            executeInRegion(sourceRegion,
                    () -> deleteUserInCurrentRegion(userId));

            // STEP 4: Migration successful
            log.info("Successfully moved user {} from {} to {}",
                    userId, sourceRegion, targetRegion);

            return response;

        } catch (Exception originalException) {

            log.error("Migration failed for user {}",
                    userId, originalException);

            // STEP 5: Compensate if EU user was already created
            if (targetCreated) {

                try {
                    executeInRegion(targetRegion, () -> {

                        log.warn(
                                "Reverting target user {} in region {}",
                                userId, targetRegion);

                        return deleteUserInCurrentRegion(userId);
                    });

                    log.info(
                            "Target user {} removed after migration failure",
                            userId);

                } catch (Exception compensationException) {

                    log.error(
                            "CRITICAL: Failed to remove target user {}",
                            userId, compensationException);

                    originalException.addSuppressed(
                            compensationException);
                }
            }

            throw originalException;

        } finally {
            DbRegionContext.clear();
        }
    }

    private Void deleteUserInCurrentRegion(String userId) {
        // Delete dependent migrated records here before deleting the user.
        // For example: userSkillsRepository.deleteByUserId(userId);
        userRepository.deleteById(userId);
        userRepository.flush();
        return null;
    }


    private <T> T executeInRegion(
            DbRegion region,
            Supplier<T> operation) {

        DbRegionContext.clear();
        DbRegionContext.set(region);

        try {
            TransactionTemplate transaction =
                    new TransactionTemplate(transactionManager);

            transaction.setPropagationBehavior(
                    TransactionDefinition.PROPAGATION_REQUIRES_NEW);

            return transaction.execute(status -> operation.get());

        } finally {
            DbRegionContext.clear();
        }
    }

//    @Override
//    @Transactional(Transactional.TxType.NOT_SUPPORTED)
//    public UserProfileResponse moveUserProfile(
//            User sourceUser,
//            UpdateUserProfileRequest request,
//            DbRegion sourceRegion,
//            DbRegion targetRegion) {
//
//        String userId = sourceUser.getId();
//
//        log.info("Moving user {} from region {} to region {}",
//                userId, sourceRegion, targetRegion);
//
//        if (sourceRegion == targetRegion) {
//            return updateUserProfile(userId, request);
//        }
//
//        try {
//            // STEP 1: Fetch user from source database
//            DbRegionContext.set(sourceRegion);
//
//            User currentSourceUser = userRepository.findById(userId)
//                    .orElseThrow(() -> new UserNotFoundException(userId));
//
//
//            log.info("Source user found: {}", currentSourceUser.getId());
//
//            // STEP 2: Switch to target database
//            DbRegionContext.clear();
//            DbRegionContext.set(targetRegion);
//
//            // Prevent duplicate user creation
//            if (userRepository.existsById(userId)) {
//                throw new IllegalStateException(
//                        "User already exists in target region: " + targetRegion);
//            }
//
//            // STEP 3: Copy user to target database
//            User newUser = copyUserForTargetRegion(
//                    currentSourceUser, request);
//            log.info("New user {}", newUser);
//
////            if (newUser != null) {
////                log.info("New user data found: {}", newUser);
////                throw new DuplicateUserException("email");
////            }
//
//
//            User savedUser = userRepository.saveAndFlush(newUser);
//
//            log.info("User {} saved successfully in region {}",
//                    savedUser.getId(), targetRegion);
//
//            // STEP 4: Fetch user with required relationships
//            User updatedUser = userRepository
//                    .findByIdWithDetails(savedUser.getId())
//                    .orElseThrow(() ->
//                            new UserNotFoundException(userId));
//
//            // STEP 5: Map response before switching database
//            UserProfileResponse response =
//                    mapToUserProfileResponse(updatedUser);
//
//            log.info("Response mapped successfully for user {}", userId);
//
//            // STEP 6: Switch back to source database
//            DbRegionContext.clear();
//            DbRegionContext.set(sourceRegion);
//
//            // STEP 7: Delete original user
//            userRepository.deleteById(userId);
//
//            log.info("User {} deleted successfully from region {}",
//                    userId, sourceRegion);
//
//            // STEP 8: Return response
//            return response;
//
//        } catch (Exception e) {
//
//            log.error(
//                    "Failed to move user {} from region {} to region {}",
//                    userId, sourceRegion, targetRegion, e);
//
//            throw e;
//
//        } finally {
//
//            // Always clear database region context
//            DbRegionContext.clear();
//        }
//    }


    private User copyUserForTargetRegion(User sourceUser, UpdateUserProfileRequest request) {
        String userId = sourceUser.getId();

        String requestedCountryCode = request.countryCode();
        if (requestedCountryCode == null && sourceUser.getCountry() != null) {
            requestedCountryCode = sourceUser.getCountry().getCountryCode();
        }
        final String countryCode = requestedCountryCode;
        Country targetCountry = countryCode == null || countryCode.isBlank()
                ? null
                : countryRepository.findByCountryCode(countryCode.trim())
                .orElseThrow(() -> new CountryNotFoundException(countryCode));

        String requestedStateCode = request.stateCode();
        if (requestedStateCode == null && sourceUser.getState() != null) {
            requestedStateCode = sourceUser.getState().getStateCode();
        }
        final String stateCode = requestedStateCode;
        State targetState = stateCode == null || stateCode.isBlank()
                ? null
                : stateRepository.findByStateCodeIgnoreCase(stateCode.trim())
                .orElseThrow(() -> new StateNotFoundException(stateCode));

        UserStatus targetStatus = sourceUser.getUserStatus() == null
                || sourceUser.getUserStatus().getUserStatusId() == null
                ? null
                : userStatusRepository.findById(sourceUser.getUserStatus().getUserStatusId())
                .orElse(null);

        if (request.email() != null && !request.email().equalsIgnoreCase(sourceUser.getPrimaryEmailAddress())
                && userRepository.existsByPrimaryEmailAddressIgnoreCaseAndIdNot(request.email(), userId)) {
            throw new DuplicateUserException("email");
        }
        if (request.phoneNumber() != null && !request.phoneNumber().equals(sourceUser.getPrimaryPhoneNumber())
                && userRepository.existsByPrimaryPhoneNumberAndIdNot(request.phoneNumber(), userId)) {
            throw new DuplicateUserException("phone number");
        }

        String firstName = request.firstName() != null ? request.firstName() : sourceUser.getFirstName();
        String middleName = request.middleName() != null ? request.middleName() : sourceUser.getMiddleName();
        String lastName = request.lastName() != null ? request.lastName() : sourceUser.getLastName();
        return User.builder()
                .id(sourceUser.getId())
                .firstName(firstName)
                .middleName(middleName)
                .lastName(lastName)
                .fullName(request.firstName() != null || request.middleName() != null || request.lastName() != null
                        ? buildFullName(firstName, middleName, lastName) : sourceUser.getFullName())
                .primaryEmailAddress(request.email() != null ? request.email() : sourceUser.getPrimaryEmailAddress())
                .primaryPhoneNumber(request.phoneNumber() != null ? request.phoneNumber() : sourceUser.getPrimaryPhoneNumber())
                .timeZone(request.timeZone() != null ? request.timeZone() : sourceUser.getTimeZone())
                .dob(request.dob() != null ? request.dob() : sourceUser.getDob())
                .isEu(targetCountry != null ? targetCountry.getIsEuMember() : sourceUser.getIsEu())
                .externalAuthProvider(sourceUser.getExternalAuthProvider())
                .addressLine1(request.addressLine1() != null ? request.addressLine1() : sourceUser.getAddressLine1())
                .addressLine2(request.addressLine2() != null ? request.addressLine2() : sourceUser.getAddressLine2())
                .addressLine3(request.addressLine3() != null ? request.addressLine3() : sourceUser.getAddressLine3())
                .city(request.cityName() != null ? request.cityName() : sourceUser.getCity())
                .zipCode(request.zipCode() != null ? request.zipCode() : sourceUser.getZipCode())
                .gender(request.gender() != null ? request.gender() : sourceUser.getGender())
                .language1(request.language1() != null ? request.language1() : sourceUser.getLanguage1())
                .language2(request.language2() != null ? request.language2() : sourceUser.getLanguage2())
                .language3(request.language3() != null ? request.language3() : sourceUser.getLanguage3())
                .volunteerStage(sourceUser.getVolunteerStage())
                .volunteerUpdateDate(sourceUser.getVolunteerUpdateDate())
                .lastUpdateDate(ZonedDateTime.now(ZoneId.of("UTC")))
                .state(targetState)
                .country(targetCountry)
                .userStatus(targetStatus)
                .build();
    }
//
//    private User copyUserForCurrentRegion(User sourceUser) {
//        Country country = null;
//        if (sourceUser.getCountry() != null && sourceUser.getCountry().getCountryCode() != null) {
//            country = countryRepository.findByCountryCode(sourceUser.getCountry().getCountryCode())
//                    .orElse(null);
//        }
//
//        State state = null;
//        if (sourceUser.getState() != null && sourceUser.getState().getStateCode() != null) {
//            state = stateRepository.findByStateCodeIgnoreCase(sourceUser.getState().getStateCode())
//                    .orElse(null);
//        }
//
//        UserStatus status = null;
//        if (sourceUser.getUserStatus() != null && sourceUser.getUserStatus().getUserStatusId() != null) {
//            status = userStatusRepository.findById(sourceUser.getUserStatus().getUserStatusId())
//                    .orElse(null);
//        }
//
//        return User.builder()
//                .id(sourceUser.getId())
//                .firstName(sourceUser.getFirstName())
//                .middleName(sourceUser.getMiddleName())
//                .lastName(sourceUser.getLastName())
//                .fullName(sourceUser.getFullName())
//                .primaryEmailAddress(sourceUser.getPrimaryEmailAddress())
//                .primaryPhoneNumber(sourceUser.getPrimaryPhoneNumber())
//                .timeZone(sourceUser.getTimeZone())
//                .dob(sourceUser.getDob())
//                .isEu(sourceUser.getIsEu())
//                .externalAuthProvider(sourceUser.getExternalAuthProvider())
//                .profilePicturePath(sourceUser.getProfilePicturePath())
//                .addressLine1(sourceUser.getAddressLine1())
//                .addressLine2(sourceUser.getAddressLine2())
//                .addressLine3(sourceUser.getAddressLine3())
//                .city(sourceUser.getCity())
//                .zipCode(sourceUser.getZipCode())
//                .gender(sourceUser.getGender())
//                .lastLocation(sourceUser.getLastLocation())
//                .language1(sourceUser.getLanguage1())
//                .language2(sourceUser.getLanguage2())
//                .language3(sourceUser.getLanguage3())
//                .volunteerStage(sourceUser.getVolunteerStage())
//                .volunteerUpdateDate(sourceUser.getVolunteerUpdateDate())
//                .lastUpdateDate(sourceUser.getLastUpdateDate())
//                .state(state)
//                .country(country)
//                .userStatus(status)
//                .build();
//    }


    @Override
    public PaginationResponse<UserProfileResponse> findAllUsersWithPagination(Integer pageNumber, Integer pageSize) {
        int pageNum = (pageNumber == null) ? DEFAULT_PAGE : pageNumber;
        int pageSizeNum = (pageSize == null) ? DEFAULT_SIZE : pageSize;
        Pageable pageable = PageRequest.of(pageNum, pageSizeNum);
        Page<User> userPage = userRepository.findAll(pageable);

        List<UserProfileResponse> userProfiles = userPage.stream()
                .map(this::mapToUserProfileResponse)
                .collect(Collectors.toList());

        return PaginationResponse.<UserProfileResponse>builder()
                .currentPage(userPage.getNumber())
                .pageSize(userPage.getSize())
                .totalPages(userPage.getTotalPages())
                .totalItems(userPage.getTotalElements())
                .items(userProfiles)
                .hasNextPage(userPage.hasNext())
                .hasPreviousPage(userPage.hasPrevious())
                .build();
    }

    @Override
    public UserProfileResponse getUserProfileById(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException(userId));
        return mapToUserProfileResponse(user);
    }

    @Override
    public ProfileCompletenessResponse validateProfileCompleteness(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException(userId));

        List<String> missingKeys = new ArrayList<>();
        addIfBlank(missingKeys, "firstName", user.getFirstName());
        addIfBlank(missingKeys, "lastName", user.getLastName());
        addIfBlank(missingKeys, "email", user.getPrimaryEmailAddress());
        addIfBlank(missingKeys, "phoneNumber", user.getPrimaryPhoneNumber());

        String countryName = user.getCountry() == null ? null : user.getCountry().getCountryName();
        addIfBlank(missingKeys, "country", countryName);
        addIfBlank(missingKeys, "addressCountry", countryName);
        if (user.getDob() == null) missingKeys.add("dateOfBirth");
        addIfBlank(missingKeys, "gender", user.getGender());
        addIfBlank(missingKeys, "streetAddress", user.getAddressLine1());
        addIfBlank(missingKeys, "city", user.getCity());

        if (user.getState() == null || user.getState().getStateId() == null) {
            missingKeys.add("state_id");
        } else if (user.getState().getStateCode() == null || user.getState().getStateCode().isBlank()) {
            missingKeys.add("state_id");
        }
        addIfBlank(missingKeys, "zipCode", user.getZipCode());

        return new ProfileCompletenessResponse(missingKeys.isEmpty(), missingKeys);
    }

    private void addIfBlank(List<String> missingKeys, String key, String value) {
        if (value == null || value.isBlank()) missingKeys.add(key);
    }

    @Override
    public WizardStatusResponse getWizardStatus(String userId) {
    UserProfileResponse userProfile = getUserProfileById(userId);

    String addressAvailable = (userProfile.addressLine1() != null && !userProfile.addressLine1().trim().isEmpty())
            ? "Y" : "N";

    return new WizardStatusResponse(
        userId,
        userProfile.promotionWizardStage(),
        addressAvailable
    );
}
    
    @Override
    public AddressStatusResponse getAddressStatus(String userId) {
    UserProfileResponse userProfile = getUserProfileById(userId);

    String addressAvailable = (userProfile.addressLine1() != null && !userProfile.addressLine1().trim().isEmpty())
            ? "Y" : "N";

    return new AddressStatusResponse(
        userId,
        addressAvailable
    );
}




    @Override
    public List<UserProfileResponse> getUserProfileByEmail(String email) {
        List<User> users = userRepository.findByPrimaryEmailAddress(email);

        if (users.isEmpty()) {
            throw new UserNotFoundException(email);
        }

        return users.stream()
                .map(this::mapToUserProfileResponse)
                .toList();

    }

    private UserProfileResponse mapToUserProfileResponse(User user) {
        return UserProfileResponse.builder()
                .id(user.getId())
                .firstName(user.getFirstName())
                .middleName(user.getMiddleName())
                .lastName(user.getLastName())
                .fullName(user.getFullName())
                .emailAddress(user.getPrimaryEmailAddress())
                .phoneNumber(user.getPrimaryPhoneNumber())
                .timeZone(user.getTimeZone())
                .isEu(user.getIsEu())
                .externalAuthProvider(user.getExternalAuthProvider())
                .profilePicturePath(user.getProfilePicturePath())
                .addressLine1(user.getAddressLine1())
                .addressLine2(user.getAddressLine2())
                .addressLine3(user.getAddressLine3())
                .city(user.getCity())
                .zipCode(user.getZipCode())
                .lastUpdateDate(user.getLastUpdateDate())
                .stateName(user.getState() != null ? user.getState().getStateName() : null)
                .countryName(user.getCountry() != null ? user.getCountry().getCountryName() : null)
                .userStatus(user.getUserStatus() != null ? user.getUserStatus().getUserStatus() : null)
             //   .userCategory(user.getUserCategory() != null ? user.getUserCategory().getUserCategory() : null)
                .gender(user.getGender())
                .lastLocation(user.getLastLocation())
                .language1(user.getLanguage1())
                .language2(user.getLanguage2())
                .language3(user.getLanguage3())
                .dob(user.getDob())
                .promotionWizardStage(user.getVolunteerStage())
                .promotionWizardLastUpdateDate(user.getVolunteerUpdateDate())
                .build();
    }

    @Override
    public OrganizationResponse updateUserOrganization(String userId, UpdateOrganizationRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException(userId));

        Organization organization = organizationRepository.findByUser(user).orElse(null);

        if (organization == null) {
            organization = new Organization();
            organization.setUser(user);
        }

        if (request.organizationName() != null) organization.setOrganizationName(request.organizationName());
        if (request.organizationType() != null) organization.setOrganizationType(request.organizationType());
        if (request.phoneNumber() != null) organization.setPhoneNumber(request.phoneNumber());
        if (request.email() != null) organization.setEmail(request.email());
        if (request.url() != null) organization.setUrl(request.url());
        if (request.streetAddress1() != null) organization.setStreetAddress1(request.streetAddress1());
        if (request.streetAddress2() != null) organization.setStreetAddress2(request.streetAddress2());
        if (request.city() != null) organization.setCity(request.city());
        if (request.state() != null) organization.setState(request.state());
        if (request.zipCode() != null) organization.setZipCode(request.zipCode());

        organization.setLastUpdateDate(ZonedDateTime.now(ZoneId.of("UTC")));
        Organization updatedOrganization = organizationRepository.save(organization);

        return OrganizationResponse.builder()
                .id(updatedOrganization.getId())
                .organizationName(updatedOrganization.getOrganizationName())
                .organizationType(updatedOrganization.getOrganizationType())
                .phoneNumber(updatedOrganization.getPhoneNumber())
                .email(updatedOrganization.getEmail())
                .url(updatedOrganization.getUrl())
                .streetAddress1(updatedOrganization.getStreetAddress1())
                .streetAddress2(updatedOrganization.getStreetAddress2())
                .city(updatedOrganization.getCity())
                .state(updatedOrganization.getState())
                .zipCode(updatedOrganization.getZipCode())
                .build();
    }

    @Override
    public OrganizationResponse getOrganizationByUserId(String userId) {
        Organization organization = organizationRepository.findByUserId(userId)
                .orElseThrow(() -> new UserOrganizationNotFoundException(userId));

        return OrganizationResponse.builder()
                .id(organization.getId())
                .organizationName(organization.getOrganizationName())
                .organizationName(organization.getOrganizationName())
                .organizationType(organization.getOrganizationType())
                .phoneNumber(organization.getPhoneNumber())
                .email(organization.getEmail())
                .url(organization.getUrl())
                .streetAddress1(organization.getStreetAddress1())
                .streetAddress2(organization.getStreetAddress2())
                .city(organization.getCity())
                .state(organization.getState())
                .zipCode(organization.getZipCode())
                .build();
    }
    // Profile Pic Upload
    // S3 URI <-> DB //
    @Override
    public void setProfilePicturePath(String userId, String s3Uri) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException(userId));
        user.setProfilePicturePath(s3Uri);  // store S3 URI here
        user.setLastUpdateDate(ZonedDateTime.now(ZoneId.of("UTC")));
        userRepository.save(user);
    }

    @Override
    public Optional<String> getProfilePicturePath(String userId) {
        return userRepository.findById(userId)
                .map(User::getProfilePicturePath)
                .filter(Objects::nonNull)
                .filter(s -> !s.isBlank());
    }
    @Override
    public boolean userExists(String userId) {
        return userRepository.existsById(userId);
    }

    @Override
    public String getUserIdByEmailForAuth(String email) {
        if (email == null || email.isBlank()) {
            throw new UserNotFoundException("email is blank");
        }
        var userOpt = userRepository.findFirstByPrimaryEmailAddressOrderByLastUpdateDateDesc(email);
        if (userOpt.isEmpty()) {
            userOpt = userRepository.findFirstByPrimaryEmailAddressOrderByIdDesc(email);
        }

        User user = userOpt.orElseThrow(() -> new UserNotFoundException(email));
        return user.getId();
    }

    @Override
    public UserExistsResponse checkUserExists(CheckUserExistsRequest request) {
        String firstName = request.firstName().trim();
        String email = request.email() != null ? request.email().trim() : null;
        String phone = request.phone() != null ? request.phone().trim() : null;

        boolean hasEmail = email != null && !email.isEmpty();
        boolean hasPhone = phone != null && !phone.isEmpty();

        List<String> matchCriteria = new ArrayList<>();
        matchCriteria.add("firstName");

        List<User> matchedUsers = userRepository.findByFirstNameIgnoreCase(firstName);

        if (matchedUsers.isEmpty()) {
            return UserExistsResponse.builder()
                    .exists(false)
                    .userId(null)
                    .matchedOn(null)
                    .build();
        }

        // Apply additional filters to strengthen the match
        // Filter by email if provided
        if (hasEmail) {
            List<User> emailFiltered = matchedUsers.stream()
                    .filter(u -> email.equalsIgnoreCase(u.getPrimaryEmailAddress()))
                    .toList();
            if (!emailFiltered.isEmpty()) {
                matchCriteria.add("email");
                matchedUsers = emailFiltered;
            }
        }

        // Filter by phone if provided
        if (hasPhone) {
            List<User> phoneFiltered = matchedUsers.stream()
                    .filter(u -> phone.equals(u.getPrimaryPhoneNumber()))
                    .toList();
            if (!phoneFiltered.isEmpty()) {
                matchCriteria.add("phone");
                matchedUsers = phoneFiltered;
            }
        }

        // Return the first matched user
        return UserExistsResponse.builder()
                .exists(true)
                .userId(matchedUsers.get(0).getId())
                .matchedOn(String.join(", ", matchCriteria))
                .build();
    }

}
