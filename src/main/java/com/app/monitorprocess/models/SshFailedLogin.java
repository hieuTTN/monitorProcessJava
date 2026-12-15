package com.app.monitorprocess.models;

import java.time.Instant;

/**
 * Một lần đăng nhập SSH thất bại, đọc từ nhật ký sshd.
 *
 * @param time        thời điểm ghi log
 * @param ip          địa chỉ IP của máy đang thử đăng nhập
 * @param user        tên tài khoản bị thử
 * @param port        cổng nguồn của kết nối
 * @param method      phương thức xác thực thất bại (password, publickey, ...)
 * @param invalidUser true nếu tài khoản không tồn tại trên máy
 */
public record SshFailedLogin(Instant time, String ip, String user, int port, String method, boolean invalidUser) {

    /** Khóa để loại trùng khi cùng một dòng log được đọc lại. */
    public String key() {
        return time.getEpochSecond() + "." + time.getNano() + "|" + ip + "|" + port + "|" + user + "|" + method;
    }
}