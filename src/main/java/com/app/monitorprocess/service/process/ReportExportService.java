package com.app.monitorprocess.service.process;


import com.app.monitorprocess.controllers.ProcessRowViewModel;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class ReportExportService {

    public record ExportedCsv(Path valid, Path violations) {}

    public ExportedCsv exportCsv(
            List<ProcessRowViewModel> rows,
            Path dir
    ) throws IOException {

        Files.createDirectories(dir);

        String ts = LocalDateTime.now()
                .format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));

        Path valid = dir.resolve(
                "tien_trinh_hop_le_" + ts + ".csv"
        );

        Path bad = dir.resolve(
                "tien_trinh_vi_pham_" + ts + ".csv"
        );

        writeCsv(
                valid,
                rows.stream()
                        .filter(r -> !r.isSuspicious())
                        .toList(),
                false
        );

        writeCsv(
                bad,
                rows.stream()
                        .filter(ProcessRowViewModel::isSuspicious)
                        .toList(),
                true
        );

        return new ExportedCsv(valid, bad);
    }

    private void writeCsv(
            Path path,
            List<ProcessRowViewModel> rows,
            boolean alerts
    ) throws IOException {

        StringBuilder b = new StringBuilder(
                "PID,Ten tien trinh,User,Trang thai," +
                        "Duong dan thuc thi,CPU (%),RAM,Doc/s,Ghi/s,Rui ro"
        );

        if (alerts) {
            b.append(",Canh bao");
        }

        b.append('\n');

        for (ProcessRowViewModel r : rows) {

            b.append(csv(r.getPid()))
                    .append(',')
                    .append(csv(r.getName()))
                    .append(',')
                    .append(csv(r.getUser()))
                    .append(',')
                    .append(csv(r.getState()))
                    .append(',')
                    .append(csv(r.getExePath()))
                    .append(',')
                    .append(
                            String.format(
                                    Locale.ROOT,
                                    "%.1f",
                                    r.getCpu()
                            )
                    )
                    .append(',')
                    .append(csv(r.getRam()))
                    .append(',')
                    .append(csv(r.getIoRead()))
                    .append(',')
                    .append(csv(r.getIoWrite()))
                    .append(',')
                    .append(r.getRisk());

            if (alerts) {
                b.append(',')
                        .append(csv(r.getAlert()));
            }

            b.append('\n');
        }

        Files.writeString(
                path,
                b.toString(),
                StandardCharsets.UTF_8
        );
    }

    private static String csv(Object value) {

        String s = String.valueOf(
                value == null ? "" : value
        );

        return s.matches(".*[,\"\n].*")
                ? '"' + s.replace("\"", "\"\"") + '"'
                : s;
    }

    public Path exportPdf(
            List<ProcessRowViewModel> rows,
            Path file
    ) throws IOException {

        Files.createDirectories(
                file.toAbsolutePath().getParent()
        );

        List<String> valid = new ArrayList<>();
        List<String> bad = new ArrayList<>();

        valid.add("BAO CAO TIEN TRINH HOP LE");
        valid.add("Thoi gian: " + LocalDateTime.now());

        bad.add("BAO CAO TIEN TRINH VI PHAM");
        bad.add("Thoi gian: " + LocalDateTime.now());

        for (ProcessRowViewModel r : rows) {

            String line = String.format(
                    Locale.ROOT,
                    "PID %d | %s | %s | %s | CPU %.1f%% | RAM %s | Risk %d",
                    r.getPid(),
                    r.getName(),
                    r.getUser(),
                    r.getState(),
                    r.getCpu(),
                    r.getRam(),
                    r.getRisk()
            );

            if (r.isSuspicious()) {
                bad.add(
                        line + " | " + r.getAlert()
                );
            } else {
                valid.add(line);
            }
        }

        writePdf(
                file,
                List.of(valid, bad)
        );

        return file;
    }

    private void writePdf(
            Path path,
            List<List<String>> pages
    ) throws IOException {

        ByteArrayOutputStream out =
                new ByteArrayOutputStream();

        List<Integer> offsets =
                new ArrayList<>();

        write(
                out,
                "%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n"
        );

        int pageCount = pages.size();

        int fontObj = 3;

        int firstPageObj = 4;

        int objectCount =
                firstPageObj + pageCount * 2 - 1;

        offsets.add(0);

        writeObj(
                out,
                1,
                "<< /Type /Catalog /Pages 2 0 R >>",
                offsets
        );

        StringBuilder kids =
                new StringBuilder("[");

        for (int i = 0; i < pageCount; i++) {
            kids.append(
                    firstPageObj + i * 2
            ).append(" 0 R ");
        }

        kids.append("]");

        writeObj(
                out,
                2,
                "<< /Type /Pages /Kids "
                        + kids
                        + " /Count "
                        + pageCount
                        + " >>",
                offsets
        );

        writeObj(
                out,
                fontObj,
                "<< /Type /Font "
                        + "/Subtype /Type1 "
                        + "/BaseFont /Helvetica >>",
                offsets
        );

        for (int i = 0; i < pageCount; i++) {

            int pageObj =
                    firstPageObj + i * 2;

            int contentObj =
                    pageObj + 1;

            writeObj(
                    out,
                    pageObj,
                    "<< /Type /Page "
                            + "/Parent 2 0 R "
                            + "/MediaBox [0 0 842 595] "
                            + "/Resources << "
                            + "/Font << /F1 3 0 R >> "
                            + ">> "
                            + "/Contents "
                            + contentObj
                            + " 0 R >>",
                    offsets
            );

            String stream =
                    pageStream(pages.get(i));

            byte[] bytes =
                    stream.getBytes(
                            StandardCharsets.ISO_8859_1
                    );

            offsets.add(out.size());

            write(
                    out,
                    contentObj
                            + " 0 obj\n"
                            + "<< /Length "
                            + bytes.length
                            + " >>\n"
                            + "stream\n"
            );

            out.write(bytes);

            write(
                    out,
                    "\nendstream\nendobj\n"
            );
        }

        int xref = out.size();

        write(
                out,
                "xref\n0 "
                        + (objectCount + 1)
                        + "\n"
        );

        write(
                out,
                "0000000000 65535 f \n"
        );

        for (int i = 1; i <= objectCount; i++) {

            write(
                    out,
                    String.format(
                            "%010d 00000 n \n",
                            offsets.get(i)
                    )
            );
        }

        write(
                out,
                "trailer\n"
                        + "<< /Size "
                        + (objectCount + 1)
                        + " /Root 1 0 R >>\n"
                        + "startxref\n"
                        + xref
                        + "\n%%EOF\n"
        );

        Files.write(
                path,
                out.toByteArray()
        );
    }

    private String pageStream(
            List<String> lines
    ) {

        StringBuilder s =
                new StringBuilder(
                        "BT\n/F1 9 Tf\n40 555 Td\n"
                );

        for (String line : lines) {

            s.append('(')
                    .append(pdfAscii(line))
                    .append(") Tj\n")
                    .append("0 -14 Td\n");
        }

        return s.append("ET\n")
                .toString();
    }

    private static String pdfAscii(
            String s
    ) {

        s = Normalizer
                .normalize(
                        s,
                        Normalizer.Form.NFD
                )
                .replaceAll(
                        "\\p{M}",
                        ""
                )
                .replaceAll(
                        "[^\\x20-\\x7E]",
                        "?"
                );

        return s
                .replace("\\", "\\\\")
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

        write(
                out,
                no
                        + " 0 obj\n"
                        + body
                        + "\nendobj\n"
        );
    }

    private static void write(
            ByteArrayOutputStream out,
            String s
    ) throws IOException {

        out.write(
                s.getBytes(
                        StandardCharsets.ISO_8859_1
                )
        );
    }
}