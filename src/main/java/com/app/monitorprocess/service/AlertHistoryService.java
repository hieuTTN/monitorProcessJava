package com.app.monitorprocess.service;

import com.app.monitorprocess.enums.ActionTaken;
import com.app.monitorprocess.enums.AlertSeverity;
import com.app.monitorprocess.enums.AlertType;
import com.app.monitorprocess.models.AlertLog;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Lưu lịch sử cảnh báo vào SQLite.
 *
 * Database:
 *     ~/monitor-process/data/history.db
 *
 * Khi chạy ứng dụng bằng sudo:
 *     /home/<SUDO_USER>/monitor-process/data/history.db
 */
public final class AlertHistoryService {

    private static final DateTimeFormatter DB_TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Path databasePath;
    private final String jdbcUrl;

    public AlertHistoryService() {
        this(resolveDatabasePath());
    }

    public AlertHistoryService(Path databasePath) {
        this.databasePath = databasePath.toAbsolutePath();
        this.jdbcUrl = "jdbc:sqlite:" + this.databasePath;

        initializeDatabase();
    }

    /**
     * Xác định thư mục home của user thật.
     *
     * Nếu chạy:
     *     sudo java ...
     *
     * System.getProperty("user.home") có thể trả về /root.
     * Vì vậy ưu tiên SUDO_USER.
     */
    private static Path resolveDatabasePath() {

        String sudoUser = System.getenv("SUDO_USER");

        Path home;

        if (sudoUser != null && !sudoUser.isBlank()) {

            home = Paths.get("/home", sudoUser);

        } else {

            home = Paths.get(System.getProperty("user.home"));
        }

        return home
                .resolve("monitor-process")
                .resolve("data")
                .resolve("history.db");
    }

    /**
     * Khởi tạo thư mục + database + bảng.
     */
    private void initializeDatabase() {

        try {

            Path parent = databasePath.getParent();

            if (parent != null) {
                Files.createDirectories(parent);
            }

            try (Connection connection = openConnection();
                 Statement statement = connection.createStatement()) {

                statement.execute("""
                    CREATE TABLE IF NOT EXISTS alert_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,

                        timestamp TEXT NOT NULL,

                        pid INTEGER NOT NULL,

                        process_name TEXT,

                        user_name TEXT,

                        exe_path TEXT,

                        alert_type TEXT,

                        severity TEXT,

                        message TEXT,

                        action TEXT
                    )
                    """);

                statement.execute("""
                    CREATE INDEX IF NOT EXISTS idx_alert_history_timestamp
                    ON alert_history(timestamp)
                    """);

                statement.execute("""
                    CREATE INDEX IF NOT EXISTS idx_alert_history_pid
                    ON alert_history(pid)
                    """);

                statement.execute("""
                    CREATE INDEX IF NOT EXISTS idx_alert_history_type
                    ON alert_history(alert_type)
                    """);

                statement.execute("""
                    CREATE INDEX IF NOT EXISTS idx_alert_history_severity
                    ON alert_history(severity)
                    """);
            }

        } catch (Exception e) {

            throw new RuntimeException(
                    "Không thể khởi tạo SQLite database: " + databasePath,
                    e
            );
        }
    }

    /**
     * Mở kết nối SQLite.
     */
    private Connection openConnection() throws SQLException {

        Connection connection = DriverManager.getConnection(jdbcUrl);

        /*
         * WAL giúp đọc/ghi SQLite ổn định hơn khi UI và
         * process monitor cùng truy cập database.
         */
        try (Statement statement = connection.createStatement()) {

            statement.execute("PRAGMA journal_mode=WAL");
            statement.execute("PRAGMA synchronous=NORMAL");
            statement.execute("PRAGMA busy_timeout=5000");
        }

        return connection;
    }

    /**
     * Lưu một cảnh báo vào lịch sử.
     */
    public void save(AlertLog alert) {

        if (alert == null) {
            return;
        }

        String sql = """
            INSERT INTO alert_history (
                timestamp,
                pid,
                process_name,
                user_name,
                exe_path,
                alert_type,
                severity,
                message,
                action
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {

            statement.setString(
                    1,
                    formatTime(alert.getTimestamp())
            );

            statement.setInt(
                    2,
                    alert.getPid()
            );

            statement.setString(
                    3,
                    safe(alert.getProcessName())
            );

            statement.setString(
                    4,
                    safe(alert.getUserName())
            );

            statement.setString(
                    5,
                    safe(alert.getExePath())
            );

            statement.setString(
                    6,
                    alert.getType() == null
                            ? ""
                            : alert.getType().getDisplayName()
            );

            statement.setString(
                    7,
                    alert.getSeverity() == null
                            ? ""
                            : alert.getSeverity().getDisplayName()
            );

            statement.setString(
                    8,
                    safe(alert.getMessage())
            );

            statement.setString(
                    9,
                    alert.getAction() == null
                            ? ""
                            : alert.getAction().getDisplayName()
            );

            statement.executeUpdate();

        } catch (SQLException e) {

            System.err.println(
                    "[AlertHistory] Không lưu được cảnh báo: "
                            + e.getMessage()
            );
        }
    }

    /**
     * Lấy toàn bộ lịch sử mới nhất trước.
     */
    public List<AlertHistoryRecord> findAll() {

        String sql = """
            SELECT
                id,
                timestamp,
                pid,
                process_name,
                user_name,
                exe_path,
                alert_type,
                severity,
                message,
                action
            FROM alert_history
            ORDER BY id DESC
            """;

        return query(sql);
    }

    /**
     * Lấy lịch sử giới hạn số lượng.
     *
     * Ví dụ:
     * findLatest(500)
     */
    public List<AlertHistoryRecord> findLatest(int limit) {

        String sql = """
            SELECT
                id,
                timestamp,
                pid,
                process_name,
                user_name,
                exe_path,
                alert_type,
                severity,
                message,
                action
            FROM alert_history
            ORDER BY id DESC
            LIMIT ?
            """;

        List<AlertHistoryRecord> result = new ArrayList<>();

        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {

            statement.setInt(1, Math.max(1, limit));

            try (ResultSet rs = statement.executeQuery()) {

                while (rs.next()) {
                    result.add(readRecord(rs));
                }
            }

        } catch (SQLException e) {

            throw new RuntimeException(
                    "Không đọc được lịch sử cảnh báo",
                    e
            );
        }

        return result;
    }

    /**
     * Tìm theo PID.
     */
    public List<AlertHistoryRecord> findByPid(int pid) {

        String sql = """
            SELECT
                id,
                timestamp,
                pid,
                process_name,
                user_name,
                exe_path,
                alert_type,
                severity,
                message,
                action
            FROM alert_history
            WHERE pid = ?
            ORDER BY id DESC
            """;

        List<AlertHistoryRecord> result = new ArrayList<>();

        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {

            statement.setInt(1, pid);

            try (ResultSet rs = statement.executeQuery()) {

                while (rs.next()) {
                    result.add(readRecord(rs));
                }
            }

        } catch (SQLException e) {

            throw new RuntimeException(
                    "Không đọc được lịch sử PID " + pid,
                    e
            );
        }

        return result;
    }

    /**
     * Lấy cảnh báo trong khoảng ngày.
     */
    public List<AlertHistoryRecord> findByDate(
            LocalDate from,
            LocalDate to
    ) {

        StringBuilder sql = new StringBuilder("""
            SELECT
                id,
                timestamp,
                pid,
                process_name,
                user_name,
                exe_path,
                alert_type,
                severity,
                message,
                action
            FROM alert_history
            WHERE 1 = 1
            """);

        List<Object> parameters = new ArrayList<>();

        if (from != null) {

            sql.append(" AND timestamp >= ?");
            parameters.add(
                    from.atStartOfDay().format(DB_TIME_FORMAT)
            );
        }

        if (to != null) {

            sql.append(" AND timestamp < ?");
            parameters.add(
                    to.plusDays(1)
                            .atStartOfDay()
                            .format(DB_TIME_FORMAT)
            );
        }

        sql.append(" ORDER BY id DESC");

        List<AlertHistoryRecord> result = new ArrayList<>();

        try (Connection connection = openConnection();
             PreparedStatement statement =
                     connection.prepareStatement(sql.toString())) {

            for (int i = 0; i < parameters.size(); i++) {

                statement.setObject(
                        i + 1,
                        parameters.get(i)
                );
            }

            try (ResultSet rs = statement.executeQuery()) {

                while (rs.next()) {
                    result.add(readRecord(rs));
                }
            }

        } catch (SQLException e) {

            throw new RuntimeException(
                    "Không đọc được lịch sử theo ngày",
                    e
            );
        }

        return result;
    }

    /**
     * Xóa lịch sử cũ hơn số ngày.
     *
     * Ví dụ:
     * deleteOlderThan(90)
     */
    public int deleteOlderThan(int days) {

        if (days < 1) {
            days = 1;
        }

        LocalDateTime threshold =
                LocalDateTime.now().minusDays(days);

        String sql = """
            DELETE FROM alert_history
            WHERE timestamp < ?
            """;

        try (Connection connection = openConnection();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(
                    1,
                    threshold.format(DB_TIME_FORMAT)
            );

            return statement.executeUpdate();

        } catch (SQLException e) {

            throw new RuntimeException(
                    "Không xóa được lịch sử cũ",
                    e
            );
        }
    }

    /**
     * Xóa toàn bộ lịch sử.
     */
    public int deleteAll() {

        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {

            return statement.executeUpdate(
                    "DELETE FROM alert_history"
            );

        } catch (SQLException e) {

            throw new RuntimeException(
                    "Không thể xóa lịch sử cảnh báo",
                    e
            );
        }
    }

    /**
     * Đếm tổng số cảnh báo.
     */
    public long count() {

        return countWhere("");
    }

    /**
     * Đếm theo mức độ.
     */
    public long countBySeverity(AlertSeverity severity) {

        if (severity == null) {
            return 0;
        }

        String sql = """
            SELECT COUNT(*)
            FROM alert_history
            WHERE severity = ?
            """;

        try (Connection connection = openConnection();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(
                    1,
                    severity.getDisplayName()
            );

            try (ResultSet rs = statement.executeQuery()) {

                return rs.next()
                        ? rs.getLong(1)
                        : 0;
            }

        } catch (SQLException e) {

            throw new RuntimeException(
                    "Không đếm được cảnh báo",
                    e
            );
        }
    }

    /**
     * Đếm theo loại cảnh báo.
     */
    public long countByType(AlertType type) {

        if (type == null) {
            return 0;
        }

        String sql = """
            SELECT COUNT(*)
            FROM alert_history
            WHERE alert_type = ?
            """;

        try (Connection connection = openConnection();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(
                    1,
                    type.getDisplayName()
            );

            try (ResultSet rs = statement.executeQuery()) {

                return rs.next()
                        ? rs.getLong(1)
                        : 0;
            }

        } catch (SQLException e) {

            throw new RuntimeException(
                    "Không đếm được cảnh báo",
                    e
            );
        }
    }

    /**
     * Lấy đường dẫn database.
     */
    public Path getDatabasePath() {
        return databasePath;
    }

    /**
     * Thực hiện query SELECT không parameter.
     */
    private List<AlertHistoryRecord> query(String sql) {

        List<AlertHistoryRecord> result = new ArrayList<>();

        try (Connection connection = openConnection();
             PreparedStatement statement =
                     connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {

            while (rs.next()) {
                result.add(readRecord(rs));
            }

        } catch (SQLException e) {

            throw new RuntimeException(
                    "Không đọc được lịch sử cảnh báo",
                    e
            );
        }

        return result;
    }

    /**
     * Chuyển ResultSet thành object.
     */
    private AlertHistoryRecord readRecord(ResultSet rs)
            throws SQLException {

        return new AlertHistoryRecord(
                rs.getLong("id"),
                parseTime(rs.getString("timestamp")),
                rs.getInt("pid"),
                rs.getString("process_name"),
                rs.getString("user_name"),
                rs.getString("exe_path"),
                rs.getString("alert_type"),
                rs.getString("severity"),
                rs.getString("message"),
                rs.getString("action")
        );
    }

    private long countWhere(String where) {

        String sql =
                "SELECT COUNT(*) FROM alert_history "
                        + where;

        try (Connection connection = openConnection();
             PreparedStatement statement =
                     connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {

            return rs.next()
                    ? rs.getLong(1)
                    : 0;

        } catch (SQLException e) {

            throw new RuntimeException(
                    "Không đếm được lịch sử cảnh báo",
                    e
            );
        }
    }

    private static String formatTime(LocalDateTime time) {

        if (time == null) {
            time = LocalDateTime.now();
        }

        return time.format(DB_TIME_FORMAT);
    }

    private static LocalDateTime parseTime(String value) {

        if (value == null || value.isBlank()) {
            return null;
        }

        try {
            return LocalDateTime.parse(
                    value,
                    DB_TIME_FORMAT
            );
        } catch (Exception e) {
            return null;
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    /**
     * DTO dùng cho màn hình lịch sử.
     */
    public record AlertHistoryRecord(
            long id,
            LocalDateTime timestamp,
            int pid,
            String processName,
            String userName,
            String exePath,
            String alertType,
            String severity,
            String message,
            String action
    ) {
    }
}