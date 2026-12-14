package org.sfa.volunteer.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import jakarta.transaction.Transactional;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.sfa.volunteer.dto.request.VolunteerRequest;
import org.sfa.volunteer.dto.request.VolunteerUserAvailabilityRequest;
import org.sfa.volunteer.dto.response.PaginationResponse;
import org.sfa.volunteer.dto.response.VolunteerResponse;
import org.sfa.volunteer.dto.common.SaayamStatusCode;
import org.sfa.volunteer.exception.UserNotFoundException;
import org.sfa.volunteer.exception.VolunteerException;
import org.sfa.volunteer.exception.IdentityDocumentException;
import org.sfa.volunteer.model.DocumentStatus;
import org.sfa.volunteer.model.User;
import org.sfa.volunteer.model.Volunteer;
import org.sfa.volunteer.repository.UserRepository;
import org.sfa.volunteer.repository.VolunteerRepository;
import org.sfa.volunteer.dto.response.IdentityDocumentMetadata;
import org.sfa.volunteer.service.VolunteerService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@Transactional
public class VolunteerServiceImpl implements VolunteerService {
    private final VolunteerRepository volunteerRepository;
    private final UserRepository userRepository;

    // private final UserVolunteerSkillsRepository userVolunteerSkillsRepository;

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int DEFAULT_PAGE = 0;
    private static final int DEFAULT_SIZE = 10;

    @Autowired
    public VolunteerServiceImpl(VolunteerRepository volunteerRepository, UserRepository userRepository) {
        this.userRepository = userRepository;
        this.volunteerRepository = volunteerRepository;
        // this.userVolunteerSkillsRepository = userVolunteerSkillsRepository;
    }

    private void updateUser(User user, Integer step) {
        user.setVolunteerStage(step);
        user.setVolunteerUpdateDate(ZonedDateTime.now(ZoneId.of("UTC")));
        userRepository.save(user);
    }

    @Override
    public VolunteerResponse createVolunteer(VolunteerRequest request) throws Exception {
        User user = userRepository.findById(request.userId())
                .orElseThrow(() -> new UserNotFoundException(request.userId()));

        Volunteer existing = volunteerRepository.findById(request.userId()).orElse(null);
        if (existing != null) throw VolunteerException.volunteerExists(request.userId());

        if (request.step() != 1) throw VolunteerException.volunteerInvalidStep(request.userId());

        Volunteer volunteer = Volunteer.builder()
                .user(user)
                .termsAndConditions(request.termsAndConditions())
                .termsAcceptedAt(LocalDateTime.now(ZoneId.of("UTC")))
                .build();

        volunteer = volunteerRepository.save(volunteer);
        updateUser(user, request.step());

        return mapToVolunteerResponse(volunteer);
    }

    @Override
    public VolunteerResponse updateVolunteer(VolunteerRequest request) throws Exception {
        if (request.step() == 1) return updateVolunteerStep1(request);
        if (request.step() == 2) return updateVolunteerStep2(request);
        if (request.step() == 3) return updateVolunteerStep3(request);
        if (request.step() == 4) return updateVolunteerStep4(request);
        throw VolunteerException.volunteerInvalidStep(request.userId());
    }

    @Override
    public VolunteerResponse updateVolunteerStep1(VolunteerRequest request) throws Exception {
        User user = userRepository.findById(request.userId())
                .orElseThrow(() -> new UserNotFoundException(request.userId()));

        Volunteer volunteer = volunteerRepository.findById(request.userId())
                .orElseThrow(() -> VolunteerException.volunteerNotFound(request.userId()));

        if (request.step() != 1) throw VolunteerException.volunteerInvalidStep(request.userId());

        volunteer.setUser(user);
        volunteer.setTermsAndConditions(request.termsAndConditions());
        volunteer.setTermsAcceptedAt(LocalDateTime.now(ZoneId.of("UTC")));

        volunteer = volunteerRepository.save(volunteer);
        updateUser(user, request.step());

        return mapToVolunteerResponse(volunteer);
    }

    @Override
    public VolunteerResponse saveVolunteerStep1(VolunteerRequest request) {
        if (!Boolean.TRUE.equals(request.termsAndConditions())) {
            throw new IllegalArgumentException("Terms and conditions must be accepted");
        }

        String userId = request.userId();
        log.info("Step 1 [{}]: reading user from users table", userId);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException(userId));

        log.info("Step 1 [{}]: reading volunteer record from volunteer_details", userId);
        Optional<Volunteer> existing = volunteerRepository.findById(userId);
        Volunteer volunteer = existing.orElseGet(() -> Volunteer.builder().user(user).build());
        // Keep the date the user first accepted; resubmitting Step 1 doesn't change it.
        if (!Boolean.TRUE.equals(volunteer.getTermsAndConditions()) || volunteer.getTermsAcceptedAt() == null) {
            volunteer.setTermsAcceptedAt(LocalDateTime.now(ZoneId.of("UTC")));
        }
        volunteer.setTermsAndConditions(true);
        // Flush now so a duplicate insert from a concurrent first submit fails here, as a
        // DataIntegrityViolationException the handler can retry as an update.
        log.info("Step 1 [{}]: {} volunteer_details row", userId, existing.isPresent() ? "updating existing" : "inserting new");
        volunteer = volunteerRepository.saveAndFlush(volunteer);
        log.info("Step 1 [{}]: volunteer_details row saved", userId);

        // Keep later progress if the user is already past Step 1.
        Integer stage = user.getVolunteerStage();
        int newStage = (stage == null || stage < 1) ? 1 : stage;
        // Update only the wizard columns; saving the whole User would fail its validation
        // for users with an incomplete profile (e.g. blank time zone).
        log.info("Step 1 [{}]: updating wizard progress in users table (stage {} -> {})", userId, stage, newStage);
        int rows = userRepository.updateVolunteerWizardProgress(user.getId(), newStage, ZonedDateTime.now(ZoneId.of("UTC")));
        log.info("Step 1 [{}]: wizard progress updated ({} row)", userId, rows);

        return mapToVolunteerResponse(volunteer);
    }

    @Override
    public VolunteerResponse updateVolunteerStep2(VolunteerRequest request) throws Exception {
        User user = userRepository.findById(request.userId())
                .orElseThrow(() -> new UserNotFoundException(request.userId()));

        Volunteer volunteer = volunteerRepository.findById(request.userId())
                .orElseThrow(() -> VolunteerException.volunteerNotFound(request.userId()));

        if (request.step() != 2) throw VolunteerException.volunteerInvalidStep(request.userId());

        volunteer.setUser(user);

        // Persist new DB columns
        if (request.govtIdPath1() != null) {
            volunteer.setGovtIdPath1(request.govtIdPath1());
            volunteer.setPath1UpdatedAt(LocalDateTime.now(ZoneId.of("UTC")));
        }
        if (request.govtIdPath2() != null) {
            volunteer.setGovtIdPath2(request.govtIdPath2());
            volunteer.setPath2UpdatedAt(LocalDateTime.now(ZoneId.of("UTC")));
        }

        volunteer = volunteerRepository.save(volunteer);
        updateUser(user, request.step());

        return mapToVolunteerResponse(volunteer);
    }
    
    @Override
    public IdentityDocumentMetadata getIdentityDocumentMetadata(String userId, int documentSlot) throws Exception {
        validateSlot(documentSlot);

        Volunteer volunteer = volunteerRepository.findById(userId)
            .orElseThrow(() -> VolunteerException.volunteerNotFound(userId));
       
        
        String path = (documentSlot == 1) ? volunteer.getGovtIdPath1() : volunteer.getGovtIdPath2();
        if (path == null || path.isBlank()) {
           return null;   // no document stored in this slot
        }

       String name = (documentSlot == 1) ? volunteer.getGovtIdName1() : volunteer.getGovtIdName2();
        LocalDate expiry = (documentSlot == 1) ? volunteer.getGovtIdExpiry1() : volunteer.getGovtIdExpiry2();
        DocumentStatus status = (expiry == null) ? DocumentStatus.VALID : DocumentStatus.from(expiry);

       return new IdentityDocumentMetadata(name, expiry, status);
    }

    @Override
    public VolunteerResponse updateVolunteerStep3(VolunteerRequest request) throws Exception {
        User user = userRepository.findById(request.userId())
                .orElseThrow(() -> new UserNotFoundException(request.userId()));

        Volunteer volunteer = volunteerRepository.findById(request.userId())
                .orElseThrow(() -> VolunteerException.volunteerNotFound(request.userId()));

        if (request.step() != 3) throw VolunteerException.volunteerInvalidStep(request.userId());

        volunteer.setUser(user);
        volunteer = volunteerRepository.save(volunteer);
        updateUser(user, request.step());

        return mapToVolunteerResponse(volunteer);
    }

    @Override
    public VolunteerResponse updateVolunteerStep4(VolunteerRequest request) throws Exception {
        User user = userRepository.findById(request.userId())
                .orElseThrow(() -> new UserNotFoundException(request.userId()));

        Volunteer volunteer = volunteerRepository.findById(request.userId())
                .orElseThrow(() -> VolunteerException.volunteerNotFound(request.userId()));

        if (request.step() != 4) throw VolunteerException.volunteerInvalidStep(request.userId());

        volunteer.setUser(user);

        // Convert request.availability -> availability_days + availability_times JSONB
        List<VolunteerUserAvailabilityRequest> avail = Optional.ofNullable(request.availability())
                .orElse(Collections.emptyList());

        ArrayNode days = MAPPER.createArrayNode();
        Set<String> uniqueDays = new LinkedHashSet<>();
        for (var a : avail) {
            if (a != null && a.dayOfWeek() != null) uniqueDays.add(a.dayOfWeek());
        }
        uniqueDays.forEach(days::add);

        // Store full availability items as JSON array
        JsonNode times = MAPPER.valueToTree(avail);

        volunteer.setAvailabilityDays(days);
        volunteer.setAvailabilityTimes(times);

        volunteer = volunteerRepository.save(volunteer);
        updateUser(user, request.step());

        return mapToVolunteerResponse(volunteer);
    }


    // @Override
    // public UserVolunteerSkillsResponse findSkillsList() throws Exception {
    // return null;
    // }

    @Override
    public VolunteerResponse updateVolunteerCompletion(VolunteerRequest request) throws Exception {
        User user = userRepository.findById(request.userId())
                .orElseThrow(() -> new UserNotFoundException(request.userId()));

        Volunteer volunteer = volunteerRepository.findById(request.userId())
                .orElseThrow(() -> VolunteerException.volunteerNotFound(request.userId()));

        Integer step = request.step() != null ? request.step() : 4;
        updateUser(user, step);

        return mapToVolunteerResponse(volunteer);
    }

    @Override
    public VolunteerResponse getVolunteerByUserId(String userId) throws Exception {
        Volunteer volunteer = volunteerRepository.findById(userId)
                .orElseThrow(() -> VolunteerException.volunteerNotFound(userId));
        return mapToVolunteerResponse(volunteer);
    }
    
   @Override
    public void updateGovtIdPath(String userId, int documentSlot, String s3Path) throws Exception {
        validateSlot(documentSlot);

        Volunteer volunteer = volunteerRepository.findById(userId)
            .orElseThrow(() -> VolunteerException.volunteerNotFound(userId));

        LocalDateTime now = LocalDateTime.now(ZoneId.of("UTC"));

        if (documentSlot == 1) {
            volunteer.setGovtIdPath1(s3Path);
            volunteer.setPath1UpdatedAt(now);
        } else {
            volunteer.setGovtIdPath2(s3Path);
            volunteer.setPath2UpdatedAt(now);
        }

        volunteerRepository.save(volunteer);
    }

    /**
     * Returns the stored s3:// path for a slot, or null if nothing has been
     * uploaded there yet. Callers rely on the null - it distinguishes an empty
     * slot from a missing volunteer, which throws instead.
     */
    @Override
    public String getGovtIdPath(String userId, int documentSlot) throws Exception {
        validateSlot(documentSlot);

        Volunteer volunteer = volunteerRepository.findById(userId)
                .orElseThrow(() -> VolunteerException.volunteerNotFound(userId));

        return documentSlot == 1 ? volunteer.getGovtIdPath1() : volunteer.getGovtIdPath2();
    }

    @Override
    @Transactional
    public void replaceGovtIdDocument(String userId, int documentSlot, String s3Path,
                                    String documentName, LocalDate expiresOn) throws Exception {
        validateSlot(documentSlot);
        Volunteer volunteer = volunteerRepository.findById(userId)
                .orElseThrow(() -> VolunteerException.volunteerNotFound(userId));

        LocalDateTime now = LocalDateTime.now(ZoneId.of("UTC"));
        if (documentSlot == 1) {
            volunteer.setGovtIdPath1(s3Path);
            volunteer.setPath1UpdatedAt(now);
            volunteer.setGovtIdName1(documentName);
            volunteer.setGovtIdExpiry1(expiresOn);
        } else {
            volunteer.setGovtIdPath2(s3Path);
            volunteer.setPath2UpdatedAt(now);
            volunteer.setGovtIdName2(documentName);
            volunteer.setGovtIdExpiry2(expiresOn);
        }
        volunteerRepository.save(volunteer);
    }

    @Override
    public void updateGovtIdMetadata(String userId, int documentSlot, String documentName, LocalDate expiresOn) throws Exception {
        validateSlot(documentSlot);

       Volunteer volunteer = volunteerRepository.findById(userId)
                .orElseThrow(() -> VolunteerException.volunteerNotFound(userId));

       if (documentSlot == 1) {
           volunteer.setGovtIdName1(documentName);
           volunteer.setGovtIdExpiry1(expiresOn);
       } else {
           volunteer.setGovtIdName2(documentName);
           volunteer.setGovtIdExpiry2(expiresOn);
       }

       volunteerRepository.save(volunteer);
    }

    @Override
    public PaginationResponse<VolunteerResponse> findAllVolunteersWithPagination(Integer pageNumber, Integer pageSize) {
        int pageNum = (pageNumber == null) ? DEFAULT_PAGE : pageNumber;
        int pageSizeNum = (pageSize == null) ? DEFAULT_SIZE : pageSize;

        Pageable pageable = PageRequest.of(pageNum, pageSizeNum);
        Page<Volunteer> volunteerPage = volunteerRepository.findAll(pageable);

        List<VolunteerResponse> volunteers = volunteerPage.stream()
                .map(this::mapToVolunteerResponse)
                .collect(Collectors.toList());

        return PaginationResponse.<VolunteerResponse>builder()
                .currentPage(volunteerPage.getNumber())
                .pageSize(volunteerPage.getSize())
                .totalPages(volunteerPage.getTotalPages())
                .totalItems(volunteerPage.getTotalElements())
                .items(volunteers)
                .hasNextPage(volunteerPage.hasNext())
                .hasPreviousPage(volunteerPage.hasPrevious())
                .build();
    }

    private VolunteerResponse mapToVolunteerResponse(Volunteer volunteer) {
        String uid = volunteer.getUser() != null ? volunteer.getUser().getId() : volunteer.getId();

        return VolunteerResponse.builder()
                .id(uid)
                .userId(uid)
                .termsAndConditions(volunteer.getTermsAndConditions())
                .termsAcceptedAt(volunteer.getTermsAcceptedAt())
                .govtIdPath1(volunteer.getGovtIdPath1())
                .govtIdPath2(volunteer.getGovtIdPath2())
                .path1UpdatedAt(volunteer.getPath1UpdatedAt())
                .path2UpdatedAt(volunteer.getPath2UpdatedAt())
                .availabilityDays((JsonNode) volunteer.getAvailabilityDays())
                .availabilityTimes((JsonNode) volunteer.getAvailabilityTimes())
                .createdAt(volunteer.getCreatedAt())
                .lastUpdatedAt(volunteer.getLastUpdatedAt())
                .build();
    }

    private void validateSlot(int documentSlot) {
        if (documentSlot != 1 && documentSlot != 2) {
            throw new IdentityDocumentException(SaayamStatusCode.INVALID_DOCUMENT_SLOT,
                    HttpStatus.BAD_REQUEST, "Document slot must be 1 or 2");
        }
    }
}

