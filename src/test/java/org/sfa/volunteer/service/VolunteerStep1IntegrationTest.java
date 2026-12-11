package org.sfa.volunteer.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sfa.volunteer.dto.request.VolunteerRequest;
import org.sfa.volunteer.service.impl.VolunteerServiceImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs Step 1 against a real (H2) database so Hibernate's entity validation runs, which the
 * mocked service tests can't catch. Regression for the console test on 2026-12-10, where a
 * user with a blank time zone got a 500 ("Time zone cannot be blank.") when accepting terms.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(VolunteerServiceImpl.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class VolunteerStep1IntegrationTest {

    @Autowired VolunteerService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> "jdbc:h2:mem:volunteerstep1;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        properties.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        properties.add("spring.datasource.username", () -> "sa");
        properties.add("spring.datasource.password", () -> "test");
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.H2Dialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "none");
    }

    @BeforeEach
    void setup() {
        jdbc.execute("DROP TABLE IF EXISTS volunteer_details");
        jdbc.execute("DROP TABLE IF EXISTS user_availability");
        jdbc.execute("DROP TABLE IF EXISTS user_additional_details");
        jdbc.execute("DROP TABLE IF EXISTS users");
        new ResourceDatabasePopulator(new ClassPathResource("availability214-schema.sql")).execute(dataSource);
        jdbc.execute("""
                CREATE TABLE volunteer_details (
                    user_id VARCHAR(255) PRIMARY KEY REFERENCES users(user_id),
                    terms_and_conditions BOOLEAN, terms_accepted_at TIMESTAMP,
                    govt_id_path1 VARCHAR(500), govt_id_path2 VARCHAR(500),
                    govt_id_name1 VARCHAR(255), govt_id_name2 VARCHAR(255),
                    govt_id_expiry1 DATE, govt_id_expiry2 DATE,
                    path1_updated_at TIMESTAMP, path2_updated_at TIMESTAMP,
                    availability_days JSON, availability_times JSON,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    last_updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )""");
    }

    private static VolunteerRequest accepted(String userId) {
        return VolunteerRequest.builder().step(1).userId(userId).termsAndConditions(true).build();
    }

    @Test
    void savesStepOneForUserWithIncompleteProfile() {
        // Blank time zone and no full name: both fail User's @NotBlank checks if the whole User is saved.
        jdbc.update("INSERT INTO users(user_id, primary_email_address, time_zone) VALUES (?, ?, ?)",
                "u1", "owner@example.org", "");

        service.saveVolunteerStep1(accepted("u1"));

        assertThat(jdbc.queryForObject(
                "SELECT terms_and_conditions FROM volunteer_details WHERE user_id='u1'", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT terms_accepted_at IS NOT NULL FROM volunteer_details WHERE user_id='u1'", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT promotion_wizard_stage FROM users WHERE user_id='u1'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT promotion_wizard_last_updated_at IS NOT NULL FROM users WHERE user_id='u1'", Boolean.class)).isTrue();
        // Unrelated profile fields are left exactly as they were.
        assertThat(jdbc.queryForObject("SELECT time_zone FROM users WHERE user_id='u1'", String.class)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT full_name FROM users WHERE user_id='u1'", String.class)).isNull();
    }

    @Test
    void resubmitKeepsLaterProgressAndOriginalAcceptanceDate() {
        jdbc.update("INSERT INTO users(user_id, full_name, time_zone, promotion_wizard_stage) VALUES (?, ?, ?, ?)",
                "u2", "Test User", "UTC", 3);
        jdbc.update("INSERT INTO volunteer_details(user_id, terms_and_conditions, terms_accepted_at) VALUES (?, ?, ?)",
                "u2", true, java.sql.Timestamp.valueOf("2026-01-01 00:00:00"));

        service.saveVolunteerStep1(accepted("u2"));

        assertThat(jdbc.queryForObject(
                "SELECT promotion_wizard_stage FROM users WHERE user_id='u2'", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject(
                "SELECT terms_accepted_at FROM volunteer_details WHERE user_id='u2'", java.sql.Timestamp.class))
                .isEqualTo(java.sql.Timestamp.valueOf("2026-01-01 00:00:00"));
    }
}
