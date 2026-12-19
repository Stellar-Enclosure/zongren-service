package top.egon.cola.tianshi.zongren.infrastructure.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import javax.sql.DataSource;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "zongren.schema-init", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ZongrenSchemaInitializerConfiguration {

    public static final String BEAN_NAME = "zongrenSchemaInitializer";
    public static final String TRACKING_TABLE = "zongren_schema_migrations";
    public static final String DEFAULT_MIGRATION_DIR = "db/migration/zongren";
    static final String INIT_SCRIPT_NAME = "V1__init_zongren.sql";
    static final String APP_LEGACY_HISTORY_TABLE = "flyway_schema_history_zongren";
    static final String DEFAULT_LEGACY_HISTORY_TABLE = "flyway_schema_history";

    @Bean(name = BEAN_NAME)
    public ZongrenSchemaInitializer zongrenSchemaInitializer(
            DataSource dataSource,
            @Value("${zongren.schema-init.location:" + DEFAULT_MIGRATION_DIR + "}") String migrationDir
    ) {
        return new ZongrenSchemaInitializer(dataSource, migrationDir);
    }

    @Bean
    public static BeanFactoryPostProcessor zongrenSchemaInitializerDependsOnPostProcessor() {
        return beanFactory -> {
            if (!beanFactory.containsBeanDefinition(BEAN_NAME)) {
                return;
            }
            for (String beanName : beanFactory.getBeanNamesForType(JdbcOperations.class, true, false)) {
                addDependsOn(beanFactory, beanName, BEAN_NAME);
            }
            for (String beanName : beanFactory.getBeanNamesForType(NamedParameterJdbcOperations.class, true, false)) {
                addDependsOn(beanFactory, beanName, BEAN_NAME);
            }
        };
    }

    private static void addDependsOn(
            ConfigurableListableBeanFactory beanFactory,
            String targetBeanName,
            String dependOnBeanName
    ) {
        if (targetBeanName.equals(dependOnBeanName) || !beanFactory.containsBeanDefinition(targetBeanName)) {
            return;
        }
        BeanDefinition bd = beanFactory.getBeanDefinition(targetBeanName);
        String[] existing = bd.getDependsOn();
        if (existing == null || existing.length == 0) {
            bd.setDependsOn(dependOnBeanName);
            return;
        }
        for (String dep : existing) {
            if (dependOnBeanName.equals(dep)) {
                return;
            }
        }
        String[] merged = Arrays.copyOf(existing, existing.length + 1);
        merged[existing.length] = dependOnBeanName;
        bd.setDependsOn(merged);
    }

    public static class ZongrenSchemaInitializer implements InitializingBean {

        private final DataSource dataSource;
        private final String migrationDir;

        public ZongrenSchemaInitializer(DataSource dataSource, String migrationDir) {
            this.dataSource = dataSource;
            this.migrationDir = normalizeMigrationDir(migrationDir);
        }

        @Override
        public void afterPropertiesSet() {
            initializeSchema();
        }

        public void initializeSchema() {
            ensureTrackingTable();
            Set<String> appliedScripts = loadAppliedScripts();
            importLegacyHistoryIfPresent(appliedScripts);

            List<MigrationScript> scripts = scanAndSortScripts();
            int executedCount = 0;
            for (MigrationScript script : scripts) {
                if (appliedScripts.contains(script.scriptName())) {
                    log.debug("Skipping already-applied Zongren migration script: {}", script.scriptName());
                    continue;
                }
                log.info("Applying Zongren SQL migration script: {}", script.scriptName());
                ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
                populator.setSqlScriptEncoding(StandardCharsets.UTF_8.name());
                populator.setContinueOnError(false);
                populator.addScript(script.resource());
                populator.execute(dataSource);

                recordAppliedScript(script.scriptName(), appliedScripts);
                executedCount++;
            }
            log.info("Zongren schema initialization completed (discovered={}, executed={}, totalApplied={})",
                    scripts.size(), executedCount, appliedScripts.size());
        }

        private void ensureTrackingTable() {
            String ddl = "CREATE TABLE IF NOT EXISTS " + TRACKING_TABLE + " ("
                    + "script_name VARCHAR(255) PRIMARY KEY, "
                    + "applied_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP"
                    + ")";
            try (Connection conn = dataSource.getConnection()) {
                boolean origAutoCommit = conn.getAutoCommit();
                try {
                    if (!origAutoCommit) {
                        conn.setAutoCommit(true);
                    }
                    try (Statement stmt = conn.createStatement()) {
                        stmt.execute(ddl);
                    }
                } finally {
                    restoreAutoCommit(conn, origAutoCommit);
                }
            } catch (SQLException ex) {
                throw new IllegalStateException("Failed to create schema tracking table " + TRACKING_TABLE, ex);
            }
        }

        private Set<String> loadAppliedScripts() {
            Set<String> applied = new HashSet<>();
            String sql = "SELECT script_name FROM " + TRACKING_TABLE;
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String name = rs.getString(1);
                    if (name != null && !name.isBlank()) {
                        applied.add(name.trim());
                    }
                }
            } catch (SQLException ex) {
                throw new IllegalStateException("Failed to load applied migrations from " + TRACKING_TABLE, ex);
            }
            return applied;
        }

        private void importLegacyHistoryIfPresent(Set<String> appliedScripts) {
            Set<String> appLegacyScripts = queryLegacyHistoryScripts(APP_LEGACY_HISTORY_TABLE);
            if (appLegacyScripts != null) {
                for (String legacyScript : appLegacyScripts) {
                    recordAppliedScript(legacyScript, appliedScripts);
                }
                return;
            }

            Set<String> genericLegacyScripts = queryLegacyHistoryScripts(DEFAULT_LEGACY_HISTORY_TABLE);
            if (genericLegacyScripts == null || genericLegacyScripts.isEmpty()) {
                return;
            }
            boolean hasOwnInitScript = genericLegacyScripts.contains(INIT_SCRIPT_NAME);
            boolean hasForeignInitScript = genericLegacyScripts.stream()
                    .anyMatch(s -> s.startsWith("V1__") && !s.equals(INIT_SCRIPT_NAME));
            if (hasForeignInitScript && !hasOwnInitScript) {
                log.info("Ignoring generic {} because it belongs to another service", DEFAULT_LEGACY_HISTORY_TABLE);
                return;
            }
            for (String legacyScript : genericLegacyScripts) {
                recordAppliedScript(legacyScript, appliedScripts);
            }
        }

        private Set<String> queryLegacyHistoryScripts(String legacyTableName) {
            String sql = "SELECT script FROM " + legacyTableName + " WHERE success = TRUE";
            try (Connection conn = dataSource.getConnection()) {
                boolean origAutoCommit = conn.getAutoCommit();
                try {
                    if (!origAutoCommit) {
                        conn.setAutoCommit(true);
                    }
                    Set<String> scripts = new LinkedHashSet<>();
                    try (PreparedStatement ps = conn.prepareStatement(sql);
                         ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            String raw = rs.getString(1);
                            String normalized = normalizeLegacyScriptName(raw);
                            if (normalized != null) {
                                scripts.add(normalized);
                            }
                        }
                    }
                    return scripts;
                } finally {
                    restoreAutoCommit(conn, origAutoCommit);
                }
            } catch (SQLException ignored) {
                return null;
            }
        }

        private void recordAppliedScript(String scriptName, Set<String> appliedScripts) {
            if (appliedScripts.contains(scriptName)) {
                return;
            }
            String sql = "INSERT INTO " + TRACKING_TABLE + " (script_name) VALUES (?)";
            try (Connection conn = dataSource.getConnection()) {
                boolean origAutoCommit = conn.getAutoCommit();
                try {
                    if (!origAutoCommit) {
                        conn.setAutoCommit(true);
                    }
                    try (PreparedStatement ps = conn.prepareStatement(sql)) {
                        ps.setString(1, scriptName);
                        ps.executeUpdate();
                    }
                } finally {
                    restoreAutoCommit(conn, origAutoCommit);
                }
                appliedScripts.add(scriptName);
            } catch (SQLException ex) {
                if ("23505".equals(ex.getSQLState())) {
                    appliedScripts.add(scriptName);
                    return;
                }
                throw new IllegalStateException(
                        "Failed to record applied migration " + scriptName + " in " + TRACKING_TABLE, ex);
            }
        }

        private List<MigrationScript> scanAndSortScripts() {
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            String pattern = "classpath*:" + migrationDir + "/V*.sql";
            Resource[] resources;
            try {
                resources = resolver.getResources(pattern);
            } catch (IOException ex) {
                throw new IllegalStateException("Failed to scan SQL migration resources at " + pattern, ex);
            }

            Map<String, Resource> uniqueByFilename = new LinkedHashMap<>();
            for (Resource resource : resources) {
                String filename = resource.getFilename();
                if (filename != null && !filename.isBlank()) {
                    uniqueByFilename.putIfAbsent(filename, resource);
                }
            }

            List<MigrationScript> scripts = new ArrayList<>(uniqueByFilename.size());
            for (Map.Entry<String, Resource> entry : uniqueByFilename.entrySet()) {
                scripts.add(new MigrationScript(
                        entry.getKey(),
                        parseVersionParts(entry.getKey()),
                        entry.getValue()
                ));
            }
            scripts.sort((a, b) -> compareVersions(a.versionParts(), b.versionParts()));
            for (int i = 1; i < scripts.size(); i++) {
                MigrationScript prev = scripts.get(i - 1);
                MigrationScript curr = scripts.get(i);
                if (compareVersions(prev.versionParts(), curr.versionParts()) == 0) {
                    throw new IllegalStateException(
                            "Duplicate migration version between " + prev.scriptName() + " and " + curr.scriptName());
                }
            }
            return scripts;
        }

        private static String normalizeMigrationDir(String rawDir) {
            if (rawDir == null || rawDir.isBlank()) {
                return DEFAULT_MIGRATION_DIR;
            }
            String dir = rawDir.trim();
            if (dir.startsWith("classpath*:")) {
                dir = dir.substring("classpath*:".length());
            } else if (dir.startsWith("classpath:")) {
                dir = dir.substring("classpath:".length());
            }
            while (dir.startsWith("/")) {
                dir = dir.substring(1);
            }
            while (dir.endsWith("/")) {
                dir = dir.substring(0, dir.length() - 1);
            }
            return dir.isEmpty() ? DEFAULT_MIGRATION_DIR : dir;
        }

        private static String normalizeLegacyScriptName(String raw) {
            if (raw == null) {
                return null;
            }
            String trimmed = raw.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("<<")) {
                return null;
            }
            int slashIdx = trimmed.lastIndexOf('/');
            return slashIdx >= 0 ? trimmed.substring(slashIdx + 1) : trimmed;
        }

        private static void restoreAutoCommit(Connection conn, boolean origAutoCommit) {
            try {
                if (!origAutoCommit && conn.getAutoCommit()) {
                    conn.setAutoCommit(false);
                }
            } catch (SQLException ignored) {
                // ignore when closing connection
            }
        }
    }

    public static List<BigInteger> parseVersionParts(String scriptName) {
        if (scriptName == null || !scriptName.startsWith("V") || !scriptName.endsWith(".sql")) {
            throw new IllegalArgumentException(
                    "Invalid migration script filename (expected V<version>__<description>.sql): " + scriptName);
        }
        int separatorIdx = scriptName.indexOf("__");
        if (separatorIdx <= 1) {
            throw new IllegalArgumentException(
                    "Invalid migration script filename (missing version before '__'): " + scriptName);
        }
        String rawVersion = scriptName.substring(1, separatorIdx);
        String[] tokens = rawVersion.split("[._]");
        if (tokens.length == 0) {
            throw new IllegalArgumentException("Empty version in migration script filename: " + scriptName);
        }
        List<BigInteger> parts = new ArrayList<>(tokens.length);
        for (String token : tokens) {
            if (token.isEmpty()) {
                throw new IllegalArgumentException(
                        "Empty version segment in migration script filename: " + scriptName);
            }
            try {
                parts.add(new BigInteger(token));
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException(
                        "Non-numeric version segment '" + token + "' in migration script filename: " + scriptName, ex);
            }
        }
        return List.copyOf(parts);
    }

    public static int compareVersions(List<BigInteger> left, List<BigInteger> right) {
        int maxLen = Math.max(left.size(), right.size());
        for (int i = 0; i < maxLen; i++) {
            BigInteger l = i < left.size() ? left.get(i) : BigInteger.ZERO;
            BigInteger r = i < right.size() ? right.get(i) : BigInteger.ZERO;
            int cmp = l.compareTo(r);
            if (cmp != 0) {
                return cmp;
            }
        }
        return 0;
    }

    record MigrationScript(String scriptName, List<BigInteger> versionParts, Resource resource) {
    }
}
