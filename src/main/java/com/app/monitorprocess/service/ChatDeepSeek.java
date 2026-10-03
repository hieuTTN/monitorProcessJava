package com.app.monitorprocess.service;

import com.app.monitorprocess.controllers.ProcessRowViewModel;
import com.app.monitorprocess.models.AlertLog;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Gọi DeepSeek API để phân tích tiến trình bất thường. Có 2 chế độ:
 * <p>
 * 1) {@link #analyzeAlertLogs(List)} / {@link #analyzeAlertHistory(List)} -
 *    phân tích dựa trên các CẢNH BÁO ĐÃ GHI NHẬN (AlertLog / lịch sử SQLite).
 * 2) {@link #analyzeRealtimeProcesses(List)} - phân tích TOÀN BỘ tiến trình
 *    đang chạy tại thời điểm gọi (nhiều dữ liệu hơn: CPU/RAM/IO/port/risk...),
 *    không chỉ những cái đã bị hệ thống tự đánh dấu.
 * <p>
 * TỐI ƯU TOKEN: dữ liệu gửi đi KHÔNG dùng JSON (tên field lặp lại ở mỗi dòng
 * rất tốn token), mà dùng bảng dạng văn bản phân cách bằng "|" - chỉ 1 dòng
 * tiêu đề, mỗi bản ghi 1 dòng. Ngoài ra:
 * - Các tiến trình AN TOÀN (risk thấp, không có cảnh báo) được GỘP NHÓM theo
 *   exePath/tên (vd 18 tiến trình kworker -> 1 dòng), giữ chi tiết ĐẦY ĐỦ
 *   cho từng tiến trình NGHI VẤN - không bỏ sót dữ liệu quan trọng.
 * - Các cảnh báo TRÙNG LẶP (cùng tiến trình + loại + mức độ, phát sinh nhiều
 *   lần qua các lần quét) được gộp thành 1 dòng kèm số lần + thời điểm đầu/cuối.
 * - Các trường text dài (message, exePath...) bị cắt bớt để tránh 1 bản ghi
 *   bất thường làm phình cả prompt.
 */
public class ChatDeepSeek {

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final String DEEPSEEK_URL = "https://api.deepseek.com/chat/completions";
    private static final String MODEL = "deepseek-flash";

    /**
     * Không hardcode API key trong service; controller truyền key vào qua constructor.
     */
    private final String apiKey;

    /** Tiến trình có risk score dưới ngưỡng này VÀ không có cảnh báo -> coi là an toàn, được GỘP NHÓM thay vì liệt kê riêng. */
    private static final int SAFE_GROUP_RISK_THRESHOLD = 10;

    /** Chặn trường hợp cực đoan quá nhiều tiến trình/cảnh báo "nghi vấn" cùng lúc - tránh prompt phình quá lớn. */
    private static final int MAX_DETAIL_ROWS = 150;

    private static final DateTimeFormatter TS_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final String SYSTEM_PROMPT = """
            Bạn là một chuyên gia Chẩn đoán An toàn thông tin và Quản trị Hệ thống (System & Security Administrator).
            Hãy phân tích dữ liệu tiến trình/cảnh báo bên dưới để phát hiện các dấu hiệu bất thường hoặc nguy cơ độc hại.
            
            Dữ liệu được truyền dưới dạng BẢNG VĂN BẢN - mỗi dòng là 1 bản ghi, các trường cách nhau bằng dấu "|",
            đúng theo thứ tự cột đã ghi ở dòng tiêu đề ngay trước bảng dữ liệu. Nếu có mục "ĐÃ GỘP NHÓM", đó là các
            tiến trình HỆ THỐNG ĐÃ TỰ ĐÁNH GIÁ LÀ AN TOÀN (risk thấp, không cảnh báo) - không cần phân tích sâu từng
            cái, chỉ nêu nếu thấy số lượng/loại bất thường so với 1 hệ thống Linux thông thường.
            
            ### 1. YÊU CẦU PHÂN TÍCH:
            Hãy kiểm tra các tiêu chí sau và báo cáo kết quả chi tiết:
            1. **Đường dẫn thực thi (Exe Path):** Tiến trình có chạy từ vị trí bất thường không? (Ví dụ: các file hệ thống như `svchost`, `lsass`, `bash` nhưng lại nằm trong `/tmp`, `/var/tmp`, `AppData/Local/Temp`...).
            2. **Quyền hạn (User/Privileges):** Tiến trình có đang chạy dưới quyền `root` / `SYSTEM` một cách không cần thiết không?
            3. **Mức độ tiêu thụ tài nguyên:** CPU / RAM có bị đẩy lên cao đột biến (dấu hiệu đào coin, DDoS, Malware) không?
            4. **Tên tiến trình & Masquerading:** Có hiện tượng giả mạo tên file hệ thống (hoặc sai chính tả nhẹ như `svch0st`, `conhostt`) không?
            5. **Tham số lệnh & Kết nối mạng (nếu có):** Có lệnh mã hóa (Base64), tải file từ xa, hoặc mở socket/kết nối đến IP/port lạ không?
            6. **Tần suất lặp lại (nếu là dữ liệu cảnh báo):** Một cảnh báo lặp lại nhiều lần trong thời gian ngắn có thể là dấu hiệu tiến trình độc hại đang tự khởi động lại (persistence).
            
            ### 2. ĐỊNH DẠNG ĐẦU RA YÊU CẦU:
            Trả về kết quả gồm 3 phần chính:
            
            #### A. Bảng tổng hợp đánh giá
            Tạo bảng gồm các cột: `PID` | `Tên tiến trình` | `Mức độ rủi ro (An toàn / Nghi vấn / Độc hại)` | `Lý do cảnh báo`.
            
            #### B. Phân tích chi tiết từng tiến trình bất thường (nếu có)
            - **Tiến trình [Tên/PID]:**
              - **Mô tả hành vi:** Giải thích vì sao tiến trình này bất thường.
              - **Nguy cơ tiềm ẩn:** (Ví dụ: Reverse Shell, Malware, Privilege Escalation, CryptoMiner...).
            
            #### C. Khuyến nghị xử lý ngay
            - Đưa ra các lệnh cụ thể để kiểm tra thêm hoặc kill tiến trình trên hệ điều hành tương ứng (Linux/Windows).
            - Các bước phòng ngừa hoặc cô lập tiến trình.
            """;

    public ChatDeepSeek(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("DeepSeek API key không được để trống.");
        }
        this.apiKey = apiKey.trim();
    }

    // =====================================================================
    // OPTION 1: PHÂN TÍCH TỪ ALERT LOG
    // =====================================================================

    /** Phân tích dựa trên danh sách AlertLog hiện có (vd các cảnh báo vừa phát sinh ở lần quét gần nhất). */
    public String analyzeAlertLogs(List<AlertLog> alerts) {
        if (alerts == null || alerts.isEmpty()) {
            return "Không có cảnh báo nào để phân tích.";
        }

        List<AlertItem> items = new ArrayList<>();
        for (AlertLog a : alerts) {
            items.add(new AlertItem(
                    a.getTimestamp(),
                    a.getPid(),
                    a.getProcessName(),
                    a.getUserName(),
                    a.getExePath(),
                    a.getType() == null ? "" : a.getType().getDisplayName(),
                    a.getSeverity() == null ? "" : a.getSeverity().getDisplayName(),
                    a.getMessage()
            ));
        }

        return callDeepSeek(buildAlertPrompt(items));
    }

    /** Tiện ích: phân tích trực tiếp từ lịch sử SQLite (AlertHistoryService.findAll/findPage...). */
    public String analyzeAlertHistory(List<AlertHistoryService.AlertHistoryRecord> records) {
        if (records == null || records.isEmpty()) {
            return "Không có lịch sử cảnh báo nào để phân tích.";
        }

        List<AlertItem> items = new ArrayList<>();
        for (AlertHistoryService.AlertHistoryRecord r : records) {
            items.add(new AlertItem(
                    r.timestamp(), r.pid(), r.processName(), r.userName(),
                    r.exePath(), r.alertType(), r.severity(), r.message()
            ));
        }

        return callDeepSeek(buildAlertPrompt(items));
    }

    // =====================================================================
    // OPTION 2: PHÂN TÍCH REALTIME - TOÀN BỘ TIẾN TRÌNH ĐANG CHẠY
    // =====================================================================

    /**
     * Phân tích TOÀN BỘ tiến trình đang chạy tại thời điểm gọi - nhiều dữ liệu
     * hơn phân tích từ AlertLog, vì bao gồm cả những tiến trình CHƯA bị hệ
     * thống tự động gắn cờ (AI có thể phát hiện thêm điều luật lệ chưa bắt được).
     */
    public String analyzeRealtimeProcesses(List<ProcessRowViewModel> processes) {
        if (processes == null || processes.isEmpty()) {
            return "Không có tiến trình nào để phân tích.";
        }

        return callDeepSeek(buildRealtimePrompt(processes));
    }

    // =====================================================================
    // XÂY DỰNG PROMPT - BẢNG VĂN BẢN GỌN, KHÔNG DÙNG JSON
    // =====================================================================

    private String buildAlertPrompt(List<AlertItem> items) {

        // Gộp các cảnh báo TRÙNG (cùng tiến trình + loại + mức độ) thành 1 dòng
        // kèm số lần lặp lại - rất hay gặp vì 1 tiến trình lạ có thể bị cảnh
        // báo lại ở mỗi lần quét cho tới khi bị xử lý.
        Map<String, AlertGroup> grouped = new LinkedHashMap<>();

        for (AlertItem it : items) {
            String key = safe(it.processName) + "\u0001" + safe(it.type) + "\u0001" + safe(it.severity);
            grouped.computeIfAbsent(key, k -> new AlertGroup()).add(it);
        }

        List<AlertGroup> groups = new ArrayList<>(grouped.values());
        // Ưu tiên hiển thị trước: Critical > Warning > Info, rồi tới số lần lặp lại nhiều nhất.
        groups.sort(Comparator
                .comparing(AlertGroup::severityRank)
                .thenComparing(Comparator.comparingInt((AlertGroup g) -> g.count).reversed()));

        boolean truncated = groups.size() > MAX_DETAIL_ROWS;
        List<AlertGroup> shown = truncated ? groups.subList(0, MAX_DETAIL_ROWS) : groups;

        StringBuilder table = new StringBuilder();
        table.append("PID_GanNhat|TienTrinh|User|Loai|MucDo|SoLan|LanDau|LanCuoi|ExePath|NoiDungMauy\n");
        for (AlertGroup g : shown) {
            table.append(g.toRow()).append('\n');
        }
        if (truncated) {
            table.append("... và ").append(groups.size() - MAX_DETAIL_ROWS).append(" nhóm cảnh báo khác (đã lược bớt để tiết kiệm token)\n");
        }

        return """
                === DỮ LIỆU: LỊCH SỬ CẢNH BÁO (đã gộp các lần lặp lại giống nhau) ===
                Tổng số cảnh báo gốc: %d | Số nhóm sau khi gộp: %d
                
                %s
                """.formatted(items.size(), groups.size(), table);
    }

    private String buildRealtimePrompt(List<ProcessRowViewModel> processes) {

        List<ProcessRowViewModel> flagged = new ArrayList<>();
        Map<String, List<ProcessRowViewModel>> safeGroups = new LinkedHashMap<>();

        for (ProcessRowViewModel p : processes) {
            boolean hasAlert = p.getAlert() != null && !p.getAlert().isBlank();
            boolean risky = hasAlert || p.getRiskScore() >= SAFE_GROUP_RISK_THRESHOLD;

            if (risky) {
                flagged.add(p);
            } else {
                safeGroups.computeIfAbsent(groupKey(p), k -> new ArrayList<>()).add(p);
            }
        }

        // Nghi vấn nhất lên đầu - AI đọc thấy cái quan trọng nhất trước, và nếu
        // buộc phải cắt bớt do quá nhiều thì phần bị cắt luôn là cái ít quan trọng hơn.
        flagged.sort(Comparator.comparingInt(ProcessRowViewModel::getRiskScore).reversed());

        boolean truncated = flagged.size() > MAX_DETAIL_ROWS;
        List<ProcessRowViewModel> shownFlagged = truncated ? flagged.subList(0, MAX_DETAIL_ROWS) : flagged;

        StringBuilder detail = new StringBuilder();
        detail.append("PID|Ten|User|TrangThai|CPU%|RAM|Doc/s|Ghi/s|Port|Risk|LyDoRisk|CanhBaoHeThong|ExePath\n");
        for (ProcessRowViewModel p : shownFlagged) {
            detail.append(flaggedRow(p)).append('\n');
        }
        if (truncated) {
            detail.append("... và ").append(flagged.size() - MAX_DETAIL_ROWS).append(" tiến trình nghi vấn khác (đã lược bớt để tiết kiệm token)\n");
        }

        StringBuilder grouped = new StringBuilder();
        grouped.append("Nhom(ExePath hoac Ten goc)|SoLuong|ViDuTen\n");
        for (var e : safeGroups.entrySet()) {
            List<ProcessRowViewModel> g = e.getValue();
            String sampleNames = g.stream()
                    .map(ProcessRowViewModel::getName)
                    .distinct()
                    .limit(3)
                    .reduce((a, b) -> a + ", " + b)
                    .orElse("");
            grouped.append(trim(e.getKey(), 60)).append('|')
                    .append(g.size()).append('|')
                    .append(sampleNames).append('\n');
        }

        int safeCount = processes.size() - flagged.size();

        return """
                === DỮ LIỆU: TOÀN BỘ TIẾN TRÌNH ĐANG CHẠY (thời điểm hiện tại) ===
                Tổng số tiến trình: %d | Cần chú ý: %d | An toàn (đã gộp nhóm): %d trong %d nhóm
                
                --- A. TIẾN TRÌNH CẦN CHÚ Ý (risk cao hoặc đã có cảnh báo hệ thống) ---
                %s
                --- B. TIẾN TRÌNH AN TOÀN - CHỈ GỘP NHÓM (risk thấp, không cảnh báo) ---
                %s
                """.formatted(processes.size(), flagged.size(), safeCount, safeGroups.size(), detail, grouped);
    }

    /** Nhóm các tiến trình AN TOÀN theo exePath (ổn định nhất); nếu không có exePath (thường là kernel thread) thì gộp theo tên đã cắt bỏ hậu tố số/định danh riêng (kworker/0:1 -> kworker). */
    private static String groupKey(ProcessRowViewModel p) {
        String exe = p.getExePath();
        if (exe != null && !exe.isBlank() && !exe.equals("(không xác định)")) {
            return exe;
        }
        String name = p.getName() == null ? "" : p.getName();
        return name.replaceAll("[/:][0-9].*$", "");
    }

    private static String flaggedRow(ProcessRowViewModel p) {
        return String.join("|",
                String.valueOf(p.getPid()),
                trim(p.getName(), 40),
                trim(p.getUser(), 20),
                trim(p.getState(), 15),
                String.format(Locale.ROOT, "%.1f", p.getCpu()),
                trim(p.getRam(), 12),
                trim(p.getIoRead(), 12),
                trim(p.getIoWrite(), 12),
                trim(p.getPorts(), 30),
                String.valueOf(p.getRisk()),
                trim(p.getRiskReason(), 100),
                trim(p.getAlert(), 150),
                trim(p.getExePath(), 100)
        );
    }

    /** 1 bản ghi cảnh báo "đã chuẩn hoá" - dùng chung cho cả AlertLog (live) và AlertHistoryRecord (SQLite). */
    private record AlertItem(LocalDateTime timestamp, int pid, String processName, String userName,
                             String exePath, String type, String severity, String message) {
    }

    /** Gộp nhiều AlertItem trùng (processName+type+severity) thành 1 nhóm. */
    private static final class AlertGroup {
        int count;
        int lastPid;
        String processName = "";
        String userName = "";
        String type = "";
        String severity = "";
        String exePath = "";
        String sampleMessage = "";
        LocalDateTime first;
        LocalDateTime last;

        void add(AlertItem it) {
            count++;
            lastPid = it.pid();
            processName = safe(it.processName());
            userName = safe(it.userName());
            type = safe(it.type());
            severity = safe(it.severity());
            exePath = safe(it.exePath());
            sampleMessage = safe(it.message());
            if (it.timestamp() != null) {
                if (first == null || it.timestamp().isBefore(first)) first = it.timestamp();
                if (last == null || it.timestamp().isAfter(last)) last = it.timestamp();
            }
        }

        int severityRank() {
            return switch (severity) {
                case "Critical" -> 0;
                case "Warning" -> 1;
                default -> 2;
            };
        }

        String toRow() {
            return String.join("|",
                    String.valueOf(lastPid),
                    trim(processName, 40),
                    trim(userName, 20),
                    trim(type, 30),
                    trim(severity, 12),
                    String.valueOf(count),
                    first == null ? "" : first.format(TS_FORMAT),
                    last == null ? "" : last.format(TS_FORMAT),
                    trim(exePath, 100),
                    trim(sampleMessage, 150)
            );
        }
    }

    private static String trim(String s, int max) {
        if (s == null) return "";
        String cleaned = s.replace("|", "/").replace("\n", " ").replace("\r", " ").trim();
        return cleaned.length() > max ? cleaned.substring(0, max - 1) + "…" : cleaned;
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    // =====================================================================
    // GỌI DEEPSEEK API
    // =====================================================================

    private String callDeepSeek(String userPrompt) {

        try {
            Map<String, Object> requestBody = Map.of(
                    "model", MODEL,
                    "temperature", 0.3,
                    "thinking", Map.of("type", "disabled"),
                    "max_tokens", 4096,
                    "messages", List.of(
                            Map.of("role", "system", "content", SYSTEM_PROMPT),
                            Map.of("role", "user", "content", userPrompt)
                    )
            );

            String jsonPayload = objectMapper.writeValueAsString(requestBody);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(DEEPSEEK_URL))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonPayload, StandardCharsets.UTF_8))
                    .timeout(Duration.ofSeconds(60))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            int statusCode = response.statusCode();
            String responseBody = response.body();

            if (statusCode >= 400) {
                String bodyLower = responseBody.toLowerCase(Locale.ROOT);
                if (statusCode == 402 || statusCode == 429
                        || bodyLower.contains("insufficient balance") || bodyLower.contains("insufficient_balance")) {
                    throw new QuotaExceededException(responseBody);
                }
                throw new RuntimeException("HTTP Error " + statusCode + ": " + responseBody);
            }

            @SuppressWarnings("unchecked")
            Map<String, Object> responseMap = objectMapper.readValue(responseBody, Map.class);

            if (responseMap != null && responseMap.containsKey("choices")) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> choices = (List<Map<String, Object>>) responseMap.get("choices");
                if (choices != null && !choices.isEmpty()) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
                    if (message != null && message.containsKey("content")) {
                        return (String) message.get("content");
                    }
                }
            }

            throw new RuntimeException("Cấu trúc phản hồi không hợp lệ");

        } catch (QuotaExceededException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Lỗi khi kết nối DeepSeek API: " + e.getMessage(), e);
        }
    }

    public static final class QuotaExceededException extends RuntimeException {
        QuotaExceededException(String message) {
            super(message);
        }
    }
}