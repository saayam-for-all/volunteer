package org.sfa.volunteer.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Volunteer wizard progress, in the shape the webapp documented for the Progress API
 * (webapp issue #1756): the last completed step, whether the wizard is finished, and when
 * progress was last saved.
 *
 * @param userId            Saayam user ID, so the webapp can fill userId in the step payloads
 * @param lastCompletedStep 0 = not started, 1..4 = last step saved
 * @param isCompleted       true once the last data step (Step 4) is saved
 * @param lastUpdatedAt     ISO-8601 UTC time of the last step save, or null if none
 */
public record WizardProgressResponse(
        @JsonProperty("userId") String userId,
        @JsonProperty("lastCompletedStep") int lastCompletedStep,
        @JsonProperty("isCompleted") boolean isCompleted,
        @JsonProperty("lastUpdatedAt") String lastUpdatedAt) {
}
