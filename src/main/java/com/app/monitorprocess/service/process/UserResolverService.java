package com.app.monitorprocess.service.process;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Resolve Linux UID -> username.
 *
 * Đọc trực tiếp /etc/passwd để không phụ thuộc
 * vào command bên ngoài.
 */
public final class UserResolverService {

    private final Map<Integer, String> users =
            new HashMap<>();

    private long lastLoaded = 0L;

    /**
     * Cache trong 5 phút.
     */
    private static final long CACHE_MS =
            5 * 60 * 1000L;

    public UserResolverService() {
        reload();
    }

    /**
     * UID -> username.
     */
    public synchronized String resolve(
            int uid
    ) {

        ensureLoaded();

        return users.getOrDefault(
                uid,
                String.valueOf(uid)
        );
    }

    /**
     * Nạp lại /etc/passwd.
     */
    public synchronized void reload() {

        users.clear();

        Path passwd =
                Path.of("/etc/passwd");

        try {

            for (String line :
                    Files.readAllLines(passwd)) {

                if (line.isBlank()
                        || line.startsWith("#")) {
                    continue;
                }

                String[] parts =
                        line.split(":", -1);

                /*
                 * /etc/passwd:
                 *
                 * username
                 * password
                 * UID
                 * GID
                 * GECOS
                 * home
                 * shell
                 */
                if (parts.length < 3) {
                    continue;
                }

                try {

                    String username =
                            parts[0];

                    int uid =
                            Integer.parseInt(
                                    parts[2]
                            );

                    users.put(
                            uid,
                            username
                    );

                } catch (
                        NumberFormatException ignored
                ) {
                    // Bỏ qua dòng không hợp lệ.
                }
            }

            lastLoaded =
                    System.currentTimeMillis();

        } catch (IOException ignored) {

            /*
             * Không đọc được /etc/passwd.
             * resolve() vẫn fallback về UID.
             */
        }
    }

    /**
     * Kiểm tra và reload cache nếu đã hết hạn.
     */
    private void ensureLoaded() {

        if (
                users.isEmpty()
                        || System.currentTimeMillis()
                        - lastLoaded
                        > CACHE_MS
        ) {

            reload();
        }
    }

    /**
     * Trả về toàn bộ UID -> username hiện đang cache.
     */
    public synchronized Map<Integer, String> getAllUsers() {

        ensureLoaded();

        return Map.copyOf(users);
    }
}