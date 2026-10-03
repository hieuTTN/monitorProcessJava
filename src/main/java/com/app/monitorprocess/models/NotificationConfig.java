package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

/**
 * Cấu hình gửi cảnh báo qua Telegram Bot / Email.
 * Tương ứng chức năng 10: Cảnh báo qua Email/Telegram Bot.
 */
@Setter
@Getter
public class NotificationConfig {

    private boolean enableTelegram;

    private String telegramBotToken = "";

    private String telegramChatId = "";

    private boolean enableEmail;

    private String smtpHost = "";

    private int smtpPort = 587;

    private boolean smtpUseSsl = true;

    private String smtpUsername = "";

    private String smtpPassword = "";

    private String fromEmail = "";

    private String toEmail = "";

}
