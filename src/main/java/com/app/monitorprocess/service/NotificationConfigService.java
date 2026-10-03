package com.app.monitorprocess.service;

import com.app.monitorprocess.models.NotificationConfig;
import com.app.monitorprocess.util.JsonUtil;

import java.io.IOException;

/** CRUD cấu hình gửi cảnh báo qua Telegram Bot / Email. */
public final class NotificationConfigService {

    private final String configPath;
    private NotificationConfig config = new NotificationConfig();

    public NotificationConfigService(String configPath) {
        this.configPath = configPath;
        load();
    }

    public void load() {
        try {
            NotificationConfig loaded = JsonUtil.readValue(configPath, NotificationConfig.class);
            config = (loaded != null) ? loaded : new NotificationConfig();
        } catch (IOException e) {
            config = new NotificationConfig();
        }
    }

    public void save(NotificationConfig newConfig) {
        config = newConfig;
        try {
            JsonUtil.writeValue(configPath, config);
        } catch (IOException e) {
            throw new RuntimeException("Không ghi được file cấu hình thông báo: " + configPath, e);
        }
    }

    public NotificationConfig getConfig() {
        return config;
    }
}