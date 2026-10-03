package com.app.monitorprocess.utils;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

public class TelegramUtil {

    private final String botToken;
    private final String chatId;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public TelegramUtil(String botToken, String chatId) {
        this.botToken = botToken;
        this.chatId = chatId;

        // Khởi tạo HttpClient với timeout 10 giây
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        this.objectMapper = new ObjectMapper();
    }

    /**
     * Gửi tin nhắn đến Telegram (Bất đồng bộ - Không hoãn UI Thread)
     *
     * @param message Nội dung tin nhắn
     * @return CompletableFuture<Boolean> trả về true nếu gửi thành công
     */
    public CompletableFuture<Boolean> sendMessageAsync(String message) {
        String url = String.format("https://api.telegram.org/bot%s/sendMessage", botToken);

        try {
            // Chuẩn bị payload gửi lên Telegram Bot API
            Map<String, Object> payload = new HashMap<>();
            payload.put("chat_id", chatId);
            payload.put("text", message);
            payload.put("parse_mode", "HTML"); // Hỗ trợ thẻ <b>, <i>, <code>, <pre>...

            String jsonBody = objectMapper.writeValueAsString(payload);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .timeout(Duration.ofSeconds(10))
                    .build();

            // Gửi request bất đồng bộ
            return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .thenApply(response -> {
                        if (response.statusCode() == 200) {
                            System.out.println("[TelegramService] Gửi tin nhắn thành công!");
                            return true;
                        } else {
                            System.err.printf("[TelegramService] Lỗi gửi tin nhắn (HTTP %d): %s%n",
                                    response.statusCode(), response.body());
                            return false;
                        }
                    })
                    .exceptionally(ex -> {
                        System.err.println("[TelegramService] Lỗi kết nối Telegram: " + ex.getMessage());
                        return false;
                    });

        } catch (Exception e) {
            System.err.println("[TelegramService] Lỗi tạo JSON payload: " + e.getMessage());
            return CompletableFuture.completedFuture(false);
        }
    }
}