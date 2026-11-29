package org.sfa.volunteer.config.db;

import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class RegionRoutingDataSource extends AbstractRoutingDataSource {

    @Override
    protected Object determineCurrentLookupKey() {
        DbRegion region = DbRegionContext.get();
        DbRegion effectiveRegion = region == null ? DbRegion.US : region;


        log.info("Routing database to region: {}, thread: {}",
                effectiveRegion,
                Thread.currentThread().getName());

        return effectiveRegion;
    }
}