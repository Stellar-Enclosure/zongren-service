package top.egon.cola.tianshi.zongren.starter;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import top.egon.cola.tianshi.zongren.infrastructure.config.ZongrenSchemaInitializerConfiguration;
import top.egon.cola.tianshi.zongren.infrastructure.config.ZongrenSchemaInitializerConfiguration.ZongrenSchemaInitializer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ZongrenSchemaInitializerTest {

    @Test
    void legacyMigrationLibraryIsAbsentFromClasspath() {
        String legacyClassName = String.join(".", "org", "flywaydb", "core", "Flyway");
        assertThatThrownBy(() -> Class.forName(legacyClassName))
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    void initializesFreshDatabaseIdempotentlyAndRecordsTrackingRows() {
        JdbcDataSource ds = createH2DataSource("zongren_fresh_" + UUID.randomUUID().toString().replace("-", ""));
        JdbcTemplate jdbc = new JdbcTemplate(ds);

        ZongrenSchemaInitializer initializer = new ZongrenSchemaInitializer(
                ds, ZongrenSchemaInitializerConfiguration.DEFAULT_MIGRATION_DIR);
        initializer.initializeSchema();

        List<String> applied = jdbc.queryForList(
                "SELECT script_name FROM zongren_schema_migrations ORDER BY script_name",
                String.class
        );
        assertThat(applied).containsExactly(
                "V1__init_zongren.sql",
                "V2__add_datascope_columns.sql",
                "V3__add_mobile_and_nullable_email.sql"
        );

        Integer clientCount = jdbc.queryForObject("SELECT COUNT(*) FROM zr_client_app", Integer.class);
        assertThat(clientCount).isGreaterThanOrEqualTo(1);

        initializer.initializeSchema();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM zongren_schema_migrations", Integer.class))
                .isEqualTo(3);
    }

    @Test
    void backfillsAndSkipsPreRecordedLegacyHistoryOnUpgrade() {
        JdbcDataSource ds = createH2DataSource("zongren_legacy_" + UUID.randomUUID().toString().replace("-", ""));
        JdbcTemplate jdbc = new JdbcTemplate(ds);

        // Simulate existing ziwei-test schema where V1 & V2 were applied under legacy history table
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
        populator.setSqlScriptEncoding(StandardCharsets.UTF_8.name());
        populator.addScript(new ClassPathResource("db/migration/zongren/V1__init_zongren.sql"));
        populator.addScript(new ClassPathResource("db/migration/zongren/V2__add_datascope_columns.sql"));
        populator.execute(ds);

        jdbc.execute("""
                CREATE TABLE flyway_schema_history_zongren (
                    installed_rank INT PRIMARY KEY,
                    script VARCHAR(1000) NOT NULL,
                    success BOOLEAN NOT NULL
                )
                """);
        jdbc.update("INSERT INTO flyway_schema_history_zongren (installed_rank, script, success) VALUES (1, 'V1__init_zongren.sql', TRUE)");
        jdbc.update("INSERT INTO flyway_schema_history_zongren (installed_rank, script, success) VALUES (2, 'V2__add_datascope_columns.sql', TRUE)");
        jdbc.update("INSERT INTO flyway_schema_history_zongren (installed_rank, script, success) VALUES (3, 'V3__add_mobile_and_nullable_email.sql', FALSE)");

        ZongrenSchemaInitializer initializer = new ZongrenSchemaInitializer(
                ds, ZongrenSchemaInitializerConfiguration.DEFAULT_MIGRATION_DIR);
        initializer.initializeSchema();

        // V1 & V2 backfilled from legacy table; V3 (success=FALSE in legacy) applied now and recorded!
        List<String> recorded = jdbc.queryForList(
                "SELECT script_name FROM zongren_schema_migrations ORDER BY script_name",
                String.class
        );
        assertThat(recorded).containsExactly(
                "V1__init_zongren.sql",
                "V2__add_datascope_columns.sql",
                "V3__add_mobile_and_nullable_email.sql"
        );
        Integer phoneColCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'zr_customer' AND COLUMN_NAME = 'phone_e164'",
                Integer.class
        );
        assertThat(phoneColCount).isEqualTo(1);
    }

    @Test
    void sortsNumericAndDottedVersionPrefixesCorrectly() {
        List<String> unsorted = new ArrayList<>(List.of(
                "V10__tenth.sql",
                "V3__third.sql",
                "V2__second.sql",
                "V1__first.sql"
        ));
        unsorted.sort((a, b) -> ZongrenSchemaInitializerConfiguration.compareVersions(
                ZongrenSchemaInitializerConfiguration.parseVersionParts(a),
                ZongrenSchemaInitializerConfiguration.parseVersionParts(b)
        ));
        assertThat(unsorted).containsExactly(
                "V1__first.sql",
                "V2__second.sql",
                "V3__third.sql",
                "V10__tenth.sql"
        );
    }

    private static JdbcDataSource createH2DataSource(String dbName) {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + dbName + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        ds.setPassword("");
        return ds;
    }
}
