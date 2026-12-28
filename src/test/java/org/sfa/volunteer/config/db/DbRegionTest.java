package org.sfa.volunteer.config.db;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DbRegionTest {

    @Test
    void euUserIdsMapToEu() {
        assertThat(DbRegion.fromUserId("SID-EU-000-000-001")).isEqualTo(DbRegion.EU);
    }

    @Test
    void everythingElseMapsToUs() {
        assertThat(DbRegion.fromUserId("SID-00-000-000-000-000-101")).isEqualTo(DbRegion.US);
        assertThat(DbRegion.fromUserId("other")).isEqualTo(DbRegion.US);
        assertThat(DbRegion.fromUserId(null)).isEqualTo(DbRegion.US);
    }
}
