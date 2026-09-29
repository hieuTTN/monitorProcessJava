package com.app.monitorprocess.service;

import com.app.monitorprocess.enums.ActionTaken;
import com.app.monitorprocess.enums.AlertSeverity;
import com.app.monitorprocess.enums.AlertType;
import com.app.monitorprocess.models.AlertLog;
import com.app.monitorprocess.models.ProcessInfo;
import com.app.monitorprocess.models.WhitelistEntry;
import com.app.monitorprocess.util.JsonUtil;
import com.app.monitorprocess.utils.AppPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Quản lý whitelist executable.
 *
 * <p>
 * Whitelist được giữ trong RAM dưới dạng snapshot bất biến.
 * Việc đọc/copy/sort whitelist không được thực hiện trên mỗi EXEC event.
 * </p>
 *
 * <p>
 * Quy tắc:
 * <ul>
 *     <li>Whitelist rỗng => KHÔNG cho phép executable.</li>
 *     <li>So khớp basename, không phân biệt hoa thường.</li>
 *     <li>Hỗ trợ tên process bị Linux cắt còn 15 ký tự.</li>
 *     <li>Hash rỗng => chỉ kiểm tra tên.</li>
 *     <li>Hash có giá trị => phải khớp SHA-256.</li>
 *     <li>Không tìm thấy trong whitelist => DENY.</li>
 * </ul>
 * </p>
 */
public class WhitelistService {

    private static final String FILE_NAME = "whitelist.json";

    /**
     * Linux task name tối đa 15 ký tự + null terminator.
     */
    private static final int LINUX_COMM_LENGTH = 15;

    private final Path filePath;
    private final HashService hashService;

    /**
     * Danh sách gốc dùng cho CRUD.
     */
    private final List<WhitelistEntry> entries = new CopyOnWriteArrayList<>();

    /**
     * Snapshot tối ưu cho hot path của ExecGuard.
     *
     * <p>
     * Không trả trực tiếp list này ra ngoài.
     * Sau khi cập nhật whitelist, snapshot được thay atomically.
     * </p>
     */
    private volatile List<WhitelistEntry> whitelistSnapshot = List.of();

    public WhitelistService() {
        this(Path.of(AppPaths.dataFile(FILE_NAME)), new HashService());
    }

    public WhitelistService(Path filePath) {
        this(filePath, new HashService());
    }

    public WhitelistService(Path filePath, HashService hashService) {
        this.filePath = Objects.requireNonNull(filePath, "filePath");
        this.hashService = Objects.requireNonNull(hashService, "hashService");
        reload();
    }

    /**
     * Đọc lại whitelist từ file.
     */
    public final synchronized void reload() {
        try {
            List<WhitelistEntry> loaded = JsonUtil.readList(filePath.toString(), WhitelistEntry.class);
            entries.clear();

            if (loaded != null) {
                loaded.stream()
                        .filter(Objects::nonNull)
                        .map(this::normaliseEntry)
                        .filter(entry -> !entry.getProcessName().isBlank())
                        .forEach(entries::add);
            }

            rebuildSnapshot();
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Không thể đọc whitelist: " + filePath, e);
        }
    }

    /**
     * Lấy danh sách whitelist cho UI.
     *
     * <p>
     * Đây không phải hot path nên có thể copy.
     * </p>
     */
    public synchronized List<WhitelistEntry> getEntries() {
        return entries.stream()
                .map(this::copyEntry)
                .sorted(Comparator.comparing(WhitelistEntry::getProcessName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /**
     * Thêm whitelist.
     */
    public synchronized void add(String processName, String expectedSha256) {
        WhitelistEntry entry = buildEntry(processName, expectedSha256);

        boolean duplicate = entries.stream()
                .anyMatch(existing -> sameName(existing.getProcessName(), entry.getProcessName()));

        if (duplicate) {
            throw new IllegalArgumentException("Tên tiến trình đã có trong whitelist.");
        }

        entries.add(entry);
        save();
        rebuildSnapshot();
    }

    /**
     * Cập nhật whitelist.
     */
    public synchronized void update(WhitelistEntry selected, String processName, String expectedSha256) {
        if (selected == null) {
            throw new IllegalArgumentException("Chưa chọn mục whitelist cần cập nhật.");
        }

        WhitelistEntry replacement = buildEntry(processName, expectedSha256);

        boolean duplicate = entries.stream()
                .filter(existing -> existing != selected)
                .anyMatch(existing -> sameName(existing.getProcessName(), replacement.getProcessName()));

        if (duplicate) {
            throw new IllegalArgumentException("Tên tiến trình đã có trong whitelist.");
        }

        int index = indexOfIdentityOrName(selected);
        if (index < 0) {
            throw new IllegalArgumentException("Mục whitelist không còn tồn tại.");
        }

        entries.set(index, replacement);
        save();
        rebuildSnapshot();
    }

    /**
     * Xóa whitelist.
     */
    public synchronized void remove(WhitelistEntry selected) {
        if (selected == null) {
            throw new IllegalArgumentException("Chưa chọn mục whitelist cần xóa.");
        }

        if (indexOfIdentityOrName(selected) < 0) {
            return;
        }

        entries.removeIf(existing -> existing == selected || (
                sameName(existing.getProcessName(), selected.getProcessName()) &&
                        sameHash(existing.getExpectedSha256(), selected.getExpectedSha256())
        ));

        save();
        rebuildSnapshot();
    }

    /**
     * Hot path.
     *
     * <p>
     * Method này được gọi trực tiếp từ FAN_OPEN_EXEC_PERM.
     * Không đọc file whitelist và không sort/copy danh sách.
     * </p>
     */
    public boolean isAllowedExecutable(String executablePath, String fallbackProcessName) {
        String basename = basename(executablePath);
        String processName = firstNonBlank(basename, fallbackProcessName);

        if (processName.isBlank()) {
            return false;
        }

        /*
         * Snapshot được đọc atomically.
         * Không gọi getEntries() ở đây.
         */
        List<WhitelistEntry> snapshot = whitelistSnapshot;

        /*
         * Whitelist rỗng => DENY.
         */
        if (snapshot.isEmpty()) {
            return false;
        }

        for (WhitelistEntry entry : snapshot) {
            if (!matchesName(entry.getProcessName(), processName)) {
                continue;
            }

            String expectedHash = trimToEmpty(entry.getExpectedSha256());

            /*
             * Whitelist theo tên.
             */
            if (expectedHash.isEmpty()) {
                return true;
            }

            /*
             * Whitelist theo tên + SHA-256.
             * Đây là bước duy nhất có thể tốn thời gian vì phải đọc executable.
             */
            String actualHash = hashService.computeSha256(executablePath);
            return actualHash != null && expectedHash.equalsIgnoreCase(actualHash);
        }

        /*
         * Không tìm thấy executable trong whitelist.
         */
        return false;
    }

    /**
     * Kiểm tra ProcessInfo.
     */
    public boolean isAllowed(ProcessInfo process) {
        if (process == null) {
            return false;
        }

        return isAllowedExecutable(process.getExePath(), process.getName());
    }

    /**
     * Tạo cảnh báo khi process không hợp lệ.
     */
    public AlertLog check(ProcessInfo process) {
        if (process == null || isAllowed(process)) {
            return null;
        }

        AlertLog alert = new AlertLog();
        alert.setTimestamp(LocalDateTime.now());
        alert.setPid(process.getPid());
        alert.setProcessName(firstNonBlank(process.getName(), basename(process.getExePath())));
        alert.setExePath(trimToEmpty(process.getExePath()));
        alert.setUserName(trimToEmpty(process.getUserName()));
        alert.setType(AlertType.NOT_IN_WHITELIST);
        alert.setSeverity(AlertSeverity.WARNING);
        alert.setAction(ActionTaken.NONE);
        alert.setMessage("Tiến trình không nằm trong whitelist" + (
                process.getExePath() == null || process.getExePath().isBlank()
                        ? "."
                        : ": " + process.getExePath()
        ));

        return alert;
    }

    /**
     * Kiểm tra nhiều process.
     */
    public List<AlertLog> checkAll(Iterable<ProcessInfo> processes) {
        List<AlertLog> alerts = new ArrayList<>();
        if (processes == null) {
            return alerts;
        }

        for (ProcessInfo process : processes) {
            AlertLog alert = check(process);
            if (alert != null) {
                alerts.add(alert);
            }
        }

        return alerts;
    }

    public Path getFilePath() {
        return filePath;
    }

    /**
     * Trả về snapshot hiện tại.
     *
     * <p>
     * Chủ yếu phục vụ debug/service khác.
     * </p>
     */
    public List<WhitelistEntry> getSnapshot() {
        return whitelistSnapshot;
    }

    /**
     * Rebuild snapshot sau khi whitelist thay đổi.
     *
     * <p>
     * Snapshot được tạo một lần rồi thay thế atomically.
     * ExecGuard không bao giờ nhìn thấy trạng thái trung gian.
     * </p>
     */
    private void rebuildSnapshot() {
        List<WhitelistEntry> snapshot = entries.stream()
                .map(this::copyEntry)
                .sorted(Comparator.comparing(WhitelistEntry::getProcessName, String.CASE_INSENSITIVE_ORDER))
                .toList();

        whitelistSnapshot = List.copyOf(snapshot);
    }

    public static String basename(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }

        try {
            Path parsed = Path.of(path);
            Path fileName = parsed.getFileName();
            return fileName == null ? "" : fileName.toString();
        } catch (InvalidPathException e) {
            int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
            return slash >= 0 ? path.substring(slash + 1) : path;
        }
    }

    public static boolean matchesName(String expected, String actual) {
        String left = trimToEmpty(expected);
        String right = trimToEmpty(actual);

        if (left.isEmpty() || right.isEmpty()) {
            return false;
        }

        if (left.equalsIgnoreCase(right)) {
            return true;
        }

        /*
         * Linux /proc/<pid>/comm chỉ giữ 15 ký tự.
         */
        return (right.length() == LINUX_COMM_LENGTH && left.length() > LINUX_COMM_LENGTH &&
                left.regionMatches(true, 0, right, 0, LINUX_COMM_LENGTH))
                || (left.length() == LINUX_COMM_LENGTH && right.length() > LINUX_COMM_LENGTH &&
                right.regionMatches(true, 0, left, 0, LINUX_COMM_LENGTH));
    }

    private WhitelistEntry buildEntry(String processName, String expectedSha256) {
        String name = basename(trimToEmpty(processName));

        if (name.isBlank()) {
            throw new IllegalArgumentException("Tên tiến trình không được để trống.");
        }

        String hash = trimToEmpty(expectedSha256).toLowerCase(Locale.ROOT);

        if (!hash.isBlank() && !hash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("SHA-256 phải gồm đúng 64 ký tự hex.");
        }

        WhitelistEntry entry = new WhitelistEntry();
        entry.setProcessName(name);
        entry.setExpectedSha256(hash);

        return entry;
    }

    private WhitelistEntry normaliseEntry(WhitelistEntry input) {
        WhitelistEntry copy = new WhitelistEntry();
        copy.setProcessName(basename(trimToEmpty(input.getProcessName())));
        copy.setExpectedSha256(trimToEmpty(input.getExpectedSha256()).toLowerCase(Locale.ROOT));
        return copy;
    }

    private int indexOfIdentityOrName(WhitelistEntry selected) {
        for (int i = 0; i < entries.size(); i++) {
            WhitelistEntry current = entries.get(i);
            if (current == selected || (
                    sameName(current.getProcessName(), selected.getProcessName()) &&
                            sameHash(current.getExpectedSha256(), selected.getExpectedSha256())
            )) {
                return i;
            }
        }
        return -1;
    }

    private void save() {
        try {
            JsonUtil.writeValue(filePath.toString(), new ArrayList<>(entries));
        } catch (IOException e) {
            throw new IllegalStateException("Không thể ghi whitelist: " + filePath, e);
        }
    }

    private WhitelistEntry copyEntry(WhitelistEntry source) {
        WhitelistEntry copy = new WhitelistEntry();
        copy.setProcessName(source.getProcessName());
        copy.setExpectedSha256(source.getExpectedSha256());
        return copy;
    }

    private static boolean sameName(String left, String right) {
        return trimToEmpty(left).equalsIgnoreCase(trimToEmpty(right));
    }

    private static boolean sameHash(String left, String right) {
        return trimToEmpty(left).equalsIgnoreCase(trimToEmpty(right));
    }

    private static String firstNonBlank(String first, String second) {
        return !trimToEmpty(first).isBlank() ? trimToEmpty(first) : trimToEmpty(second);
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}