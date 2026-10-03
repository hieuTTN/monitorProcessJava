package com.app.monitorprocess.util;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Cấu hình dùng chung khi đọc/ghi file JSON (whitelist, ngưỡng cảnh báo, cấu
 * hình thông báo, CSDL nguy hiểm...) - thay cho System.Text.Json ở bản C#.
 *
 * Để tương thích ngược với các file JSON đã có sẵn từ bản C#:
 *  - Không phân biệt hoa/thường tên field.
 *  - Enum đọc/ghi theo toString() (vd AlertSeverity.CRITICAL <-> "Critical"),
 *    khớp với JsonStringEnumConverter cũ - KHÔNG dùng tên hằng số Java.
 *  - LocalDateTime/OffsetDateTime ghi dạng chuỗi ISO-8601, không ghi mảng số.
 */
public final class JsonUtil {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .configure(MapperFeature.ACCEPT_CASE_INSENSITIVE_PROPERTIES, true)
            .configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false)
            .configure(SerializationFeature.WRITE_ENUMS_USING_TO_STRING, true)
            .configure(DeserializationFeature.READ_ENUMS_USING_TO_STRING, true);

    private JsonUtil() {
    }

    /** Đọc 1 object từ file JSON; trả về null nếu file chưa tồn tại. */
    public static <T> T readValue(String path, Class<T> type) throws IOException {
        File file = new File(path);
        if (!file.exists()) return null;
        return MAPPER.readValue(file, type);
    }

    /** Đọc 1 danh sách từ file JSON; trả về danh sách rỗng nếu file chưa tồn tại. */
    public static <T> List<T> readList(String path, Class<T> elementType) throws IOException {
        File file = new File(path);
        if (!file.exists()) return new ArrayList<>();
        var type = MAPPER.getTypeFactory().constructCollectionType(List.class, elementType);
        return MAPPER.readValue(file, type);
    }

    /** Ghi 1 object ra file JSON, định dạng đẹp, tự tạo thư mục cha nếu chưa có. */
    public static void writeValue(String path, Object value) throws IOException {
        Path p = Path.of(path);
        if (p.getParent() != null) Files.createDirectories(p.getParent());
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File(path), value);
    }
}