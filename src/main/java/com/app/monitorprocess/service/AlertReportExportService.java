package com.app.monitorprocess.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Export lịch sử cảnh báo ra CSV/PDF.
 *
 * <p>Không phụ thuộc thư viện PDF ngoài để giữ project nhẹ.</p>
 */
public final class AlertReportExportService {

    private static final DateTimeFormatter FILE_TIME =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private static final DateTimeFormatter DISPLAY_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public static Path getActualUserHome() {
        // 1. Kiểm tra nếu chạy qua sudo, ưu tiên đọc biến HOME của user gốc
        String envHome = System.getenv("HOME");
        if (envHome != null && !envHome.equals("/root")) {
            return Path.of(envHome);
        }

        // 2. Nếu HOME bị chuyển thành /root, lấy theo SUDO_USER
        String sudoUser = System.getenv("SUDO_USER");
        if (sudoUser != null && !sudoUser.isBlank()) {
            return Path.of("/home", sudoUser);
        }

        // 3. Chạy bình thường không qua sudo
        return Path.of(System.getProperty("user.home"));
    }

    public Path exportCsv(
            List<AlertHistoryService.AlertHistoryRecord> records,
            Path directory
    ) throws IOException {
        Path dir = getActualUserHome().resolve(Path.of("monitor-process", "report"));
        Files.createDirectories(dir);
        Path file = dir.resolve(
                "lich_su_canh_bao_" + LocalDateTime.now().format(FILE_TIME) + ".csv"
        );

        StringBuilder csv = new StringBuilder();

        // BOM giúp Excel nhận đúng UTF-8.
        csv.append('\uFEFF');
        csv.append("ID,Thời gian,PID,Tiến trình,User,Loại cảnh báo,Mức độ,Hành động,Nội dung,Đường dẫn thực thi\n");

        for (AlertHistoryService.AlertHistoryRecord r : records) {
            appendCsvRow(csv,
                    r.id(),
                    formatTime(r.timestamp()),
                    r.pid(),
                    r.processName(),
                    r.userName(),
                    r.alertType(),
                    r.severity(),
                    r.action(),
                    r.message(),
                    r.exePath());
        }

        Files.writeString(file, csv.toString(), StandardCharsets.UTF_8);
        return file;
    }

    public Path exportPdf(
            List<AlertHistoryService.AlertHistoryRecord> records,
            AlertHistoryService.AlertFilter filter,
            Path file
    ) throws IOException {

        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }



        List<String> lines = new ArrayList<>();
        lines.add("LICH SU CANH BAO");
        lines.add("Thoi gian xuat: " + LocalDateTime.now().format(DISPLAY_TIME));
        lines.add("Bo loc: " + describeFilter(filter));
        lines.add("");

        if (records.isEmpty()) {
            lines.add("Khong co du lieu phu hop voi bo loc.");
        } else {
            lines.add(String.format(Locale.ROOT,
                    "%-5s %-19s %-7s %-22s %-12s %-10s %-9s",
                    "ID", "Thoi gian", "PID", "Tien trinh",
                    "Loai", "Muc do", "Action"));
            lines.add("-".repeat(100));

            for (AlertHistoryService.AlertHistoryRecord r : records) {
                String base = String.format(Locale.ROOT,
                        "%-5d %-19s %-7d %-22s %-12s %-10s %-9s",
                        r.id(),
                        truncate(formatTime(r.timestamp()), 19),
                        r.pid(),
                        truncate(r.processName(), 22),
                        truncate(r.alertType(), 12),
                        truncate(r.severity(), 10),
                        truncate(r.action(), 9));

                lines.add(base);

                if (!safe(r.message()).isBlank()) {
                    lines.add("  Message: " + truncate(r.message(), 105));
                }

                if (!safe(r.exePath()).isBlank()) {
                    lines.add("  Exe: " + truncate(r.exePath(), 105));
                }
            }
        }

        writePdf(file, paginate(lines, 36));
        return file;
    }

    private static void appendCsvRow(StringBuilder out, Object... values) {
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(csv(values[i]));
        }
        out.append('\n');
    }

    private static String csv(Object value) {
        String s = value == null ? "" : String.valueOf(value);
        return (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r"))
                ? "\"" + s.replace("\"", "\"\"") + "\""
                : s;
    }

    private static String describeFilter(AlertHistoryService.AlertFilter filter) {
        if (filter == null) {
            return "Tat ca";
        }

        List<String> parts = new ArrayList<>();

        if (!filter.search().isBlank()) {
            parts.add("search=" + filter.search());
        }
        if (filter.severity() != null) {
            parts.add("severity=" + filter.severity());
        }
        if (filter.alertType() != null) {
            parts.add("type=" + filter.alertType());
        }
        if (filter.from() != null) {
            parts.add("from=" + filter.from());
        }
        if (filter.to() != null) {
            parts.add("to=" + filter.to());
        }

        return parts.isEmpty() ? "Tat ca" : String.join("; ", parts);
    }

    private static List<List<String>> paginate(List<String> lines, int linesPerPage) {
        List<List<String>> pages = new ArrayList<>();

        if (lines.isEmpty()) {
            pages.add(List.of(""));
            return pages;
        }

        for (int i = 0; i < lines.size(); i += linesPerPage) {
            pages.add(new ArrayList<>(
                    lines.subList(i, Math.min(i + linesPerPage, lines.size()))
            ));
        }

        return pages;
    }

    private static void writePdf(Path path, List<List<String>> pages) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<Integer> offsets = new ArrayList<>();
        offsets.add(0);

        write(out, "%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n");

        int pageCount = Math.max(1, pages.size());
        int fontObj = 3;
        int firstPageObj = 4;
        int objectCount = firstPageObj + pageCount * 2 - 1;

        writeObj(out, 1, "<< /Type /Catalog /Pages 2 0 R >>", offsets);

        StringBuilder kids = new StringBuilder("[");
        for (int i = 0; i < pageCount; i++) {
            kids.append(firstPageObj + i * 2).append(" 0 R ");
        }
        kids.append("]");

        writeObj(out, 2,
                "<< /Type /Pages /Kids " + kids + " /Count " + pageCount + " >>",
                offsets);

        writeObj(out, fontObj,
                "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
                offsets);

        for (int i = 0; i < pageCount; i++) {
            int pageObj = firstPageObj + i * 2;
            int contentObj = pageObj + 1;

            writeObj(out, pageObj,
                    "<< /Type /Page /Parent 2 0 R " +
                            "/MediaBox [0 0 842 595] " +
                            "/Resources << /Font << /F1 3 0 R >> >> " +
                            "/Contents " + contentObj + " 0 R >>",
                    offsets);

            byte[] content = pageStream(pages.get(i))
                    .getBytes(StandardCharsets.ISO_8859_1);

            offsets.add(out.size());
            write(out, contentObj + " 0 obj\n" +
                    "<< /Length " + content.length + " >>\nstream\n");
            out.write(content);
            write(out, "\nendstream\nendobj\n");
        }

        int xref = out.size();
        write(out, "xref\n0 " + (objectCount + 1) + "\n");
        write(out, "0000000000 65535 f \n");

        for (int i = 1; i <= objectCount; i++) {
            write(out, String.format(Locale.ROOT,
                    "%010d 00000 n \n", offsets.get(i)));
        }

        write(out,
                "trailer\n<< /Size " + (objectCount + 1) +
                        " /Root 1 0 R >>\n" +
                        "startxref\n" + xref + "\n%%EOF\n");

        Files.write(path, out.toByteArray());
    }

    private static String pageStream(List<String> lines) {
        StringBuilder stream = new StringBuilder(
                "BT\n/F1 8 Tf\n36 560 Td\n");

        for (String line : lines) {
            stream.append('(')
                    .append(pdfAscii(line))
                    .append(") Tj\n0 -14 Td\n");
        }

        return stream.append("ET\n").toString();
    }

    private static String pdfAscii(String value) {
        String s = Normalizer.normalize(
                        safe(value),
                        Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replaceAll("[^\\x20-\\x7E]", "?");

        return s.replace("\\", "\\\\")
                .replace("(", "\\(")
                .replace(")", "\\)");
    }

    private static void writeObj(
            ByteArrayOutputStream out,
            int no,
            String body,
            List<Integer> offsets
    ) throws IOException {
        offsets.add(out.size());
        write(out, no + " 0 obj\n" + body + "\nendobj\n");
    }

    private static void write(ByteArrayOutputStream out, String value)
            throws IOException {
        out.write(value.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static String formatTime(java.time.LocalDateTime time) {
        return time == null ? "" : time.format(DISPLAY_TIME);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String truncate(String value, int max) {
        String s = safe(value).replace('\n', ' ').replace('\r', ' ');
        if (s.length() <= max) {
            return s;
        }
        return s.substring(0, Math.max(0, max - 3)) + "...";
    }
}
