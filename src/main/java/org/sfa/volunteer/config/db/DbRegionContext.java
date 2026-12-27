package org.sfa.volunteer.config.db;

public final class DbRegionContext {

    private static final ThreadLocal<DbRegion> CURRENT_REGION = new ThreadLocal<>();

    private DbRegionContext() {}

    public static void set(DbRegion region) {
        CURRENT_REGION.set(region);
    }

    public static DbRegion get() {
        return CURRENT_REGION.get();
    }

    public static void clear() {
        CURRENT_REGION.remove();
    }
}