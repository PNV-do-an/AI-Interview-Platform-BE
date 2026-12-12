package com.aiinterview.platform.config;

import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Một số MySQL-compatible engine (Vitess/PlanetScale, TiDB, ...) không hỗ trợ
 * {@code CREATE TABLE ... SELECT}. Khi {@code baseline-on-migrate=true} và schema đã có bảng
 * nhưng chưa có {@code flyway_schema_history}, Flyway 9 tạo bảng lịch sử bằng
 * {@code CREATE TABLE ... AS SELECT} (xem MySQLDatabase#getRawCreateScript) và deploy chết với:
 * "'CREATE TABLE ... SELECT' is not implemented yet".
 *
 * <p>Strategy dưới đây chuẩn bị trước bảng lịch sử bằng DDL thường + INSERT baseline, đúng cùng
 * version/description mà Flyway sẽ dùng. Nhờ vậy Flyway thấy bảng đã tồn tại và bỏ qua nhánh
 * {@code AS SELECT}. DB trắng vẫn để Flyway tự chạy toàn bộ V1..Vn như cũ.
 */
@Configuration
@Slf4j
public class FlywayConfig {

    private static final String DEFAULT_HISTORY_TABLE = "flyway_schema_history";

    @Value("${spring.flyway.repair-on-startup:false}")
    private boolean repairOnStartup;

    @Bean
    FlywayMigrationStrategy flywayMigrationStrategy(DataSource dataSource) {
        return flyway -> {
            prepareSchemaHistoryTable(flyway.getConfiguration(), dataSource);
            if (repairOnStartup) {
                log.warn("Flyway repair-on-startup is enabled; reconciling migration history before migrate");
                flyway.repair();
            }
            flyway.migrate();
        };
    }

    private void prepareSchemaHistoryTable(org.flywaydb.core.api.configuration.Configuration configuration, DataSource dataSource) {
        String table = tableName(configuration);

        try (Connection connection = dataSource.getConnection()) {
            String catalog = currentCatalog(connection);
            if (catalog == null) {
                return;
            }

            boolean historyExists = tableExists(connection, catalog, table);
            long historyRows = historyExists ? countRows(connection, table) : 0;
            long userTables = countUserTables(connection, catalog, table);

            // DB trắng: cứ để Flyway tạo bảng lịch sử bằng CREATE TABLE thường
            // (baseline=false nên không sinh AS SELECT) rồi chạy đủ migration.
            if (userTables == 0) {
                return;
            }

            if (!configuration.isBaselineOnMigrate()) {
                return;
            }

            if (!historyExists) {
                createHistoryTable(connection, table);
                log.info("Created {} with plain DDL to avoid CREATE TABLE ... AS SELECT", table);
            }

            if (historyRows == 0) {
                insertBaselineRow(connection, table, configuration);
                log.info("Pre-inserted Flyway baseline (version {}) into {}",
                        baselineVersion(configuration), table);
            }
        } catch (SQLException e) {
            // Không chặn khởi động: nếu DB thật sự hỗ trợ AS SELECT thì Flyway vẫn tự xử lý được.
            log.warn("Could not prepare Flyway schema history table '{}': {}", table, e.getMessage());
        }
    }

    private static String tableName(org.flywaydb.core.api.configuration.Configuration configuration) {
        String table = configuration.getTable();
        return table == null || table.isBlank() ? DEFAULT_HISTORY_TABLE : table;
    }

    private static String currentCatalog(Connection connection) {
        try {
            String catalog = connection.getCatalog();
            return catalog == null || catalog.isBlank() ? connection.getSchema() : catalog;
        } catch (SQLException e) {
            return null;
        }
    }

    private static boolean tableExists(Connection connection, String catalog, String table) throws SQLException {
        String sql = "SELECT 1 FROM information_schema.tables "
                + "WHERE table_schema = ? AND table_name = ? LIMIT 1";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, catalog);
            statement.setString(2, table);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    private static long countUserTables(Connection connection, String catalog, String historyTable)
            throws SQLException {
        String sql = "SELECT COUNT(*) FROM information_schema.tables "
                + "WHERE table_schema = ? AND table_name <> ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, catalog);
            statement.setString(2, historyTable);
            try (ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getLong(1);
            }
        }
    }

    private static long countRows(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT COUNT(*) FROM `" + table + "`")) {
            resultSet.next();
            return resultSet.getLong(1);
        }
    }

    private static void createHistoryTable(Connection connection, String table) throws SQLException {
        String ddl = "CREATE TABLE IF NOT EXISTS `" + table + "` ("
                + "`installed_rank` INT NOT NULL,"
                + "`version` VARCHAR(50),"
                + "`description` VARCHAR(200) NOT NULL,"
                + "`type` VARCHAR(20) NOT NULL,"
                + "`script` VARCHAR(1000) NOT NULL,"
                + "`checksum` INT,"
                + "`installed_by` VARCHAR(100) NOT NULL,"
                + "`installed_on` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                + "`execution_time` INT NOT NULL,"
                + "`success` BOOL NOT NULL,"
                + "CONSTRAINT `" + table + "_pk` PRIMARY KEY (`installed_rank`),"
                + "KEY `" + table + "_s_idx` (`success`)"
                + ") ENGINE=InnoDB";
        try (Statement statement = connection.createStatement()) {
            statement.execute(ddl);
        }
    }

    private static void insertBaselineRow(Connection connection, String table, org.flywaydb.core.api.configuration.Configuration configuration)
            throws SQLException {
        String sql = "INSERT INTO `" + table + "` ("
                + "`installed_rank`, `version`, `description`, `type`, `script`, `checksum`, "
                + "`installed_by`, `execution_time`, `success`) "
                + "VALUES (1, ?, ?, 'BASELINE', ?, NULL, ?, 0, 1)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, baselineVersion(configuration));
            statement.setString(2, configuration.getBaselineDescription());
            statement.setString(3, configuration.getBaselineDescription());
            statement.setString(4, installedBy(configuration));
            statement.executeUpdate();
        }
    }

    private static String baselineVersion(org.flywaydb.core.api.configuration.Configuration configuration) {
        MigrationVersion version = configuration.getBaselineVersion();
        return version == null ? "1" : version.toString();
    }

    private static String installedBy(org.flywaydb.core.api.configuration.Configuration configuration) {
        String installedBy = configuration.getInstalledBy();
        return installedBy == null || installedBy.isBlank() ? "flyway" : installedBy;
    }
}
