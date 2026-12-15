package com.app.monitorprocess.service;

import com.app.monitorprocess.models.SshFailedLogin;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Đọc các dòng "đăng nhập SSH thất bại" từ nhật ký sshd, theo kiểu đọc tăng dần (mỗi lần gọi
 * chỉ trả về phần mới). Ưu tiên journalctl (Ubuntu mặc định dùng systemd-journald), nếu không
 * dùng được thì đọc /var/log/auth.log (hoặc /var/log/secure).
 */
public final class SshAuthLogReader {

    public enum Source {
        JOURNALCTL("journalctl"),
        AUTH_LOG("file log"),
        NONE("không có");

        private final String displayName;

        Source(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    /** sshd >= 9.8 tách thành sshd-session / sshd-auth nên phải lọc cả các tên này. */
    private static final List<String> IDENTIFIERS = List.of("sshd", "sshd-session", "sshd-auth", "ssh");
    private static final List<Path> AUTH_FILES = List.of(Path.of("/var/log/auth.log"), Path.of("/var/log/secure"));

    private static final long MAX_INITIAL_BYTES = 20L * 1024 * 1024;
    private static final long MAX_CHUNK_BYTES = 64L * 1024 * 1024;
    private static final Duration SELECT_RETRY = Duration.ofSeconds(60);
    private static final String NO_LOG_HINT = "Chưa thấy log SSH nào. Nếu máy có SSH, hãy chạy ứng dụng bằng root "
            + "hoặc thêm user vào nhóm adm/systemd-journal để đọc được log.";

    /** "Failed password for [invalid user ]root from 1.2.3.4 port 5555 ssh2" */
    private static final Pattern FAILED = Pattern.compile(
            "^Failed (\\S+) for (invalid user |illegal user )?(\\S+) from (\\S+) port (\\d+)");

    /** Dòng của rsyslog: thời gian ISO hoặc kiểu cũ "Dec 14 10:24:31", rồi host, rồi tiến trình. */
    private static final Pattern SYSLOG_LINE = Pattern.compile(
            "^(\\S+T\\S+|[A-Z][a-z]{2}\\s+\\d{1,2}\\s+\\d{2}:\\d{2}:\\d{2})\\s+\\S+\\s+"
                    + "(?:sshd|sshd-session|sshd-auth|ssh)(?:\\[\\d+\\])?:\\s+(.*)$");

    private static final DateTimeFormatter CLASSIC = new DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern("MMM d HH:mm:ss yyyy")
            .toFormatter(Locale.ENGLISH);
    private static final DateTimeFormatter JOURNAL_SINCE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ObjectMapper mapper = new ObjectMapper();

    private Source source;
    private String error = "";
    /** Đã từng đọc được ít nhất một lần đăng nhập sai (để biết có phải do thiếu quyền không). */
    private boolean sawEvents;
    private Instant lastSelectAttempt = Instant.EPOCH;

    private String cursor;

    private Path authFile;
    private long authPos;
    private Object authFileKey;

    // ------------------------------------------------------------------
    // API
    // ------------------------------------------------------------------

    public synchronized Source getSource() {
        return source == null ? Source.NONE : source;
    }

    /** Lỗi của lần đọc gần nhất, rỗng nếu bình thường. */
    public synchronized String getError() {
        return error;
    }

    /** Đọc phần log mới. Lần đầu đọc ngược lại tối đa {@code lookback}. */
    public synchronized List<SshFailedLogin> readNew(Duration lookback) {
        error = "";
        if (source == null || source == Source.NONE) {
            if (Duration.between(lastSelectAttempt, Instant.now()).compareTo(SELECT_RETRY) < 0 && source == Source.NONE) {
                error = "Không đọc được log SSH. Thử lại sau.";
                return List.of();
            }
            lastSelectAttempt = Instant.now();
            return selectSource(lookback);
        }
        return source == Source.JOURNALCTL ? readJournal(lookback) : readAuthLog(lookback);
    }

    // ------------------------------------------------------------------
    // Chọn nguồn
    // ------------------------------------------------------------------

    private List<SshFailedLogin> selectSource(Duration lookback) {
        JournalResult journal = runJournal(null, lookback);

        // journalctl có dữ liệu SSH -> dùng luôn.
        if (journal.ok && !journal.events.isEmpty()) {
            source = Source.JOURNALCTL;
            cursor = journal.cursor;
            sawEvents = true;
            return journal.events;
        }

        // journalctl trống hoặc không chạy được (có thể thiếu quyền, hoặc sshd chỉ ghi ra file):
        // dùng file log nếu đọc được.
        Path file = findReadableAuthFile();
        if (file != null) {
            source = Source.AUTH_LOG;
            authFile = file;
            authPos = 0;
            authFileKey = null;
            return readAuthLog(lookback);
        }

        if (journal.ok) {
            source = Source.JOURNALCTL;
            cursor = journal.cursor;
            error = isRoot() ? "" : NO_LOG_HINT;
            return journal.events;
        }

        source = Source.NONE;
        error = journal.error.isEmpty()
                ? "Không tìm thấy nguồn log SSH (journalctl hoặc /var/log/auth.log)."
                : "Không đọc được log SSH: " + journal.error;
        return List.of();
    }

    private static boolean isRoot() {
        return "root".equals(System.getProperty("user.name"));
    }

    private static Path findReadableAuthFile() {
        for (Path p : AUTH_FILES) {
            if (Files.isRegularFile(p) && Files.isReadable(p)) {
                return p;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // journalctl
    // ------------------------------------------------------------------

    private record JournalResult(boolean ok, List<SshFailedLogin> events, String cursor, String error) {
    }

    private List<SshFailedLogin> readJournal(Duration lookback) {
        JournalResult r = runJournal(cursor, lookback);
        if (!r.ok) {
            // Cursor không còn hợp lệ (journal đã xoay vòng) -> lần sau đọc lại theo thời gian.
            cursor = null;
            error = r.error.isEmpty() ? "journalctl lỗi." : "journalctl lỗi: " + r.error;
            return r.events;
        }
        if (r.cursor != null) {
            cursor = r.cursor;
        }
        sawEvents |= !r.events.isEmpty();
        // Không phải root mà chưa thấy log nào: nhiều khả năng journalctl không đủ quyền đọc.
        if (!sawEvents && !isRoot()) {
            error = NO_LOG_HINT;
        }
        return r.events;
    }

    private JournalResult runJournal(String afterCursor, Duration lookback) {
        List<String> cmd = new ArrayList<>(List.of(
                "journalctl", "--no-pager", "-q", "-o", "json", "--output-fields=MESSAGE"));
        if (afterCursor != null) {
            cmd.add("--after-cursor=" + afterCursor);
        } else {
            cmd.add("--since=" + LocalDateTime.now().minus(lookback).format(JOURNAL_SINCE));
        }
        for (String id : IDENTIFIERS) {
            cmd.add("SYSLOG_IDENTIFIER=" + id);
        }

        List<SshFailedLogin> events = new ArrayList<>();
        StringBuilder errorText = new StringBuilder();
        String lastCursor = null;
        Process process = null;
        try {
            process = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("{")) {
                        if (errorText.length() < 300 && !line.isBlank()) {
                            errorText.append(line.trim()).append(' ');
                        }
                        continue;
                    }
                    JsonNode node;
                    try {
                        node = mapper.readTree(line);
                    } catch (IOException e) {
                        continue;
                    }
                    String c = text(node, "__CURSOR");
                    if (c != null) {
                        lastCursor = c;
                    }
                    String message = text(node, "MESSAGE");
                    String micros = text(node, "__REALTIME_TIMESTAMP");
                    if (message == null || micros == null) {
                        continue;
                    }
                    SshFailedLogin e = parseMessage(message, fromMicros(micros));
                    if (e != null) {
                        events.add(e);
                    }
                }
            }
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return new JournalResult(false, events, lastCursor, "journalctl quá thời gian.");
            }
            boolean ok = process.exitValue() == 0;
            return new JournalResult(ok, events, lastCursor, ok ? "" : errorText.toString().trim());
        } catch (IOException e) {
            return new JournalResult(false, events, lastCursor, "Không chạy được journalctl: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) {
                process.destroyForcibly();
            }
            return new JournalResult(false, events, lastCursor, "Bị gián đoạn.");
        } catch (RuntimeException e) {
            return new JournalResult(false, events, lastCursor, "Lỗi đọc journal: " + e.getMessage());
        }
    }

    /** MESSAGE là chuỗi; journald chuyển thành mảng byte khi có ký tự lạ nên bỏ qua. */
    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v != null && v.isTextual() ? v.asText() : null;
    }

    private static Instant fromMicros(String micros) {
        long us = Long.parseLong(micros);
        return Instant.ofEpochSecond(Math.floorDiv(us, 1_000_000L), Math.floorMod(us, 1_000_000L) * 1000L);
    }

    // ------------------------------------------------------------------
    // /var/log/auth.log
    // ------------------------------------------------------------------

    private List<SshFailedLogin> readAuthLog(Duration lookback) {
        try {
            BasicFileAttributes attrs = Files.readAttributes(authFile, BasicFileAttributes.class);
            Object key = attrs.fileKey();
            if (authFileKey != null && key != null && !key.equals(authFileKey)) {
                authPos = 0; // file đã bị xoay vòng và thay bằng file mới
            }
            authFileKey = key;

            try (RandomAccessFile raf = new RandomAccessFile(authFile.toFile(), "r")) {
                long len = raf.length();
                if (len < authPos) {
                    authPos = 0;
                }
                long start = authPos;
                boolean dropFirstLine = false;
                if (start == 0 && len > MAX_INITIAL_BYTES) {
                    start = len - MAX_INITIAL_BYTES;
                    dropFirstLine = true;
                }
                if (len <= start) {
                    return List.of();
                }

                byte[] buf = new byte[(int) Math.min(len - start, MAX_CHUNK_BYTES)];
                raf.seek(start);
                raf.readFully(buf);

                // Chỉ xử lý tới dấu xuống dòng cuối; dòng đang được ghi dở để lần sau.
                int end = buf.length;
                while (end > 0 && buf[end - 1] != '\n') {
                    end--;
                }
                if (end == 0) {
                    return List.of();
                }
                authPos = start + end;

                String[] lines = new String(buf, 0, end, StandardCharsets.UTF_8).split("\n");
                Instant now = Instant.now();
                Instant cutoff = now.minus(lookback);
                List<SshFailedLogin> events = new ArrayList<>();
                for (int i = dropFirstLine ? 1 : 0; i < lines.length; i++) {
                    SshFailedLogin e = parseAuthLine(lines[i], ZoneId.systemDefault(), now);
                    if (e != null && !e.time().isBefore(cutoff)) {
                        events.add(e);
                    }
                }
                return events;
            }
        } catch (IOException | RuntimeException e) {
            error = "Không đọc được " + authFile + ": " + e.getMessage();
            return List.of();
        }
    }

    // ------------------------------------------------------------------
    // Phân tích dòng log (static để dễ kiểm thử)
    // ------------------------------------------------------------------

    /** Phân tích nội dung một dòng sshd; trả về null nếu không phải đăng nhập thất bại. */
    public static SshFailedLogin parseMessage(String message, Instant time) {
        if (message == null) {
            return null;
        }
        Matcher m = FAILED.matcher(message.trim());
        if (!m.find()) {
            return null;
        }
        return new SshFailedLogin(time, normalizeIp(m.group(4)), m.group(3),
                Integer.parseInt(m.group(5)), m.group(1), m.group(2) != null);
    }

    /** Phân tích một dòng của /var/log/auth.log; trả về null nếu không phải đăng nhập thất bại. */
    public static SshFailedLogin parseAuthLine(String line, ZoneId zone, Instant now) {
        Matcher m = SYSLOG_LINE.matcher(line);
        if (!m.matches()) {
            return null;
        }
        Instant time = parseSyslogTime(m.group(1), zone, now);
        return time == null ? null : parseMessage(m.group(2), time);
    }

    private static Instant parseSyslogTime(String token, ZoneId zone, Instant now) {
        try {
            if (token.indexOf('T') > 0) {
                return OffsetDateTime.parse(token).toInstant();
            }
            // Kiểu cũ không có năm: lấy năm hiện tại, nếu ra tương lai thì là của năm trước.
            int year = LocalDateTime.ofInstant(now, zone).getYear();
            LocalDateTime ldt = LocalDateTime.parse(token.trim().replaceAll("\\s+", " ") + " " + year, CLASSIC);
            Instant t = ldt.atZone(zone).toInstant();
            if (t.isAfter(now.plus(Duration.ofDays(1)))) {
                t = ldt.minusYears(1).atZone(zone).toInstant();
            }
            return t;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** "::ffff:1.2.3.4" (IPv4 viết dạng IPv6) -> "1.2.3.4". */
    private static String normalizeIp(String ip) {
        return ip.regionMatches(true, 0, "::ffff:", 0, 7) && ip.indexOf('.') > 0 ? ip.substring(7) : ip;
    }
}