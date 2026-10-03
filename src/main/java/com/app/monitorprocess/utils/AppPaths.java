package com.app.monitorprocess.utils;

import java.nio.file.Path;

/**
 * Xác định thư mục Data/ chứa các file cấu hình JSON (whitelist, ngưỡng cảnh báo, risk scoring,
 * thông báo, CSDL nguy hiểm, known hashes...). Dùng thư mục cấu hình chuẩn của Linux
 * (~/.config/monitorProcess/Data) thay vì đường dẫn tương đối "Data/xxx.json", để không phụ
 * thuộc vào thư mục làm việc hiện tại lúc chạy (mvn javafx:run, chạy từ ảnh jlink, hay chạy qua
 * icon/pkexec đều cho cùng 1 kết quả).
 *
 * LƯU Ý: ExecGuard (fanotify) và việc đọc /proc của tiến trình khác đều cần quyền root, nên ứng
 * dụng gần như chắc chắn sẽ phải chạy qua "pkexec" khi đóng gói (giống bản C# trước đó) - lúc đó
 * user.home sẽ trỏ nhầm về /root thay vì home thật của người dùng. Vì vậy ưu tiên đọc
 * SUDO_USER/PKEXEC_UID để tìm home thật trước, y hệt cách đã khắc phục ở
 * GetRealUserHomeDirectory() bên bản C# (tránh lặp lại đúng lỗi đã từng gặp).
 */
public final class AppPaths {

    private AppPaths() {
    }

    public static String dataFile(String fileName) {
        return realUserHome().resolve(".config").resolve("monitorProcess").resolve("Data")
                .resolve(fileName).toString();
    }

    private static Path realUserHome() {
        String sudoUser = System.getenv("SUDO_USER");
        if (sudoUser != null && !sudoUser.isBlank()) {
            Path home = Path.of("/home", sudoUser);
            if (home.toFile().isDirectory()) {
                return home;
            }
        }

        String pkexecUid = System.getenv("PKEXEC_UID");
        if (pkexecUid != null && !pkexecUid.isBlank()) {
            try {
                Process proc = new ProcessBuilder("id", "-nu", pkexecUid).start();
                String username = new String(proc.getInputStream().readAllBytes()).trim();
                proc.waitFor();
                if (!username.isBlank()) {
                    Path home = Path.of("/home", username);
                    if (home.toFile().isDirectory()) {
                        return home;
                    }
                }
            } catch (Exception ignored) {
                // Không tra được username -> rơi xuống fallback bên dưới.
            }
        }

        return Path.of(System.getProperty("user.home"));
    }
}