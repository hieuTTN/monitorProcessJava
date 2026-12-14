package com.app.monitorprocess.service;

import com.app.monitorprocess.enums.ActionTaken;
import com.app.monitorprocess.enums.AlertSeverity;
import com.app.monitorprocess.enums.AlertType;
import com.app.monitorprocess.models.AlertLog;
import com.app.monitorprocess.models.ProcessInfo;
import com.app.monitorprocess.models.WhitelistApp;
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
 * Quản lý whitelist theo cấp "ứng dụng".
 *
 * <p>Mỗi WhitelistApp có thể chứa nhiều WhitelistEntry. Chỉ khi app được bật
 * (isAccept=true), các entry bên trong mới được dùng bởi ExecGuard.</p>
 *
 * <p>File whitelist.json chỉ lưu WhitelistApp. Đối với hot path của
 * FAN_OPEN_EXEC_PERM, service tạo một snapshot phẳng của các entry thuộc
 * những app đang bật để việc kiểm tra vẫn nhanh và không đọc file trên mỗi
 * EXEC event.</p>
 */
public class WhitelistService {

    private static final String FILE_NAME = "whitelist.json";
    private static final int LINUX_COMM_LENGTH = 15;

    private final Path filePath;
    private final HashService hashService;

    /** Danh sách app dùng cho CRUD/UI. */
    private final List<WhitelistApp> apps = new CopyOnWriteArrayList<>();

    /** Snapshot chỉ gồm entry của các app đang bật. */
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
     * Đọc whitelist theo schema mới.
     * Nếu phát hiện dữ liệu schema cũ (WhitelistEntry[]), dữ liệu cũ được xóa
     * và file được reset về [] đúng theo cơ chế chuyển đổi schema mới.
     */
    public final synchronized void reload() {
        try {
            List<WhitelistApp> loaded = JsonUtil.readList(filePath.toString(), WhitelistApp.class);
            apps.clear();

            if (loaded != null) {
                loaded.stream()
                        .filter(Objects::nonNull)
                        .map(this::normaliseApp)
                        .filter(app -> !app.getAppName().isBlank())
                        .forEach(apps::add);
            }

            // JSON whitelist cũ có processName/expectedSha256 ở root.
            // Jackson sẽ bỏ qua các field này khi đọc sang WhitelistApp,
            // khiến appName rỗng. Khi đó reset file thay vì giữ schema cũ.
            boolean hadContent = Files.exists(filePath) && safeHasJsonContent();
            boolean loadedAppsEmpty = apps.isEmpty();
            if (hadContent && loadedAppsEmpty) {
                save();
            }

            rebuildSnapshot();
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Không thể đọc whitelist: " + filePath, e);
        }
    }

    /** Lấy bản copy của các app để hiển thị trên UI. */
    public synchronized List<WhitelistApp> getApps() {
        return apps.stream()
                .map(this::copyApp)
                .sorted(Comparator.comparing(WhitelistApp::getAppName,
                        String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /** Thêm một app whitelist mới. App mới mặc định được bật nếu không truyền trạng thái. */
    public synchronized void addApp(String appName, List<WhitelistEntry> whitelistEntries) {
        addApp(appName, "", true, whitelistEntries);
    }

    public synchronized void addApp(
            String appName,
            String imageUrl,
            boolean isAccept,
            List<WhitelistEntry> whitelistEntries
    ) {
        WhitelistApp app = buildApp(appName, imageUrl, isAccept, whitelistEntries);

        boolean duplicate = apps.stream()
                .anyMatch(existing -> sameName(existing.getAppName(), app.getAppName()));
        if (duplicate) {
            throw new IllegalArgumentException("Tên phần mềm đã tồn tại trong whitelist.");
        }

        apps.add(app);
        persistAndRebuild();
    }

    /** Cập nhật thông tin một app hiện có. */
    public synchronized void updateApp(
            WhitelistApp selected,
            String appName,
            String imageUrl,
            boolean isAccept,
            List<WhitelistEntry> whitelistEntries
    ) {
        if (selected == null) {
            throw new IllegalArgumentException("Chưa chọn phần mềm cần cập nhật.");
        }

        WhitelistApp replacement = buildApp(appName, imageUrl, isAccept, whitelistEntries);
        boolean duplicate = apps.stream()
                .filter(existing -> !sameApp(existing, selected))
                .anyMatch(existing -> sameName(existing.getAppName(), replacement.getAppName()));
        if (duplicate) {
            throw new IllegalArgumentException("Tên phần mềm đã tồn tại trong whitelist.");
        }

        int index = indexOf(selected);
        if (index < 0) {
            throw new IllegalArgumentException("Phần mềm không còn tồn tại trong whitelist.");
        }

        apps.set(index, replacement);
        persistAndRebuild();
    }

    /** Xóa trọn một app và toàn bộ entries bên trong app đó. */
    public synchronized void removeApp(WhitelistApp selected) {
        if (selected == null) {
            throw new IllegalArgumentException("Chưa chọn phần mềm cần xóa.");
        }

        int index = indexOf(selected);
        if (index < 0) {
            return;
        }

        apps.remove(index);
        persistAndRebuild();
    }

    /** Bật/tắt toàn bộ entry của một app. */
    public synchronized void setAppAccepted(WhitelistApp selected, boolean accepted) {
        if (selected == null) {
            throw new IllegalArgumentException("Chưa chọn phần mềm.");
        }

        int index = indexOf(selected);
        if (index < 0) {
            throw new IllegalArgumentException("Phần mềm không còn tồn tại trong whitelist.");
        }

        WhitelistApp app = apps.get(index);
        app.setIsAccept(accepted);
        persistAndRebuild();
    }

    /**
     * Tạo một app mới từ nhiều ứng viên ExecGuard.
     * Caller chịu trách nhiệm tính hash và dựng WhitelistEntry.
     */
    public synchronized void addMergedApp(String appName, List<WhitelistEntry> whitelistEntries) {
        addApp(appName, "", true, whitelistEntries);
    }

    /**
     * Hot path của ExecGuard.
     * Snapshot chỉ chứa entry từ các app đang bật.
     */
    public boolean isAllowedExecutable(String executablePath, String fallbackProcessName) {
        String basename = basename(executablePath);
        String processName = firstNonBlank(basename, fallbackProcessName);
        if (processName.isBlank()) {
            return false;
        }

        List<WhitelistEntry> snapshot = whitelistSnapshot;
        if (snapshot.isEmpty()) {
            return false;
        }

        String actualHash = null;
        boolean hashComputed = false;

        for (WhitelistEntry entry : snapshot) {
            if (!matchesName(entry.getProcessName(), processName)) {
                continue;
            }

            String expectedHash = trimToEmpty(entry.getExpectedSha256());
            if (expectedHash.isEmpty()) {
                return true;
            }

            if (!hashComputed) {
                actualHash = hashService.computeSha256(executablePath);
                hashComputed = true;
            }

            if (actualHash != null && expectedHash.equalsIgnoreCase(actualHash)) {
                return true;
            }
        }

        return false;
    }

    public boolean isAllowed(ProcessInfo process) {
        return process != null && isAllowedExecutable(process.getExePath(), process.getName());
    }

    public AlertLog check(ProcessInfo process) {
        // Kernel thread không có file thực thi nên không thể whitelist -> bỏ qua,
        // nếu không mỗi kworker/ksoftirqd... sẽ sinh cảnh báo (và bị thử kill) mỗi lần mở app.
        if (process == null || process.isKernelThread() || isAllowed(process)) {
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

    /** Snapshot của các entry thuộc app đang bật, phục vụ debug/service. */
    public List<WhitelistEntry> getSnapshot() {
        return whitelistSnapshot;
    }

    private WhitelistApp buildApp(
            String appName,
            String imageUrl,
            boolean isAccept,
            List<WhitelistEntry> entries
    ) {
        String name = trimToEmpty(appName);
        if (name.isBlank()) {
            throw new IllegalArgumentException("Tên phần mềm không được để trống.");
        }

        WhitelistApp app = new WhitelistApp();
        app.setAppName(name);
        app.setImageUrl(trimToEmpty(imageUrl));
        app.setIsAccept(isAccept);
        app.setWhitelistEntries(normaliseEntries(entries));

        if (app.getWhitelistEntries().isEmpty()) {
            throw new IllegalArgumentException("Phần mềm phải có ít nhất một tiến trình đi kèm.");
        }

        return app;
    }

    private WhitelistApp normaliseApp(WhitelistApp input) {
        WhitelistApp copy = new WhitelistApp();
        copy.setAppName(trimToEmpty(input.getAppName()));
        copy.setImageUrl(trimToEmpty(input.getImageUrl()));
        copy.setIsAccept(Boolean.TRUE.equals(input.getIsAccept()));
        copy.setWhitelistEntries(normaliseEntries(input.getWhitelistEntries()));
        return copy;
    }

    private List<WhitelistEntry> normaliseEntries(List<WhitelistEntry> source) {
        if (source == null) {
            return new ArrayList<>();
        }

        List<WhitelistEntry> result = new ArrayList<>();
        for (WhitelistEntry input : source) {
            if (input == null) {
                continue;
            }

            String name = basename(trimToEmpty(input.getProcessName()));
            if (name.isBlank()) {
                continue;
            }

            String hash = trimToEmpty(input.getExpectedSha256()).toLowerCase(Locale.ROOT);
            if (!hash.isBlank() && !hash.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("SHA-256 không hợp lệ cho tiến trình: " + name);
            }

            boolean duplicate = result.stream().anyMatch(existing ->
                    sameName(existing.getProcessName(), name)
                            && sameHash(existing.getExpectedSha256(), hash));
            if (duplicate) {
                continue;
            }

            WhitelistEntry entry = new WhitelistEntry();
            entry.setProcessName(name);
            entry.setExpectedSha256(hash);
            result.add(entry);
        }

        return result;
    }

    private void persistAndRebuild() {
        save();
        rebuildSnapshot();
    }

    private void rebuildSnapshot() {
        List<WhitelistEntry> snapshot = new ArrayList<>();
        for (WhitelistApp app : apps) {
            if (!Boolean.TRUE.equals(app.getIsAccept())) {
                continue;
            }

            for (WhitelistEntry entry : app.getWhitelistEntries()) {
                snapshot.add(copyEntry(entry));
            }
        }

        snapshot = snapshot.stream()
                .sorted(Comparator.comparing(WhitelistEntry::getProcessName,
                        String.CASE_INSENSITIVE_ORDER))
                .toList();

        whitelistSnapshot = List.copyOf(snapshot);
    }

    private void save() {
        try {
            JsonUtil.writeValue(filePath.toString(), new ArrayList<>(apps));
        } catch (IOException e) {
            throw new IllegalStateException("Không thể ghi whitelist: " + filePath, e);
        }
    }

    private boolean safeHasJsonContent() {
        try {
            return Files.size(filePath) > 2;
        } catch (IOException e) {
            return false;
        }
    }

    private int indexOf(WhitelistApp selected) {
        for (int i = 0; i < apps.size(); i++) {
            if (sameApp(apps.get(i), selected)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean sameApp(WhitelistApp left, WhitelistApp right) {
        return left == right
                || (left != null && right != null
                && sameName(left.getAppName(), right.getAppName()));
    }

    private WhitelistApp copyApp(WhitelistApp source) {
        WhitelistApp copy = new WhitelistApp();
        copy.setAppName(source.getAppName());
        copy.setImageUrl(source.getImageUrl());
        copy.setIsAccept(Boolean.TRUE.equals(source.getIsAccept()));
        copy.setWhitelistEntries(normaliseEntries(source.getWhitelistEntries()));
        return copy;
    }

    private WhitelistEntry copyEntry(WhitelistEntry source) {
        WhitelistEntry copy = new WhitelistEntry();
        copy.setProcessName(source.getProcessName());
        copy.setExpectedSha256(source.getExpectedSha256());
        return copy;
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

        return (right.length() == LINUX_COMM_LENGTH && left.length() > LINUX_COMM_LENGTH
                && left.regionMatches(true, 0, right, 0, LINUX_COMM_LENGTH))
                || (left.length() == LINUX_COMM_LENGTH && right.length() > LINUX_COMM_LENGTH
                && right.regionMatches(true, 0, left, 0, LINUX_COMM_LENGTH));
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