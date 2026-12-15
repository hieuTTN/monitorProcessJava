package com.app.monitorprocess.controllers;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import com.app.monitorprocess.service.SshBruteForceService;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public class MainController {

    @FXML
    private VBox sidebar;

    @FXML
    private ToggleGroup navGroup;

    @FXML
    private ToggleButton navDashboard;

    @FXML
    private ToggleButton navProcesses;

    @FXML
    private ToggleButton navAlerts;

    @FXML
    private ToggleButton navWhitelist;

    @FXML
    private ToggleButton navHash;

    @FXML
    private ToggleButton navStartup;

    @FXML
    private ToggleButton navSettings;

    @FXML
    private ToggleButton navAI;

    @FXML
    private Button btnToggleSidebar;

    @FXML
    private Label lblPageTitle;

    @FXML
    private Label lblMonitorStatus;

    @FXML
    private Label lblStatusLeft;

    @FXML
    private Label lblStatusRight;

    @FXML
    private StackPane contentPane;

    // Bộ nhớ đệm (Cache) giúp lưu lại các view đã nạp, tránh việc load lại FXML gây giật/chậm
    private final Map<String, Node> viewCache = new HashMap<>();

    @FXML
    public void initialize() {
        // 1. Lắng nghe sự kiện chuyển tab từ ToggleGroup
        navGroup.selectedToggleProperty().addListener((observable, oldToggle, newToggle) -> {
            if (newToggle != null) {
                // Lấy userData từ ToggleButton (DASHBOARD, PROCESSES, ALERTS,...)
                String viewKey = (String) newToggle.getUserData();

                // Lấy tiêu đề nút để đổi lblPageTitle
                ToggleButton selectedBtn = (ToggleButton) newToggle;
                lblPageTitle.setText(selectedBtn.getText());

                // Chuyển view nội dung
                switchView(viewKey);
            } else if (oldToggle != null) {
                // Đảm bảo luôn có 1 nút được chọn (không cho phép bỏ chọn hoàn toàn)
                oldToggle.setSelected(true);
            }
        });

        // 2. Mặc định tải giao diện Dashboard ban đầu
        switchView("DASHBOARD");

        // 3. Giám sát đăng nhập SSH sai (brute-force) chạy nền suốt thời gian app mở,
        //    không cần mở tab SSH mới phát hiện và cảnh báo.
        SshBruteForceService.getSharedInstance().start();
    }

    /**
     * Phương thức tải FXML tương ứng vào contentPane
     */
    private void switchView(String viewKey) {
        try {
            // Kiểm tra xem View đã được nạp trước đó chưa
            if (!viewCache.containsKey(viewKey)) {
                String fxmlPath = getFxmlPath(viewKey);
                FXMLLoader loader = new FXMLLoader(getClass().getResource(fxmlPath));
                Node node = loader.load();
                viewCache.put(viewKey, node);
            }

            // Thay thế nội dung trong StackPane
            contentPane.getChildren().setAll(viewCache.get(viewKey));

        } catch (IOException e) {
            e.printStackTrace();
            lblStatusLeft.setText("Lỗi: Không thể tải giao diện " + viewKey);
        }
    }

    /**
     * Ánh xá từ userData sang đường dẫn FXML tương ứng
     */
    private String getFxmlPath(String viewKey) {
        return switch (viewKey) {
            case "DASHBOARD" -> "/views/dashboard-view.fxml";
            case "PROCESSES" -> "/views/process-list-view.fxml";
            case "ALERTS" -> "/views/alerts-view.fxml";
            case "WHITELIST" -> "/views/whitelist-view.fxml";
            case "HASH_INTEGRITY" -> "/views/hash-integrity-view.fxml";
            case "STARTUP_APPS" -> "/views/startup-apps-view.fxml";
            case "SETTINGS" -> "/views/settings-view.fxml";
            case "AI" -> "/views/ai-analysis-view.fxml";
            case "SSH" -> "/views/ssh-view.fxml";
            default -> throw new IllegalArgumentException("Unknown view key: " + viewKey);
        };
    }

    /**
     * Xử lý ẩn/hiện Sidebar khi bấm nút ☰
     */
    @FXML
    void onToggleSidebar(ActionEvent event) {
        boolean isVisible = sidebar.isVisible();
        sidebar.setVisible(!isVisible);
        sidebar.setManaged(!isVisible); // Giúp contentPane tự nới rộng khi đóng sidebar
    }
}