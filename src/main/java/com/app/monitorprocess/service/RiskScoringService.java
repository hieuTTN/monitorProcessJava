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

    // volatile: các controller (Settings, Hash Integrity) ghi file từ thread khác với thread quét tiến trình.
    private volatile RiskScoringConfig config = new RiskScoringConfig();
    private volatile Map<String, KnownHashEntry> knownHashes = new LinkedHashMap<>();

    /**
     * Dấu vân tay (mtime + size) của file lần cuối đã đọc. Nhiều service/controller cùng ghi
     * known_hashes.json và risk_scoring_config.json qua các instance riêng, nên instance dùng để
     * chấm điểm phải tự phát hiện file đã đổi và nạp lại, thay vì giữ cache từ lúc khởi động.
     */
    private volatile String configStamp = "";
    private volatile String hashDbStamp = "";

    public RiskScoringService(String configPath, String hashDbPath, HashService hashService) {
        this.configPath = configPath;
        this.hashDbPath = hashDbPath;
        this.hashService = hashService;
        loadConfig();
        loadHashDb();
    }

    // ---------- Cấu hình (CRUD) ----------

    public synchronized void loadConfig() {
        configStamp = stampOf(configPath);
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
            configStamp = stampOf(configPath);
        } catch (IOException e) {
            throw new RuntimeException("Không ghi được file cấu hình chấm điểm rủi ro: " + configPath, e);
        }
    }

    public RiskScoringConfig getConfig() {
        reloadIfChanged();
        return config;
    }

    // ---------- CSDL hash đáng tin cậy (CRUD) ----------

    public synchronized void loadHashDb() {
        hashDbStamp = stampOf(hashDbPath);
        Map<String, KnownHashEntry> loadedMap = new LinkedHashMap<>();
        try {
            List<KnownHashEntry> entriesList = JsonUtil.readList(hashDbPath, KnownHashEntry.class);
            for (KnownHashEntry e : entriesList) {
                if (e != null && e.getExePath() != null) {
                    loadedMap.put(e.getExePath(), e);
                }
            }
        } catch (IOException e) {
            // File chưa có hoặc hỏng -> coi như CSDL rỗng.
        }
        knownHashes = loadedMap;
    }

    /** Nạp lại cấu hình / CSDL hash nếu file trên đĩa đã bị instance khác sửa. */
    private synchronized void reloadIfChanged() {
        if (!stampOf(configPath).equals(configStamp)) {
            loadConfig();
        }
        if (!stampOf(hashDbPath).equals(hashDbStamp)) {
            loadHashDb();
        }
    }

    private static String stampOf(String path) {
        try {
            Path p = Path.of(path);
            return Files.getLastModifiedTime(p).toMillis() + ":" + Files.size(p);
        } catch (IOException | RuntimeException e) {
            return "missing";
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
            hashDbStamp = stampOf(hashDbPath);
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
        reloadIfChanged();
        RiskScoringConfig config = this.config;
        Map<String, KnownHashEntry> knownHashes = this.knownHashes;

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