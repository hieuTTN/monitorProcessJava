package com.app.monitorprocess.service.process;

import com.app.monitorprocess.models.AlertLog;
import com.app.monitorprocess.models.NotificationConfig;
import com.app.monitorprocess.utils.AppPaths;
import com.app.monitorprocess.service.NotificationConfigService;
import com.app.monitorprocess.utils.EmailUtil;
import com.app.monitorprocess.utils.TelegramUtil;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ProcessNotificationService {

    private final NotificationConfigService notificationConfigService;

    /*
     * Lưu những cảnh báo đã gửi.
     *
     * Key:
     * PID + loại cảnh báo + nội dung cảnh báo
     *
     * Mục đích:
     * Không gửi Telegram/Email lặp lại mỗi 3 giây.
     */
    private final Set<String> sentAlerts = new HashSet<>();

    public ProcessNotificationService() {

        this.notificationConfigService = new NotificationConfigService(AppPaths.dataFile("notification_config.json"));
    }

    /**
     * Gửi các cảnh báo nguy hiểm.
     */
    public synchronized void notifyAlerts(List<AlertLog> alerts) {

        if (alerts == null || alerts.isEmpty()) {
            return;
        }

        NotificationConfig config = notificationConfigService.getConfig();

        if (config == null) {
            return;
        }

        for (AlertLog alert : alerts) {

            if (alert == null) {
                continue;
            }

            /*
             * Chỉ gửi cảnh báo thực sự có nội dung.
             */
            if (alert.getMessage() == null || alert.getMessage().isBlank()) {

                continue;
            }

            String key = buildAlertKey(alert);

            /*
             * Đã gửi rồi thì không gửi lại
             * trong khi process vẫn còn tồn tại.
             */
            if (sentAlerts.contains(key)) {
                continue;
            }

            sendTelegram(config, alert);

            sendEmail(config, alert);

            sentAlerts.add(key);
        }
    }

    /**
     * Xóa trạng thái cảnh báo của những PID
     * đã chết.
     * <p>
     * Khi process chạy lại với PID mới,
     * hệ thống có thể gửi cảnh báo lại.
     */
    public synchronized void forgetDeadProcesses(Set<Integer> alivePids) {

        if (alivePids == null) {
            return;
        }

        sentAlerts.removeIf(key -> {

            int separator = key.indexOf(':');

            if (separator <= 0) {
                return false;
            }

            try {

                int pid = Integer.parseInt(key.substring(0, separator));

                return !alivePids.contains(pid);

            } catch (NumberFormatException e) {

                return false;
            }
        });
    }

    private void sendTelegram(NotificationConfig config, AlertLog alert) {

        if (!config.isEnableTelegram()) {
            return;
        }

        String token = config.getTelegramBotToken();

        String chatId = config.getTelegramChatId();

        if (token == null || token.isBlank() || chatId == null || chatId.isBlank()) {

            System.err.println("[Notification] Telegram chưa cấu hình.");

            return;
        }

        String message = buildTelegramMessage(alert);

        new TelegramUtil(token, chatId).sendMessageAsync(message);
    }

    private void sendEmail(NotificationConfig config, AlertLog alert) {

        if (!config.isEnableEmail()) {
            return;
        }

        String toEmail = config.getToEmail();

        if (toEmail == null || toEmail.isBlank()) {

            System.err.println("[Notification] Email nhận cảnh báo chưa cấu hình.");

            return;
        }

        String subject = "[Process Monitor] CẢNH BÁO TIẾN TRÌNH";

        String body = buildEmailMessage(alert);

        /*
         * Tạm thời dùng EmailUtil hiện tại
         * vì bạn đã test gửi thành công.
         */
        new EmailUtil().sendEmail(toEmail, subject, body);
    }

    private String buildTelegramMessage(AlertLog alert) {

        return "🚨 <b>CẢNH BÁO TIẾN TRÌNH</b>\n\n" + "<b>Process:</b> " + safe(alert.getProcessName()) + "\n" + "<b>PID:</b> " + alert.getPid() + "\n" + "<b>User:</b> " + safe(alert.getUserName()) + "\n" + "<b>Executable:</b>\n" + "<code>" + escapeHtml(safe(alert.getExePath())) + "</code>\n\n" + "<b>Severity:</b> " + safe(alert.getSeverity() == null ? "" : alert.getSeverity().name()) + "\n" + "<b>Message:</b>\n" + escapeHtml(safe(alert.getMessage()));
    }

    private String buildEmailMessage(AlertLog alert) {

        return "<h2>🚨 CẢNH BÁO TIẾN TRÌNH</h2>" + "<p><b>Process:</b> " + escapeHtml(safe(alert.getProcessName())) + "</p>" + "<p><b>PID:</b> " + alert.getPid() + "</p>" + "<p><b>User:</b> " + escapeHtml(safe(alert.getUserName())) + "</p>" + "<p><b>Executable:</b><br>" + "<code>" + escapeHtml(safe(alert.getExePath())) + "</code></p>" + "<p><b>Severity:</b> " + escapeHtml(alert.getSeverity() == null ? "" : alert.getSeverity().name()) + "</p>" + "<p><b>Message:</b><br>" + escapeHtml(safe(alert.getMessage())) + "</p>";
    }

    private String buildAlertKey(AlertLog alert) {

        return alert.getPid() + ":" + (alert.getType() == null ? "" : alert.getType().name()) + ":" + safe(alert.getMessage());
    }

    private String safe(String value) {

        return value == null ? "" : value;
    }

    private String escapeHtml(String value) {

        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}