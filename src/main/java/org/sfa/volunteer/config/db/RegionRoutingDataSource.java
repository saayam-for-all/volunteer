package org.sfa.volunteer.config.db;

import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;

/** Sends each database call to the region set in {@link DbRegionContext}; US when unset. */
public class RegionRoutingDataSource extends AbstractRoutingDataSource {

    @Override
    protected Object determineCurrentLookupKey() {
        DbRegion region = DbRegionContext.get();
        return region == null ? DbRegion.US : region;
    }
}
