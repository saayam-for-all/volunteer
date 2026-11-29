package org.sfa.volunteer.config.db;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;
import java.util.HashMap;
import java.util.Map;

@Configuration
public class DataSourceConfig {

    @Bean
    @ConfigurationProperties("app.datasource.us")
    public DataSourceProperties usDataSourceProperties() {
        return new DataSourceProperties();
    }

    @Bean
    public DataSource usDataSource(
            @Qualifier("usDataSourceProperties") DataSourceProperties properties) {
        return properties.initializeDataSourceBuilder()
                .type(HikariDataSource.class)
                .build();
    }

    @Bean
    @ConfigurationProperties("app.datasource.eu")
    public DataSourceProperties euDataSourceProperties() {
        return new DataSourceProperties();
    }

    @Bean
    public DataSource euDataSource(
            @Qualifier("euDataSourceProperties") DataSourceProperties properties) {
        return properties.initializeDataSourceBuilder()
                .type(HikariDataSource.class)
                .build();
    }

    @Bean
    @Primary
    public DataSource dataSource(
            @Qualifier("usDataSource") DataSource usDataSource,
            @Qualifier("euDataSource") DataSource euDataSource) {

        RegionRoutingDataSource routingDataSource = new RegionRoutingDataSource();

        Map<Object, Object> targetDataSources = new HashMap<>();
        targetDataSources.put(DbRegion.US, usDataSource);
        targetDataSources.put(DbRegion.EU, euDataSource);

        routingDataSource.setTargetDataSources(targetDataSources);
        routingDataSource.setDefaultTargetDataSource(usDataSource);
        routingDataSource.afterPropertiesSet();

        return routingDataSource;
    }
}