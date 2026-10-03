package com.app.monitorprocess.service;
import com.app.monitorprocess.models.KnownHashEntry;
import com.app.monitorprocess.models.ProcessActionResult;
import com.app.monitorprocess.util.JsonUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Quản lý CSDL baseline SHA-256 dùng cho màn hình Hash Integrity.
 *
 * File JSON được dùng chung với RiskScoringService:
 * ~/.config/monitorProcess/Data/known_hashes.json
 */
public final class HashIntegrityService {

    public enum HashStatus {

        MATCHED("Khớp"),

        CHANGED("Bị thay đổi"),

        MISSING("Không tìm thấy file"),

        UNREADABLE("Không đọc được"),

        UNKNOWN("Chưa kiểm tra");

        private final String label;

        HashStatus(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    private final String databasePath;
    private final HashService hashService;

    private final Map<String, KnownHashEntry> entries =
            new LinkedHashMap<>();

    public HashIntegrityService(
            String databasePath,
            HashService hashService) {

        this.databasePath = databasePath;
        this.hashService = hashService;

        load();
    }

    /**
     * Đọc lại CSDL hash từ JSON.
     */
    public synchronized void load() {

        try {

            List<KnownHashEntry> loaded =
                    JsonUtil.readList(
                            databasePath,
                            KnownHashEntry.class
                    );

            entries.clear();

            for (KnownHashEntry entry : loaded) {

                if (entry == null) {
                    continue;
                }

                if (entry.getExePath() == null ||
                        entry.getExePath().isBlank()) {
                    continue;
                }

                entries.put(
                        entry.getExePath(),
                        entry
                );
            }

        } catch (IOException e) {

            entries.clear();
        }
    }

    /**
     * Lấy toàn bộ baseline hash.
     */
    public synchronized List<KnownHashEntry> getAll() {

        return new ArrayList<>(
                entries.values()
        );
    }

    /**
     * Thêm hoặc cập nhật một file.
     *
     * SHA-256 luôn được tính lại từ file thực tế.
     */
    public synchronized ProcessActionResult addOrUpdate(
            String exePath,
            String description) {

        if (exePath == null ||
                exePath.isBlank()) {

            return ProcessActionResult.fail(
                    "Đường dẫn file không được để trống."
            );
        }

        Path path = Path.of(
                exePath.trim()
        );

        if (!Files.exists(path)) {

            return ProcessActionResult.fail(
                    "File không tồn tại: " + exePath
            );
        }

        if (!Files.isRegularFile(path)) {

            return ProcessActionResult.fail(
                    "Đường dẫn không phải file: " + exePath
            );
        }

        String hash =
                hashService.computeSha256(
                        path.toString()
                );

        if (hash == null) {

            return ProcessActionResult.fail(
                    "Không đọc được file để tính SHA-256: "
                            + exePath
            );
        }

        KnownHashEntry entry =
                new KnownHashEntry();

        entry.setExePath(
                path.toString()
        );

        entry.setSha256(
                hash.toLowerCase(Locale.ROOT)
        );

        entry.setDescription(
                description == null
                        ? ""
                        : description.trim()
        );

        entries.put(
                entry.getExePath(),
                entry
        );

        save();

        return ProcessActionResult.ok(
                "Đã lưu baseline SHA-256 cho "
                        + entry.getExePath()
        );
    }

    /**
     * Cập nhật entry.
     *
     * Nếu người dùng đổi đường dẫn thì xóa entry cũ
     * và tạo entry mới.
     */
    public synchronized ProcessActionResult update(
            String originalPath,
            String exePath,
            String description) {

        if (originalPath != null &&
                !originalPath.equals(exePath)) {

            entries.remove(originalPath);
        }

        return addOrUpdate(
                exePath,
                description
        );
    }

    /**
     * Xóa baseline.
     */
    public synchronized void delete(
            String exePath) {

        if (exePath == null) {
            return;
        }

        entries.remove(exePath);

        save();
    }

    /**
     * Kiểm tra một file so với baseline.
     */
    public HashStatus verify(
            KnownHashEntry entry) {

        if (entry == null ||
                entry.getExePath() == null ||
                entry.getExePath().isBlank()) {

            return HashStatus.MISSING;
        }

        Path path =
                Path.of(entry.getExePath());

        if (!Files.exists(path)) {

            return HashStatus.MISSING;
        }

        if (!Files.isRegularFile(path)) {

            return HashStatus.UNREADABLE;
        }

        String currentHash =
                hashService.computeSha256(
                        entry.getExePath()
                );

        if (currentHash == null) {

            return HashStatus.UNREADABLE;
        }

        if (currentHash.equalsIgnoreCase(
                entry.getSha256())) {

            return HashStatus.MATCHED;
        }

        return HashStatus.CHANGED;
    }

    /**
     * Kiểm tra toàn bộ file trong baseline.
     *
     * Không thay đổi baseline.
     */
    public Map<String, HashStatus> verifyAll() {

        Map<String, HashStatus> result =
                new LinkedHashMap<>();

        for (KnownHashEntry entry : getAll()) {

            result.put(
                    entry.getExePath(),
                    verify(entry)
            );
        }

        return result;
    }

    /**
     * Tính lại SHA-256 hiện tại và ghi đè baseline.
     *
     * Chỉ cập nhật những file hiện còn tồn tại.
     * File đã mất vẫn giữ baseline cũ.
     */
    public synchronized int recalculateAll() {

        int count = 0;

        for (KnownHashEntry entry :
                entries.values()) {

            Path path =
                    Path.of(entry.getExePath());

            if (!Files.isRegularFile(path)) {
                continue;
            }

            String hash =
                    hashService.computeSha256(
                            entry.getExePath()
                    );

            if (hash != null) {

                entry.setSha256(
                        hash.toLowerCase(
                                Locale.ROOT
                        )
                );

                count++;
            }
        }

        save();

        return count;
    }

    /**
     * Ghi CSDL hash xuống JSON.
     */
    private synchronized void save() {

        try {

            JsonUtil.writeValue(
                    databasePath,
                    new ArrayList<>(
                            entries.values()
                    )
            );

        } catch (IOException e) {

            throw new RuntimeException(
                    "Không ghi được CSDL hash: "
                            + databasePath,
                    e
            );
        }
    }
}

