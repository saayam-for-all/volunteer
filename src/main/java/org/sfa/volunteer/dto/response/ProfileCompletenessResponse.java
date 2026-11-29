package org.sfa.volunteer.dto.response;

import java.util.List;

public record ProfileCompletenessResponse(
        boolean valid,
        List<String> missingKeys) {
}
