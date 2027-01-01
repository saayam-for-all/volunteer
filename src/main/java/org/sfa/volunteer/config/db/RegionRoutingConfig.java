package org.sfa.volunteer.config.db;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

import javax.sql.DataSource;
import java.util.Map;

/**
 * Adds the Ireland database next to the existing one. Active only when
 * app.datasource.eu.url (env APP_DATASOURCE_EU_URL) is set; otherwise Spring Boot's
 * normal single datasource is used and nothing changes.
 * The US side keeps using spring.datasource.*.
 */
@Configuration
@Conditional(RegionRoutingConfig.EuDatabaseConfigured.class)
public class RegionRoutingConfig {

    private static final String EU_PREFIX = "app.datasource.eu";
    private static final String HIKARI_PREFIX = "spring.datasource.hikari";

    @Bean
    public DataSource dataSource(DataSourceProperties usProperties, Environment environment) {
        DataSourceProperties euProperties = Binder.get(environment)
                .bind(EU_PREFIX, DataSourceProperties.class).get();

        DataSource us = pool(usProperties, environment);
        RegionRoutingDataSource routing = new RegionRoutingDataSource();
        routing.setTargetDataSources(Map.of(
                DbRegion.US, us,
                DbRegion.EU, pool(euProperties, environment)));
        routing.setDefaultTargetDataSource(us);
        return routing;
    }

    /**
     * Settings go through HikariConfig, not a live pool, so binding never opens a
     * connection. The pool connects on first use, so an unreachable EU database
     * can't stop startup.
     */
    private static HikariDataSource pool(DataSourceProperties properties, Environment environment) {
        HikariConfig config = Binder.get(environment).bindOrCreate(HIKARI_PREFIX, HikariConfig.class);
        config.setDriverClassName(properties.determineDriverClassName());
        config.setJdbcUrl(properties.determineUrl());
        config.setUsername(properties.determineUsername());
        config.setPassword(properties.determinePassword());

        HikariDataSource pool = new HikariDataSource();
        config.copyStateTo(pool);
        return pool;
    }

    static class EuDatabaseConfigured implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return StringUtils.hasText(context.getEnvironment().getProperty(EU_PREFIX + ".url"));
        }
    }
}
