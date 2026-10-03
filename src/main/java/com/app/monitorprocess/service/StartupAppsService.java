package com.app.monitorprocess.service;

import com.app.monitorprocess.enums.StartupSource;
import com.app.monitorprocess.models.StartupItem;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Thu thập và bật/tắt các mục tự khởi động trên Ubuntu.
 *
 * Nguồn dữ liệu:
 *
 * 1. /etc/xdg/autostart/*.desktop
 *    -> Autostart toàn hệ thống
 *
 * 2. ~/.config/autostart/*.desktop
 *    -> Autostart của user hiện tại
 *
 * 3. systemd enabled services
 *    -> Dịch vụ tự chạy khi Ubuntu boot
 */
public class StartupAppsService {

    private static final Path SYSTEM_AUTOSTART =
            Path.of("/etc/xdg/autostart");

    /**
     * Lấy toàn bộ danh sách startup.
     */
    public List<StartupItem> getStartupItems() {

        List<StartupItem> items = new ArrayList<>();

        // Autostart toàn hệ thống
        items.addAll(
                scanDesktopAutostartDir(
                        SYSTEM_AUTOSTART,
                        StartupSource.DESKTOP_AUTOSTART_SYSTEM
                )
        );

        // Autostart của user hiện tại
        Path userDir = getUserAutostartDir();

        if (userDir != null) {
            items.addAll(
                    scanDesktopAutostartDir(
                            userDir,
                            StartupSource.DESKTOP_AUTOSTART_USER
                    )
            );
        }

        // Systemd services
        items.addAll(getEnabledSystemdServices());

        return items.stream()
                .sorted(
                        Comparator
                                .comparingInt(
                                        (StartupItem item)
                                                -> sourceOrder(item.getSource())
                                )
                                .thenComparing(
                                        StartupItem::getName,
                                        String.CASE_INSENSITIVE_ORDER
                                )
                )
                .toList();
    }

    /**
     * Bật/tắt một startup item.
     *
     * Không stop service đang chạy.
     * Chỉ thay đổi việc tự khởi động ở lần login/boot tiếp theo.
     */
    public ToggleResult toggleEnabled(
            StartupItem item,
            boolean enable
    ) {

        if (item == null) {
            return new ToggleResult(
                    false,
                    "Không có mục khởi động được chọn."
            );
        }

        return switch (item.getSource()) {

            case DESKTOP_AUTOSTART_USER ->
                    setUserDesktopEntryEnabled(
                            item.getFilePath(),
                            enable
                    );

            case DESKTOP_AUTOSTART_SYSTEM ->
                    setSystemDesktopEntryOverride(
                            item,
                            enable
                    );

            case SYSTEMD_SERVICE ->
                    setSystemdServiceEnabled(
                            item.getName(),
                            enable
                    );
        };
    }

    /**
     * Xác định thư mục autostart của user thật.
     *
     * Nếu ứng dụng chạy bằng sudo:
     *
     * SUDO_USER = user thật
     * HOME      = /root
     *
     * Vì vậy không được lấy HOME trong trường hợp này.
     */
    public Path getUserAutostartDir() {

        String sudoUser = System.getenv("SUDO_USER");

        if (sudoUser != null
                && !sudoUser.isBlank()
                && !sudoUser.equals("root")) {

            Path home = getHomeFromPasswd(sudoUser);

            if (home != null) {
                return home.resolve(".config/autostart");
            }

            return Path.of(
                    "/home",
                    sudoUser,
                    ".config/autostart"
            );
        }

        String home = System.getenv("HOME");

        if (home == null || home.isBlank()) {
            return null;
        }

        return Path.of(
                home,
                ".config/autostart"
        );
    }

    /**
     * Lấy HOME thật của user từ /etc/passwd.
     */
    private Path getHomeFromPasswd(String username) {

        Path passwd = Path.of("/etc/passwd");

        if (!Files.isReadable(passwd)) {
            return null;
        }

        try (Stream<String> lines =
                     Files.lines(passwd, StandardCharsets.UTF_8)) {

            return lines
                    .map(line -> line.split(":", -1))
                    .filter(parts ->
                            parts.length >= 6
                                    && parts[0].equals(username)
                    )
                    .map(parts -> Path.of(parts[5]))
                    .findFirst()
                    .orElse(null);

        } catch (IOException ignored) {
            return null;
        }
    }

    /**
     * Đọc tất cả file .desktop trong một thư mục.
     */
    private List<StartupItem> scanDesktopAutostartDir(
            Path dir,
            StartupSource source
    ) {

        List<StartupItem> result = new ArrayList<>();

        if (!Files.isDirectory(dir)) {
            return result;
        }

        try (Stream<Path> files = Files.list(dir)) {

            files
                    .filter(Files::isRegularFile)
                    .filter(path ->
                            path.getFileName()
                                    .toString()
                                    .endsWith(".desktop")
                    )
                    .sorted()
                    .forEach(file -> {

                        try {

                            StartupItem item =
                                    parseDesktopFile(file, source);

                            if (item != null) {
                                result.add(item);
                            }

                        } catch (Exception ignored) {
                            // File lỗi không làm hỏng toàn bộ danh sách.
                        }
                    });

        } catch (IOException ignored) {
        }

        return result;
    }

    /**
     * Parse file .desktop.
     */
    private StartupItem parseDesktopFile(
            Path file,
            StartupSource source
    ) throws IOException {

        String name =
                stripExtension(
                        file.getFileName().toString()
                );

        String exec = "";
        String comment = "";

        boolean hidden = false;
        boolean autostartEnabled = true;

        boolean inDesktopEntry = false;

        for (String raw :
                Files.readAllLines(
                        file,
                        StandardCharsets.UTF_8
                )) {

            String line = raw.trim();

            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }

            // Section
            if (line.startsWith("[")) {

                inDesktopEntry =
                        line.equalsIgnoreCase(
                                "[Desktop Entry]"
                        );

                continue;
            }

            if (!inDesktopEntry) {
                continue;
            }

            int index = line.indexOf('=');

            if (index <= 0) {
                continue;
            }

            String key =
                    line.substring(0, index).trim();

            String value =
                    line.substring(index + 1).trim();

            switch (key) {

                case "Name" ->
                        name = value;

                case "Exec" ->
                        exec = value;

                case "Comment" ->
                        comment = value;

                case "Hidden" ->
                        hidden =
                                value.equalsIgnoreCase("true");

                case "X-GNOME-Autostart-enabled" ->
                        autostartEnabled =
                                !value.equalsIgnoreCase("false");

                default -> {
                }
            }
        }

        /*
         * Nếu đây là autostart hệ thống:
         *
         * /etc/xdg/autostart/foo.desktop
         *
         * nhưng user có:
         *
         * ~/.config/autostart/foo.desktop
         *
         * với Hidden=true
         *
         * thì user đã tắt mục hệ thống này.
         */
        if (source ==
                StartupSource.DESKTOP_AUTOSTART_SYSTEM) {

            Path userDir =
                    getUserAutostartDir();

            if (userDir != null) {

                Path override =
                        userDir.resolve(
                                file.getFileName().toString()
                        );

                if (Files.isRegularFile(override)) {

                    DesktopEntry overrideEntry =
                            readDesktopEntry(override);

                    if (overrideEntry.hidden()) {
                        hidden = true;
                    }
                }
            }
        }

        StartupItem item = new StartupItem();

        item.setName(name);
        item.setCommand(exec);
        item.setDescription(comment);
        item.setSource(source);

        item.setEnabled(
                !hidden && autostartEnabled
        );

        item.setFilePath(
                file.toString()
        );

        return item;
    }

    /**
     * Đọc thông tin Hidden của file override.
     */
    private DesktopEntry readDesktopEntry(Path file) {

        boolean hidden = false;
        boolean autostartEnabled = true;

        try {

            boolean inDesktopEntry = false;

            for (String raw :
                    Files.readAllLines(
                            file,
                            StandardCharsets.UTF_8
                    )) {

                String line = raw.trim();

                if (line.startsWith("[")) {

                    inDesktopEntry =
                            line.equalsIgnoreCase(
                                    "[Desktop Entry]"
                            );

                    continue;
                }

                if (!inDesktopEntry) {
                    continue;
                }

                int index = line.indexOf('=');

                if (index <= 0) {
                    continue;
                }

                String key =
                        line.substring(0, index).trim();

                String value =
                        line.substring(index + 1).trim();

                if (key.equalsIgnoreCase("Hidden")) {

                    hidden =
                            value.equalsIgnoreCase("true");
                }

                if (key.equalsIgnoreCase(
                        "X-GNOME-Autostart-enabled")) {

                    autostartEnabled =
                            !value.equalsIgnoreCase("false");
                }
            }

        } catch (IOException ignored) {
        }

        return new DesktopEntry(
                hidden,
                autostartEnabled
        );
    }

    /**
     * Bật/tắt file .desktop của user.
     */
    private ToggleResult setUserDesktopEntryEnabled(
            String filePath,
            boolean enable
    ) {

        try {

            Path file = Path.of(filePath);

            if (!Files.isRegularFile(file)) {

                return new ToggleResult(
                        false,
                        "Không tìm thấy file: "
                                + filePath
                );
            }

            List<String> lines =
                    Files.readAllLines(
                            file,
                            StandardCharsets.UTF_8
                    );

            boolean inDesktopEntry = false;

            int sectionIndex = -1;
            int hiddenIndex = -1;
            int enabledIndex = -1;

            for (int i = 0; i < lines.size(); i++) {

                String trimmed =
                        lines.get(i).trim();

                if (trimmed.startsWith("[")) {

                    inDesktopEntry =
                            trimmed.equalsIgnoreCase(
                                    "[Desktop Entry]"
                            );

                    if (inDesktopEntry) {
                        sectionIndex = i;
                    }

                    continue;
                }

                if (!inDesktopEntry) {
                    continue;
                }

                String lower =
                        trimmed.toLowerCase();

                if (lower.startsWith("hidden=")) {
                    hiddenIndex = i;
                }

                if (lower.startsWith(
                        "x-gnome-autostart-enabled=")) {

                    enabledIndex = i;
                }
            }

            if (sectionIndex < 0) {

                return new ToggleResult(
                        false,
                        "File .desktop không có "
                                + "[Desktop Entry]."
                );
            }

            /*
             * Hidden
             */
            String hiddenValue =
                    "Hidden=" + (!enable);

            if (hiddenIndex >= 0) {

                lines.set(
                        hiddenIndex,
                        hiddenValue
                );

            } else {

                lines.add(
                        sectionIndex + 1,
                        hiddenValue
                );
            }

            /*
             * X-GNOME-Autostart-enabled
             */
            enabledIndex = -1;
            inDesktopEntry = false;

            for (int i = 0; i < lines.size(); i++) {

                String trimmed =
                        lines.get(i).trim();

                if (trimmed.startsWith("[")) {

                    inDesktopEntry =
                            trimmed.equalsIgnoreCase(
                                    "[Desktop Entry]"
                            );

                    continue;
                }

                if (inDesktopEntry
                        && trimmed
                        .toLowerCase()
                        .startsWith(
                                "x-gnome-autostart-enabled="
                        )) {

                    enabledIndex = i;
                    break;
                }
            }

            String enabledValue =
                    "X-GNOME-Autostart-enabled="
                            + enable;

            if (enabledIndex >= 0) {

                lines.set(
                        enabledIndex,
                        enabledValue
                );

            } else {

                lines.add(
                        sectionIndex + 1,
                        enabledValue
                );
            }

            Files.write(
                    file,
                    lines,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE
            );

            return new ToggleResult(
                    true,
                    "Đã "
                            + (enable ? "BẬT" : "TẮT")
                            + " '"
                            + file.getFileName()
                            + "'."
            );

        } catch (Exception e) {

            return new ToggleResult(
                    false,
                    "Không thể sửa file autostart: "
                            + e.getMessage()
            );
        }
    }

    /**
     * Tắt/bật autostart hệ thống.
     *
     * KHÔNG sửa /etc/xdg/autostart.
     *
     * Thay vào đó:
     *
     * ~/.config/autostart/foo.desktop
     *
     * [Desktop Entry]
     * Hidden=true
     */
    private ToggleResult setSystemDesktopEntryOverride(
            StartupItem item,
            boolean enable
    ) {

        try {

            Path userDir =
                    getUserAutostartDir();

            if (userDir == null) {

                return new ToggleResult(
                        false,
                        "Không xác định được "
                                + "thư mục autostart."
                );
            }

            Path source =
                    Path.of(item.getFilePath());

            Path override =
                    userDir.resolve(
                            source.getFileName().toString()
                    );

            /*
             * Bật lại:
             * xóa override -> quay lại dùng file hệ thống.
             */
            if (enable) {

                if (Files.exists(override)) {
                    Files.delete(override);
                }

                return new ToggleResult(
                        true,
                        "Đã BẬT lại '"
                                + item.getName()
                                + "' cho user hiện tại."
                );
            }

            /*
             * Tắt:
             * tạo override Hidden=true.
             */
            Files.createDirectories(userDir);

            Files.writeString(
                    override,
                    "[Desktop Entry]\nHidden=true\n",
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE
            );

            return new ToggleResult(
                    true,
                    "Đã TẮT '"
                            + item.getName()
                            + "' chỉ cho user hiện tại."
            );

        } catch (Exception e) {

            return new ToggleResult(
                    false,
                    "Không thể tạo file override: "
                            + e.getMessage()
            );
        }
    }

    /**
     * Bật/tắt systemd service.
     */
    private ToggleResult setSystemdServiceEnabled(
            String serviceName,
            boolean enable
    ) {

        if (serviceName == null
                || serviceName.isBlank()) {

            return new ToggleResult(
                    false,
                    "Tên systemd service không hợp lệ."
            );
        }

        /*
         * Dùng ProcessBuilder dạng List.
         * Không chạy qua shell -> tránh shell injection.
         */
        List<String> command =
                List.of(
                        "systemctl",
                        enable ? "enable" : "disable",
                        serviceName
                );

        try {

            Process process =
                    new ProcessBuilder(command)
                            .redirectErrorStream(true)
                            .start();

            String output =
                    new String(
                            process.getInputStream()
                                    .readAllBytes(),
                            StandardCharsets.UTF_8
                    ).trim();

            boolean finished =
                    process.waitFor(
                            5,
                            java.util.concurrent.TimeUnit.SECONDS
                    );

            if (!finished) {

                process.destroyForcibly();

                return new ToggleResult(
                        false,
                        "systemctl chạy quá thời gian."
                );
            }

            if (process.exitValue() == 0) {

                return new ToggleResult(
                        true,
                        "Đã "
                                + (enable ? "BẬT" : "TẮT")
                                + " tự khởi động cho '"
                                + serviceName
                                + "'.\n"
                                + "Có hiệu lực từ lần boot "
                                + "tiếp theo; service hiện tại "
                                + "không bị dừng."
                );
            }

            return new ToggleResult(
                    false,
                    "systemctl báo lỗi (mã "
                            + process.exitValue()
                            + "): "
                            + output
                            + "\nCó thể cần chạy ứng dụng "
                            + "bằng quyền root/sudo."
            );

        } catch (Exception e) {

            return new ToggleResult(
                    false,
                    "Lỗi khi chạy systemctl: "
                            + e.getMessage()
            );
        }
    }

    /**
     * Lấy systemd service đang ENABLE.
     */
    private List<StartupItem> getEnabledSystemdServices() {

        List<StartupItem> result =
                new ArrayList<>();

        List<String> command =
                List.of(
                        "systemctl",
                        "list-unit-files",
                        "--type=service",
                        "--state=enabled",
                        "--no-legend",
                        "--no-pager"
                );

        try {

            Process process =
                    new ProcessBuilder(command)
                            .redirectErrorStream(true)
                            .start();

            String output =
                    new String(
                            process.getInputStream()
                                    .readAllBytes(),
                            StandardCharsets.UTF_8
                    );

            process.waitFor(
                    3,
                    java.util.concurrent.TimeUnit.SECONDS
            );

            for (String raw :
                    output.split("\\R")) {

                String line = raw.trim();

                if (line.isEmpty()) {
                    continue;
                }

                String[] parts =
                        line.split("\\s+");

                if (parts.length == 0
                        || !parts[0]
                        .endsWith(".service")) {

                    continue;
                }

                StartupItem item =
                        new StartupItem();

                item.setName(parts[0]);

                item.setCommand(
                        "systemctl start "
                                + parts[0]
                );

                item.setDescription(
                        "Dịch vụ systemd - tự chạy "
                                + "khi máy khởi động, "
                                + "không cần đăng nhập"
                );

                item.setSource(
                        StartupSource.SYSTEMD_SERVICE
                );

                item.setEnabled(true);
                item.setFilePath("");

                result.add(item);
            }

        } catch (Exception ignored) {
            // Không có systemd/systemctl.
        }

        return result;
    }

    private int sourceOrder(
            StartupSource source
    ) {

        return switch (source) {

            case DESKTOP_AUTOSTART_SYSTEM -> 0;

            case DESKTOP_AUTOSTART_USER -> 1;

            case SYSTEMD_SERVICE -> 2;
        };
    }

    private String stripExtension(
            String fileName
    ) {

        if (fileName.endsWith(".desktop")) {

            return fileName.substring(
                    0,
                    fileName.length()
                            - ".desktop".length()
            );
        }

        return fileName;
    }

    private record DesktopEntry(
            boolean hidden,
            boolean autostartEnabled
    ) {
    }

    public record ToggleResult(
            boolean success,
            String message
    ) {
    }
}