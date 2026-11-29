package org.sfa.volunteer.service;

import org.sfa.volunteer.exception.UserNotFoundException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import lombok.extern.slf4j.Slf4j;
import java.net.URI;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service

@Slf4j
public class IdFileStorageService {

    /* ================== Dependencies ================== */

    private final VolunteerService volunteerService;
    private final S3Client s3ClientUs;
    private final S3Client s3ClientEu;

    /* ================== Configuration ================== */

    @Value("${saayam.s3.buckets.euPrivate}")
    private String euBucket;

    @Value("${saayam.s3.buckets.usPrivate}")
    private String usBucket;

    @Value("${saayam.s3.maxBytes:2097152}")
    private long maxBytes;

    @Value("${saayam.s3.allowedMime:image/jpeg,image/png,image/webp,application/pdf}")
    private String allowedMimeCsv;

    @Value("${saayam.s3.keyPattern:users/%s/governmentId.%s}")
    private String keyPattern;

    private final Map<String, String> keyByUser = new ConcurrentHashMap<>();

    /* ================== Constructor ================== */

    public IdFileStorageService(
            VolunteerService volunteerService,
            @Qualifier("s3ClientUs") S3Client s3ClientUs,
            @Qualifier("s3ClientEu") S3Client s3ClientEu
    ) {
        this.volunteerService = volunteerService;
        this.s3ClientUs = s3ClientUs;
        this.s3ClientEu = s3ClientEu;
    }

    /* ================== Public APIs ================== */


    // ⬇ Download (image or pdf)

    public record DownloadedImage(String contentType, byte[] bytes) {}

    public Optional<DownloadedImage> download(String userId, String regionHint,Boolean tempDoc) {

//        if (!volunteerService.volunteerExists(userId)) {
//            throw new UserNotFoundException(userId);
//        }

        Optional<String> uriOpt;
        if(tempDoc) {
            uriOpt = volunteerService.getIdPathTemp(userId);
        } else{
            uriOpt = volunteerService.getIdPath(userId);
        }

        log.info("uriOpt = " + uriOpt );

        if (uriOpt.isEmpty()) return Optional.empty();

        URI uri = URI.create(uriOpt.get());
        String ssp = uri.getSchemeSpecificPart();
        if (ssp.startsWith("//")) ssp = ssp.substring(2);

        int slash = ssp.indexOf('/');
        if (slash <= 0) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Invalid profile picture URI");
        }

        String bucket = ssp.substring(0, slash);
        String key = ssp.substring(slash + 1);

        String effectiveRegion = (regionHint == null || regionHint.isBlank())
                ? (bucket.equals(euBucket) ? "eu-west-1" : "us-east-1")
                : regionHint;


        log.info("effectiveRegion = " + effectiveRegion + "bucket = " + bucket + "key = " + key);

        try {
            ResponseBytes<GetObjectResponse> obj = pickClient(effectiveRegion)
                    .getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(key).build());

            String contentType = obj.response().contentType();
            if (contentType == null || contentType.isBlank()) contentType = "application/octet-stream";

            return Optional.of(new DownloadedImage(contentType, obj.asByteArray()));

        } catch (software.amazon.awssdk.services.s3.model.S3Exception e) {
            return Optional.empty();
        }
    }

    // ❌ Delete (image or pdf)
    public void delete(String userId, String regionHint,Boolean tempDoc) {

//        if (!volunteerService.volunteerExists(userId)) {
//            throw new UserNotFoundException(userId);
//        }

        Optional<String> uriOpt;

        if(tempDoc){
            uriOpt = volunteerService.getIdPathTemp(userId);
        } else {
            uriOpt = volunteerService.getIdPath(userId);
        }

        if (uriOpt.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Id not found");
        }

        URI uri = URI.create(uriOpt.get());
        String ssp = uri.getSchemeSpecificPart();
        if (ssp.startsWith("//")) ssp = ssp.substring(2);

        int slash = ssp.indexOf('/');
        if (slash <= 0) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Invalid S3 URI");
        }

        String bucket = ssp.substring(0, slash);
        String key = ssp.substring(slash + 1);

        String effectiveRegion = (regionHint == null || regionHint.isBlank())
                ? (bucket.equals(euBucket) ? "eu-west-1" : "us-east-1")
                : regionHint;

        pickClient(effectiveRegion).deleteObject(
                DeleteObjectRequest.builder().bucket(bucket).key(key).build()
        );

        if (Boolean.TRUE.equals(tempDoc)) {
            volunteerService.setIdPathTemp(userId, null);
        } else {
            volunteerService.setIdPath(userId, null);
        }

    }

   public  Map<String, Object> uploadBase64(
            String userId,
            String base64,
            String regionHint,
            Boolean tempDoc
    ) {

        if (!volunteerService.volunteerExists(userId)) {
            throw new UserNotFoundException(userId);
        }

        if (base64 == null || base64.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "base64 is required");
        }

        String cleaned = stripDataUrlPrefix(base64);

        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(cleaned);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid base64");
        }

        String detected = detectMime(bytes);

        if (detected == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unsupported type");
        }
        validate(detected, bytes.length);

        String effectiveRegion = (regionHint == null || regionHint.isBlank()) ? "us-east-1" : regionHint;
        String bucket = pickBucket(effectiveRegion);
        String key = buildKey(userId,detected);

       log.info("About to upload to S3. bucket={}, key={}, effectiveRegion={}" , bucket, key, effectiveRegion);

       try {
           pickClient(effectiveRegion).putObject(
                   PutObjectRequest.builder()
                           .bucket(bucket)
                           .key(key)
                           .contentType(detected)
                           .serverSideEncryption("AES256")
                           .build(),
                   RequestBody.fromBytes(bytes)
           );

           log.info("S3 upload success. bucket={}, key={}", bucket, key);

       } catch (software.amazon.awssdk.services.s3.model.S3Exception e) {
           String errorCode = e.awsErrorDetails() != null ? e.awsErrorDetails().errorCode() : "UNKNOWN";
           String errorMessage = e.awsErrorDetails() != null ? e.awsErrorDetails().errorMessage() : e.getMessage();
           int statusCode = e.statusCode();
           String requestId = e.requestId();

           log.error("S3Exception during upload. bucket={}, key={}, region={}, statusCode={}, errorCode={}, requestId={}, message={}",
                   bucket, key, effectiveRegion, statusCode, errorCode, requestId, errorMessage, e);

           throw new ResponseStatusException(
                   HttpStatus.INTERNAL_SERVER_ERROR,
                   "Failed to upload to S3: " + errorCode + " - " + errorMessage,
                   e
           );

       } catch (Exception e) {
           log.error("Unexpected exception during S3 upload. bucket={}, key={}, region={}",
                   bucket, key, effectiveRegion, e);

           throw new ResponseStatusException(
                   HttpStatus.INTERNAL_SERVER_ERROR,
                   "Unexpected error while uploading to S3: " + e.getMessage(),
                   e
           );
       }

       log.info("S3 upload success. bucket={}, key={}", bucket, key);

        String s3Uri = "s3://" + bucket + "/" + key;

        log.info("s3uri"+s3Uri);

        if(tempDoc){
            volunteerService.setIdPathTemp(userId, s3Uri);
        } else{
            volunteerService.setIdPath(userId, s3Uri);
        }

        keyByUser.put(userId, key);

        return Map.of(
                "userId", userId,
                "bucket", bucket,
                "key", key,
                "contentType", detected
        );
    }

    public Map<String, Object> approveId(String userId, Boolean approve) {

        if (!volunteerService.volunteerExists(userId)) {
            throw new UserNotFoundException(userId);
        }

        Optional<String> uriOpt = volunteerService.getIdPathTemp(userId);

        if (uriOpt.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Id not found");
        }

        URI uri = URI.create(uriOpt.get());

        if(approve){
            volunteerService.setIdPath(userId, String.valueOf(uri));
        } else {
            volunteerService.setIdPathTemp(userId, null);
        }
        return Map.of(
                "userId", userId
        );
    }
    // ---------------- helpers ----------------

    private String stripDataUrlPrefix(String base64) {
        int comma = base64.indexOf(',');
        if (comma > 0 && base64.substring(0, comma).contains("base64")) {
            return base64.substring(comma + 1);
        }
        return base64;
    }

    private void validate(String mime, long size) {
        String m = Optional.ofNullable(mime).orElse("").trim();
        int semi = m.indexOf(';');
        if (semi > -1) m = m.substring(0, semi).trim();

        List<String> allowed = Arrays.asList(allowedMimeCsv.split(","));
        if (!allowed.contains(m)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unsupported image type. Allowed: " + String.join(", ", allowed));
        }
        if (size <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Empty file");
        }
        if (size > maxBytes) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "Max upload size is " + (maxBytes / (1024 * 1024)) + " MB");
        }
    }

    private String buildKey(String userId, String mime) {

        String ext = switch (mime) {
            case "image/jpeg" -> "jpg";
            case "image/png" -> "png";
            case "image/webp" -> "webp";
            case "application/pdf" -> "pdf";
            default -> "bin";
        };

        return String.format(keyPattern, userId, ext);
    }

    private boolean isEu(String regionHint) {
        return regionHint != null && regionHint.trim().equalsIgnoreCase("eu-west-1");
    }

    private String pickBucket(String regionHint) {
        String bucket = isEu(regionHint) ? euBucket : usBucket;
        if (bucket == null || bucket.isBlank()) {
            throw new IllegalStateException("S3 bucket config missing: saayam.s3.buckets.*");
        }
        return bucket;
    }

    private S3Client pickClient(String regionHint) {
        return isEu(regionHint) ? s3ClientEu : s3ClientUs;
    }
    private String detectMime(byte[] bytes) {
        if (bytes == null || bytes.length < 12) return null;
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47
                && bytes[4] == 0x0D && bytes[5] == 0x0A && bytes[6] == 0x1A && bytes[7] == 0x0A) {
            return "image/png";
        }
        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "image/webp";
        }

        // PDF
        if (bytes.length >= 5 &&
                bytes[0] == '%' &&
                bytes[1] == 'P' &&
                bytes[2] == 'D' &&
                bytes[3] == 'F' &&
                bytes[4] == '-') {
            return "application/pdf";
        }

        return null;
    }
}