package com.app.monitorprocess.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Slf4j
public class ChatDeepSeek {
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final String DEEPSEEK_URL = "https://api.deepseek.com/chat/completions";
    private static final String MODEL = "deepseek-chat";
    private static final String apiKey = "sk-c8a53c7408af4436805e29ea8cf0af26";

    private static final String SYSTEM_PROMPT = """
    Bạn là một chuyên gia Chẩn đoán An toàn thông tin và Quản trị Hệ thống (System & Security Administrator). 
    Hãy phân tích danh sách tiến trình bên dưới để phát hiện các dấu hiệu bất thường hoặc nguy cơ độc hại.
    
    ### 1. YÊU CẦU PHÂN TÍCH:
    Hãy kiểm tra các tiêu chí sau và báo cáo kết quả chi tiết:
    1. **Đường dẫn thực thi (Exe Path):** Tiến trình có chạy từ vị trí bất thường không? (Ví dụ: các file hệ thống như `svchost`, `lsass`, `bash` nhưng lại nằm trong `/tmp`, `/var/tmp`, `AppData/Local/Temp`...).
    2. **Quyền hạn (User/Privileges):** Tiến trình có đang chạy dưới quyền `root` / `SYSTEM` một cách không cần thiết không?
    3. **Mức độ tiêu thụ tài nguyên:** CPU / RAM có bị đẩy lên cao đột biến (dấu hiệu đào coin, DDoS, Malware) không?
    4. **Tên tiến trình & Masquerading:** Có hiện tượng giả mạo tên file hệ thống (hoặc sai chính tả nhẹ như `svch0st`, `conhostt`) không?
    5. **Tham số lệnh & Kết nối mạng (nếu có):** Có lệnh mã hóa (Base64), tải file từ xa, hoặc mở socket/kết nối đến IP lạ không?
    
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

    public String chat(){
        return "";
    }


    private String callDeepSeek(String text) {
        String userPrompt = "Dưới đây là dữ liệu cần phân tích:\n\n" + text;

        try {
            // 1. Tạo Payload JSON
            Map<String, Object> requestBody = Map.of(
                    "model", MODEL,
                    "temperature", 0.7,
                    "max_tokens", 4096,
                    "messages", List.of(
                            Map.of("role", "system", "content", SYSTEM_PROMPT),
                            Map.of("role", "user", "content", userPrompt)
                    )
            );

            String jsonPayload = objectMapper.writeValueAsString(requestBody);

            // 2. Build HTTP Request
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(DEEPSEEK_URL))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonPayload, StandardCharsets.UTF_8))
                    .timeout(Duration.ofSeconds(60))
                    .build();

            // 3. Gửi Request và nhận Response
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            int statusCode = response.statusCode();
            String responseBody = response.body();

            // 4. Bắt lỗi HTTP Status (Tương đương catch HttpClientErrorException bên Spring)
            if (statusCode >= 400) {
                String bodyLower = responseBody.toLowerCase();
                if (statusCode == 402 || statusCode == 429 ||
                        bodyLower.contains("insufficient balance") || bodyLower.contains("insufficient_balance")) {
                    throw new QuotaExceededException(responseBody);
                }
                throw new RuntimeException("HTTP Error " + statusCode + ": " + responseBody);
            }

            // 5. Parse kết quả trả về
            Map<String, Object> responseMap = objectMapper.readValue(responseBody, Map.class);

            if (responseMap != null && responseMap.containsKey("choices")) {
                List<Map<String, Object>> choices = (List<Map<String, Object>>) responseMap.get("choices");
                if (choices != null && !choices.isEmpty()) {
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


    private static class QuotaExceededException extends RuntimeException {
        QuotaExceededException(String message) { super(message); }
    }

}
