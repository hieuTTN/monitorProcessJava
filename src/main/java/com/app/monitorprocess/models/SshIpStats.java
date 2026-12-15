package com.app.monitorprocess.models;

import java.time.Instant;
import java.util.List;

/**
 * Thống kê đăng nhập sai SSH của một địa chỉ IP.
 *
 * @param inWindow    số lần sai trong khoảng thời gian cấu hình tính đến hiện tại
 * @param maxInWindow số lần sai nhiều nhất trong bất kỳ khoảng thời gian cấu hình nào
 * @param firstBurst  lần đầu IP này chạm ngưỡng brute-force (null nếu chưa)
 * @param lastBurst   lần gần nhất IP này chạm ngưỡng brute-force (null nếu chưa)
 * @param users       các tài khoản bị thử, nhiều lần nhất xếp trước
 */
public record SshIpStats(String ip, int total, int inWindow, int maxInWindow, Instant first, Instant last,
                         Instant firstBurst, Instant lastBurst, List<String> users, Status status) {

    public enum Status {
        /** Đang chạm ngưỡng ngay lúc này. */
        ACTIVE_ATTACK("Đang tấn công"),
        /** Từng chạm ngưỡng nhưng hiện đã dừng. */
        DETECTED("Đã phát hiện"),
        /** Có đăng nhập sai nhưng chưa chạm ngưỡng. */
        WATCHING("Theo dõi");

        private final String displayName;

        Status(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    /** Danh sách tài khoản rút gọn để hiển thị trong bảng. */
    public String usersLabel() {
        int shown = Math.min(5, users.size());
        String label = String.join(", ", users.subList(0, shown));
        return users.size() > shown ? label + " (+" + (users.size() - shown) + ")" : label;
    }
}