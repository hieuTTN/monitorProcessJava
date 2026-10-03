package com.app.monitorprocess.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Tính mã băm SHA-256 của file thực thi để kiểm tra tính toàn vẹn.
 * Tương ứng chức năng 3: Kiểm tra tính toàn vẹn file thực thi.
 */
public final class HashService {

    /**
     * Tính SHA-256 của file, trả về chuỗi hex viết thường (vd "a3f5...").
     * Trả về null nếu không đọc được file (không tồn tại, đã kết thúc, hoặc
     * không đủ quyền).
     */
    public String computeSha256(String filePath) {
        if (filePath == null || filePath.isEmpty()) return null;

        Path path = Path.of(filePath);
        if (!Files.exists(path)) return null;

        try (InputStream in = Files.newInputStream(path)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException | SecurityException e) {
            return null;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Thuật toán SHA-256 không khả dụng trên JVM này", e);
        }
    }
}