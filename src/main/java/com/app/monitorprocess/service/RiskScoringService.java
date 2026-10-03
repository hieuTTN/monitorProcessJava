package com.app.monitorprocess.service;

import com.app.monitorprocess.models.KnownHashEntry;
import com.app.monitorprocess.models.ProcessActionResult;
import com.app.monitorprocess.models.ProcessInfo;
import com.app.monitorprocess.models.RiskScoreResult;
import com.app.monitorprocess.models.RiskScoringConfig;
import com.app.monitorprocess.util.JsonUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Chấm điểm rủi ro theo các tiêu chí trọng số: Chạy từ /tmp, Không có hash
 * trong DB (hoặc file đã thay đổi), CPU cao, Mở port lạ.
 * Tổng điểm tối đa 100; vượt ngưỡng % cấu hình -> coi là nguy hiểm.
 */
public final class RiskScoringService {

    private final String configPath;
    private final String hashDbPath;
    private final HashService hashService;
    private final PathAnomalyDetectionService pathChecker = new PathAnomalyDetectionService();

    private RiskScoringConfig config = new RiskScoringConfig();
    private Map<String, KnownHashEntry> knownHashes = new LinkedHashMap<>();

    public RiskScoringService(String configPath, String hashDbPath, HashService hashService) {
        this.configPath = configPath;
        this.hashDbPath = hashDbPath;
        this.hashService = hashService;
        loadConfig();
        loadHashDb();
    }

    // ---------- Cấu hình (CRUD) ----------

    public void loadConfig() {
        try {
            RiskScoringConfig loaded = JsonUtil.readValue(configPath, RiskScoringConfig.class);
            config = (loaded != null) ? loaded : new RiskScoringConfig();
        } catch (IOException e) {
            config = new RiskScoringConfig();
        }
    }

    public void saveConfig(RiskScoringConfig newConfig) {
        config = newConfig;
        try {
            JsonUtil.writeValue(configPath, config);
        } catch (IOException e) {
            throw new RuntimeException("Không ghi được file cấu hình chấm điểm rủi ro: " + configPath, e);
        }
    }

    public RiskScoringConfig getConfig() {
        return config;
    }

    // ---------- CSDL hash đáng tin cậy (CRUD) ----------

    public void loadHashDb() {
        try {
            List<KnownHashEntry> entriesList = JsonUtil.readList(hashDbPath, KnownHashEntry.class);
            knownHashes = new LinkedHashMap<>();
            for (KnownHashEntry e : entriesList) {
                knownHashes.put(e.getExePath(), e);
            }
        } catch (IOException e) {
            knownHashes = new LinkedHashMap<>();
        }
    }

    public List<KnownHashEntry> getAllKnownHashes() {
        return new ArrayList<>(knownHashes.values());
    }

    /** Thêm 1 file vào CSDL đáng tin cậy, tự tính hash hiện tại làm baseline. */
    public ProcessActionResult addKnownFile(String exePath, String description) {
        if (!Files.exists(Path.of(exePath))) {
            return ProcessActionResult.fail("File không tồn tại: " + exePath);
        }

        String hash = hashService.computeSha256(exePath);
        if (hash == null) {
            return ProcessActionResult.fail("Không đọc được file để tính hash: " + exePath);
        }

        KnownHashEntry entry = new KnownHashEntry();
        entry.setExePath(exePath);
        entry.setSha256(hash);
        entry.setDescription(description);
        knownHashes.put(exePath, entry);
        saveHashDb();

        return ProcessActionResult.ok("Đã thêm " + exePath + " vào CSDL đáng tin cậy (hash: " + hash.substring(0, 12) + "...)");
    }

    /** Ghi hash thủ công - vd nhập tay hash tham khảo từ nguồn khác, không cần file tồn tại trên máy này. */
    public ProcessActionResult setKnownHash(String exePath, String sha256, String description) {
        if (exePath == null || exePath.isBlank()) {
            return ProcessActionResult.fail("Đường dẫn không được để trống.");
        }

        String normalized = (sha256 == null ? "" : sha256).trim().toLowerCase();
        if (!isValidSha256(normalized)) {
            return ProcessActionResult.fail("Hash SHA-256 không hợp lệ - phải gồm đúng 64 ký tự hex (0-9, a-f).");
        }

        KnownHashEntry entry = new KnownHashEntry();
        entry.setExePath(exePath);
        entry.setSha256(normalized);
        entry.setDescription(description == null ? "" : description);
        knownHashes.put(exePath, entry);
        saveHashDb();

        return ProcessActionResult.ok("Đã lưu hash thủ công cho " + exePath + ".");
    }

    /** Delete khỏi CSDL đáng tin cậy. */
    public void removeKnownFile(String exePath) {
        knownHashes.remove(exePath);
        saveHashDb();
    }

    private void saveHashDb() {
        try {
            JsonUtil.writeValue(hashDbPath, new ArrayList<>(knownHashes.values()));
        } catch (IOException e) {
            throw new RuntimeException("Không ghi được CSDL hash đáng tin cậy: " + hashDbPath, e);
        }
    }

    private static boolean isValidSha256(String hash) {
        if (hash.length() != 64) return false;
        for (int i = 0; i < hash.length(); i++) {
            char c = hash.charAt(i);
            boolean isHex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!isHex) return false;
        }
        return true;
    }

    // ---------- Chấm điểm ----------

    /** listenPorts là danh sách các cổng đang LISTEN mà tiến trình này đang mở. */
    public RiskScoreResult check(ProcessInfo process, double cpuPercent, List<Integer> listenPorts) {
        RiskScoreResult result = new RiskScoreResult();
        result.setReasons(new ArrayList<>());

        if (!config.isEnabled()) {
            result.setScore(0);
            result.setDangerous(false);
            return result;
        }

        int score = 0;

        if (pathChecker.check(process) != null) {
            score += config.getScoreRunningFromTmp();
            result.getReasons().add("Chạy từ thư mục tạm (+" + config.getScoreRunningFromTmp() + ")");
        }

        String exePath = process.getExePath();
        if (config.isEnableHashDatabaseCheck() && exePath != null && !exePath.isEmpty()) {
            KnownHashEntry known = knownHashes.get(exePath);
            if (known != null) {
                String currentHash = hashService.computeSha256(exePath);
                if (currentHash != null && !currentHash.equalsIgnoreCase(known.getSha256())) {
                    score += config.getScoreExecutableChanged();
                    result.getReasons().add("File thực thi đã bị thay đổi so với baseline (+" + config.getScoreExecutableChanged() + ")");
                }
            } else {
                score += config.getScoreHashNotInDatabase();
                result.getReasons().add("Không có hash trong CSDL đáng tin cậy (+" + config.getScoreHashNotInDatabase() + ")");
            }
        }

        if (config.isEnableCpuCheck() && cpuPercent >= config.getCpuThresholdForScoring()) {
            score += config.getScoreHighCpu();
            result.getReasons().add(String.format("CPU %.1f%% vượt %.0f%% (+%d)",
                    cpuPercent, config.getCpuThresholdForScoring(), config.getScoreHighCpu()));
        }

        if (config.isEnablePortCheck() && listenPorts != null) {
            List<Integer> unusual = new ArrayList<>();
            for (int p : listenPorts) {
                if (!config.getTrustedPorts().contains(p) && !unusual.contains(p)) {
                    unusual.add(p);
                }
            }
            if (!unusual.isEmpty()) {
                score += config.getScoreUnusualPort();
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < unusual.size(); i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(unusual.get(i));
                }
                result.getReasons().add("Mở port lạ: " + sb + " (+" + config.getScoreUnusualPort() + ")");
            }
        }

        result.setScore(Math.min(100, score));
        result.setDangerous(result.getScore() > config.getDangerousThresholdPercent());

        return result;
    }
}