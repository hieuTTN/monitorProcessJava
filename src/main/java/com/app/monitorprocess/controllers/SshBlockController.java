package com.app.monitorprocess.controllers;

import com.app.monitorprocess.models.BlockedIp;
import com.app.monitorprocess.models.ProcessActionResult;
import com.app.monitorprocess.service.process.SshBlockService;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;

import java.io.IOException;
import java.util.List;
import java.util.function.Supplier;

/** Tab "IP bị chặn" trong màn hình SSH. */
public class SshBlockController {

    @FXML private TextField txtIp;
    @FXML private TextField txtNote;
    @FXML private Button btnAdd;
    @FXML private Button btnUpdate;
    @FXML private Button btnDelete;
    @FXML private Button btnApply;
    @FXML private Label lblStatus;
    @FXML private TableView<BlockedIp> blockTable;
    @FXML private TableColumn<BlockedIp, String> colIp;
    @FXML private TableColumn<BlockedIp, String> colNote;
    @FXML private TableColumn<BlockedIp, String> colCreatedAt;

    private final SshBlockService service = new SshBlockService();
    private boolean busy;

    @FXML
    public void initialize() {
        colIp.setCellValueFactory(new PropertyValueFactory<>("ip"));
        colNote.setCellValueFactory(new PropertyValueFactory<>("note"));
        colCreatedAt.setCellValueFactory(new PropertyValueFactory<>("createdAt"));
        blockTable.setPlaceholder(new Label("Chưa chặn IP nào."));

        blockTable.getSelectionModel().selectedItemProperty().addListener((obs, oldRow, row) -> {
            if (row != null) {
                txtIp.setText(row.getIp());
                txtNote.setText(row.getNote());
            }
            updateButtons();
        });

        reload();
        // Nạp lại luật đã lưu, vì luật firewall mất sau khi khởi động lại máy.
        if (!blockTable.getItems().isEmpty()) {
            run(service::applyAll, false);
        }
    }

    @FXML
    void onAdd() {
        String ip = txtIp.getText();
        String note = txtNote.getText();
        if (confirm("Chặn mọi kết nối SSH đến từ " + ip + "?\n"
                + "Nếu đây là IP bạn đang dùng để SSH, bạn sẽ mất kết nối.")) {
            run(() -> service.add(ip, note), true);
        }
    }

    @FXML
    void onUpdate() {
        BlockedIp selected = blockTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        String oldIp = selected.getIp();
        String newIp = txtIp.getText();
        String note = txtNote.getText();
        if (confirm("Cập nhật " + oldIp + " thành " + newIp + "?")) {
            run(() -> service.update(oldIp, newIp, note), true);
        }
    }

    @FXML
    void onDelete() {
        BlockedIp selected = blockTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        String ip = selected.getIp();
        if (confirm("Bỏ chặn " + ip + "?")) {
            run(() -> service.delete(ip), true);
        }
    }

    @FXML
    void onApply() {
        run(service::applyAll, false);
    }

    @FXML
    void onClear() {
        clearForm();
    }

    private void run(Supplier<ProcessActionResult> action, boolean clearOnSuccess) {
        busy = true;
        updateButtons();
        lblStatus.setText("Đang xử lý...");

        Thread.ofVirtual().start(() -> {
            ProcessActionResult result;
            try {
                result = action.get();
            } catch (RuntimeException e) {
                result = ProcessActionResult.fail(e.getMessage());
            }
            ProcessActionResult done = result;
            Platform.runLater(() -> {
                busy = false;
                lblStatus.setText(done.getMessage());
                if (done.isSuccess()) {
                    if (clearOnSuccess) {
                        clearForm();
                        reload();
                    }
                } else {
                    Alert alert = new Alert(Alert.AlertType.ERROR, done.getMessage(), ButtonType.OK);
                    alert.setHeaderText(null);
                    alert.show();
                }
                updateButtons();
            });
        });
    }

    private void reload() {
        try {
            List<BlockedIp> list = service.getAll();
            blockTable.getItems().setAll(list);
        } catch (IOException e) {
            lblStatus.setText("Không đọc được danh sách IP chặn: " + e.getMessage());
        }
        updateButtons();
    }

    private void clearForm() {
        blockTable.getSelectionModel().clearSelection();
        txtIp.clear();
        txtNote.clear();
    }

    private void updateButtons() {
        boolean selected = blockTable.getSelectionModel().getSelectedItem() != null;
        btnAdd.setDisable(busy);
        btnApply.setDisable(busy);
        btnUpdate.setDisable(busy || !selected);
        btnDelete.setDisable(busy || !selected);
    }

    private static boolean confirm(String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.YES, ButtonType.NO);
        alert.setHeaderText(null);
        return alert.showAndWait().orElse(ButtonType.NO) == ButtonType.YES;
    }
}