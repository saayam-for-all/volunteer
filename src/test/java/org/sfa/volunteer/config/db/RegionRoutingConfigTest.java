package org.sfa.volunteer.config.db;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Uses two separate in-memory databases standing in for Virginia and Ireland. */
class RegionRoutingConfigTest {

    private static final String CURRENT_DB = "select current_catalog";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class))
            .withUserConfiguration(RegionRoutingConfig.class)
            .withPropertyValues(
                    "spring.datasource.url=jdbc:h2:mem:virginia;DB_CLOSE_DELAY=-1",
                    "spring.datasource.hikari.maximum-pool-size=1");

    @AfterEach
    void clearRegion() {
        DbRegionContext.clear();
    }

    @Test
    void withoutEuUrlTheNormalSingleDatasourceIsUsed() {
        runner.run(context -> assertThat(context.getBean(DataSource.class))
                .isInstanceOf(HikariDataSource.class));
    }

    @Test
    void blankEuUrlAlsoLeavesRoutingOff() {
        runner.withPropertyValues("app.datasource.eu.url=").run(context ->
                assertThat(context.getBean(DataSource.class)).isInstanceOf(HikariDataSource.class));
    }

    @Test
    void routesEachCallToTheCurrentRegion() {
        runner.withPropertyValues("app.datasource.eu.url=jdbc:h2:mem:ireland;DB_CLOSE_DELAY=-1")
                .run(context -> {
                    JdbcTemplate jdbc = new JdbcTemplate(context.getBean(DataSource.class));

                    assertThat(jdbc.queryForObject(CURRENT_DB, String.class)).isEqualToIgnoringCase("virginia");

                    DbRegionContext.set(DbRegion.EU);
                    assertThat(jdbc.queryForObject(CURRENT_DB, String.class)).isEqualToIgnoringCase("ireland");

                    DbRegionContext.set(DbRegion.US);
                    assertThat(jdbc.queryForObject(CURRENT_DB, String.class)).isEqualToIgnoringCase("virginia");
                });
    }

    @Test
    void poolSettingsApplyToBothRegions() {
        runner.withPropertyValues("app.datasource.eu.url=jdbc:h2:mem:ireland;DB_CLOSE_DELAY=-1")
                .run(context -> assertThat(context.getBean(RegionRoutingDataSource.class)
                        .getResolvedDataSources().values())
                        .hasSize(2)
                        .allSatisfy(ds -> assertThat(((HikariDataSource) ds).getMaximumPoolSize()).isEqualTo(1)));
    }

    @Test
    void unreachableEuDatabaseDoesNotAffectUsCalls() {
        runner.withPropertyValues("app.datasource.eu.url=jdbc:postgresql://127.0.0.1:1/none")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(new JdbcTemplate(context.getBean(DataSource.class))
                            .queryForObject(CURRENT_DB, String.class)).isEqualToIgnoringCase("virginia");
                });
    }
}
