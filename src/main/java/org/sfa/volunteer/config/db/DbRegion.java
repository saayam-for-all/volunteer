package org.sfa.volunteer.config.db;

public enum DbRegion {
    US,
    EU;

    private static final String EU_USER_ID_PREFIX = "SID-EU-";

    /**
     * Region whose database holds this user's personal data. Per the Multi-Region
     * Data Residency ADR, EU user IDs start with SID-EU-; every other ID is US.
     */
    public static DbRegion fromUserId(String userId) {
        return userId != null && userId.startsWith(EU_USER_ID_PREFIX) ? EU : US;
    }
}
