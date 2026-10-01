package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

/**
 * Cấu hình cho màn hình Phân tích AI - hiện chỉ lưu API key DeepSeek khi người
 * dùng tick "Ghi nhớ cho lần sau". Lưu riêng 1 file nhỏ (ai_analysis_config.json)
 * theo đúng cách các *Config khác (ThresholdConfig, NotificationConfig...) đang làm.
 */
@Getter
@Setter
public class AiAnalysisConfig {

    private String apiKey = "";
}