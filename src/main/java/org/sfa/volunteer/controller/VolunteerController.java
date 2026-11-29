package org.sfa.volunteer.controller;
import lombok.extern.slf4j.Slf4j;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.sfa.volunteer.config.db.DbRegion;
import org.sfa.volunteer.config.db.DbRegionContext;
import org.sfa.volunteer.dto.common.SaayamResponse;
import org.sfa.volunteer.dto.common.SaayamStatusCode;
import org.sfa.volunteer.dto.request.VolunteerRequest;
import org.sfa.volunteer.dto.response.PaginationResponse;
import org.sfa.volunteer.dto.response.VolunteerResponse;
import org.sfa.volunteer.model.User;
import org.sfa.volunteer.service.IdFileStorageService;
import org.sfa.volunteer.service.VolunteerService;
import org.sfa.volunteer.util.ResponseBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.sfa.volunteer.exception.VolunteerException;
import org.sfa.volunteer.config.db.DbRegion;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Base64;
import java.util.Map;
import software.amazon.awssdk.services.s3.S3Client;

@Slf4j

@RestController
@RequestMapping("/0.0.1/volunteers")
public class VolunteerController {
    private final VolunteerService volunteerService;
    private final ResponseBuilder responseBuilder;


    private final IdFileStorageService idFileStorageService;
    private final S3Client s3ClientUs;
    private static final String HDR_REGION  = "X-Dev-Region";

    @Autowired
    public VolunteerController(VolunteerService volunteerService, ResponseBuilder responseBuilder, IdFileStorageService idFileStorageService
    , @Qualifier("s3ClientUs") S3Client s3ClientUs) {
        this.volunteerService = volunteerService;
        this.responseBuilder = responseBuilder;
        this.idFileStorageService = idFileStorageService;
        this.s3ClientUs = s3ClientUs;
    }

    @PostMapping("/createvolunteer")
    public SaayamResponse<VolunteerResponse> createVolunteer(@Valid @RequestBody VolunteerRequest request) throws Exception {

          DbRegion region = volunteerService.getRegionById(request.userId());

           try {
             DbRegionContext.set(region);

            VolunteerResponse response = volunteerService.createVolunteer(request);
            return responseBuilder.buildSuccessResponse(SaayamStatusCode.VOLUNTEER_CREATED, response);

           } finally {
                DbRegionContext.clear();
        }
    }

    @PutMapping("/updatevolunteer")
    public SaayamResponse<VolunteerResponse> updateVolunteer(@Valid @RequestBody VolunteerRequest request) throws Exception {
        VolunteerResponse response = volunteerService.updateVolunteer(request);
        return responseBuilder.buildSuccessResponse(SaayamStatusCode.VOLUNTEER_UPDATED, new Object[]{request.userId()}, response);
    }

    @PutMapping("/updatestep1")
    public SaayamResponse<VolunteerResponse> updateVolunteerStep1(
            @Valid @RequestBody VolunteerRequest request) throws Exception {

      //  DbRegion region = volunteerService.getRegionById(request.userId());

     //   try {
       //     DbRegionContext.set(region);

            VolunteerResponse response =
                    volunteerService.updateVolunteerStep1(request);

            return responseBuilder.buildSuccessResponse(
                    SaayamStatusCode.VOLUNTEER_UPDATED,
                    new Object[]{request.userId()},
                    response
            );

//        } finally {
//            DbRegionContext.clear();
//        }
    }

    @PutMapping("/updatestep3")
    public SaayamResponse<VolunteerResponse> updateVolunteerStep3(@Valid @RequestBody VolunteerRequest request) throws Exception {
        VolunteerResponse response = volunteerService.updateVolunteerStep3(request);
        return responseBuilder.buildSuccessResponse(SaayamStatusCode.VOLUNTEER_UPDATED, new Object[]{request.userId()}, response);
    }

    @PutMapping("/updatestep4")
    public SaayamResponse<VolunteerResponse> updateVolunteerStep4(@Valid @RequestBody VolunteerRequest request) throws Exception {
        VolunteerResponse response = volunteerService.updateVolunteerStep4(request);
        return responseBuilder.buildSuccessResponse(SaayamStatusCode.VOLUNTEER_UPDATED, new Object[] { request.userId() }, response);
    }

    @PutMapping("/updatecompletion")
    public SaayamResponse<VolunteerResponse> updateVolunteerCompletion(@Valid @RequestBody VolunteerRequest request) throws Exception {
        VolunteerResponse response = volunteerService.updateVolunteerCompletion(request);
        return responseBuilder.buildSuccessResponse(SaayamStatusCode.VOLUNTEER_UPDATED, new Object[]{request.userId()}, response);
    }

    @GetMapping("/all")
    public SaayamResponse<PaginationResponse<VolunteerResponse>> getVolunteersWithPagination(
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {
        PaginationResponse<VolunteerResponse> response = volunteerService.findAllVolunteersWithPagination(page, size);
        return responseBuilder.buildSuccessResponse(SaayamStatusCode.SUCCESS, response);
    }

    @GetMapping("/{userId}")
    public SaayamResponse<VolunteerResponse> getVolunteerDetails(@PathVariable String userId) throws Exception {
        VolunteerResponse response = volunteerService.getVolunteerByUserId(userId);
        return responseBuilder.buildSuccessResponse(SaayamStatusCode.SUCCESS, new Object[]{userId}, response);
    }

       // 1) UPLOAD (Base64)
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

    @PutMapping("/update2")
    public SaayamResponse<Map<String, Object>> updatestep2upload(
            @RequestBody Map<String, String> body,
            HttpServletRequest req) {

        String userId = body.get("userId");
        String contentType = body.get("contentType");
        String base64 = body.get("base64");
        Object stepObj = body.get("step");
        Boolean tempDoc = Boolean.valueOf("false");

        if (stepObj == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "step is required");
        }

        int step;
        try {
            step = Integer.parseInt(stepObj.toString());
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "step must be numeric");
        }

        if (step !=  2){
            throw VolunteerException.volunteerInvalidStep(userId);
        }

        if (userId == null || userId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId is required");
        }
        if (contentType == null || contentType.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "contentType is required");
        }
        if (base64 == null || base64.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "base64 is required");
        }

        Map<String, Object> payload = idFileStorageService.uploadBase64(
                userId,
                base64,
                regionHint(req),
                tempDoc
        );

       volunteerService.updateUserById(userId,step);

        return responseBuilder.buildSuccessResponse(
                SaayamStatusCode.SUCCESS,
                payload
        );
    }

    @PutMapping("/approveId")
    public SaayamResponse<Map<String, Object>> approveGovtId(
            @RequestBody Map<String, String> body,
            HttpServletRequest req) {


        String userId = body.get("userId");
        Boolean approve = Boolean.parseBoolean(body.get("approve"));

        if (userId == null || userId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId is required");
        }

        authorize(req, userId);

        Map<String, Object> payload = idFileStorageService.approveId(
                userId,
                approve
        );

        return responseBuilder.buildSuccessResponse(
                SaayamStatusCode.SUCCESS,
                payload
        );
    }
@PostMapping("/uploadId")
public SaayamResponse<Map<String, Object>> uploadProfileFile(
        @RequestBody Map<String, String> body,
        HttpServletRequest req) {

    String userId = body.get("userId");
    String contentType = body.get("contentType");
    String base64 = body.get("base64");
    Object value = body.get("tempDoc");

    Boolean tempDoc = null;
    boolean tempExists = body.containsKey("tempDoc");

    if (value instanceof Boolean) {
        tempDoc = (Boolean) value;
    }

    if (!tempExists) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "TempDoc is required");
    }

    if (tempDoc == null) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "temp value is null or not a boolean");
    }

    log.info("body" + body);

    if (userId == null || userId.isBlank()) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId is required");
    }
    if (contentType == null || contentType.isBlank()) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "contentType is required");
    }
    if (base64 == null || base64.isBlank()) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "base64 is required");
    }

     authorize(req, userId);

    Map<String, Object> payload = idFileStorageService.uploadBase64(
                userId,
                base64,
                regionHint(req),
                tempDoc
        );

    return responseBuilder.buildSuccessResponse(
            SaayamStatusCode.SUCCESS,
            payload
    );
}


    // 2) VIEW (Base64 JSON)
// 2) VIEW (Base64 JSON) – supports IMAGE + PDF
    @GetMapping("/uploadId/view")
    public SaayamResponse<Map<String, Object>> viewProfileFile(
            @RequestParam("userId") String userId,
            @RequestParam("tempDoc") Boolean tempDoc,
            HttpServletRequest req) {

        if (userId == null || userId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId is required");
        }

        if (tempDoc == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "tempDoc is required");
        }

        var fileOpt = idFileStorageService.download(
                userId,
                regionHint(req),
                tempDoc
        );

        //  authorize(req, userId);

        if (fileOpt.isEmpty()) {
            return responseBuilder.buildSuccessResponse(
                    SaayamStatusCode.SUCCESS,
                    Map.of("found", false)
            );
        }

        var file = fileOpt.get();
        String base64 = Base64.getEncoder().encodeToString(file.bytes());

        return responseBuilder.buildSuccessResponse(
                SaayamStatusCode.SUCCESS,
                Map.of(
                        "found", true,
                        "userId", userId,
                        "contentType", file.contentType(),
                        "base64", base64
                )
        );
    }


    // 3) DELETE
    @DeleteMapping("/uploadId/delete")
    public SaayamResponse<Map<String, String>> deleteProfileFile(@RequestBody Map<String, String> body, HttpServletRequest req) {

        String userId = body.get("userId");
        Object value = body.get("tempDoc");

        Boolean tempDoc = null;
        boolean tempExists = body.containsKey("tempDoc");

        if (value instanceof Boolean) {
            tempDoc = (Boolean) value;
        }

        if (!tempExists) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "TempDoc is required");
        }

        if (tempDoc == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "temp value is null or not a boolean");
        }

        if (userId == null || userId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId is required");
        }

      //  authorize(req, userId);

        idFileStorageService.delete(userId, regionHint(req),tempDoc);

        return responseBuilder.buildSuccessResponse(
                SaayamStatusCode.SUCCESS,
                Map.of("userId", userId, "message", "Profile ID deleted")
        );
    }

}
