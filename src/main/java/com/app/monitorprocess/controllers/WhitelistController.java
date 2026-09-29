package com.app.monitorprocess.controllers;

import com.app.monitorprocess.models.ExecGuardSuggestion;
import com.app.monitorprocess.models.WhitelistEntry;
import com.app.monitorprocess.service.ExecGuardService;
import com.app.monitorprocess.service.ExecGuardSuggestionService;
import com.app.monitorprocess.service.HashService;
import com.app.monitorprocess.service.WhitelistService;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.stage.Window;

import java.io.File;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public class WhitelistController {

    @FXML
    private Button btnAdd;

    @FXML
    private Button btnAddSuggestion;

    @FXML
    private Button btnBrowse;

    @FXML
    private Button btnClearForm;

    @FXML
    private Button btnClearSuggestions;

    @FXML
    private Button btnDelete;

    @FXML
    private Button btnIgnoreSuggestion;

    @FXML
    private Button btnUpdate;

    @FXML
    private CheckBox chkGuardEnabled;

    @FXML
    private CheckBox chkLogOnlyMode;

    @FXML
    private TableColumn<ExecGuardSuggestion, Number> colSgCount;

    @FXML
    private TableColumn<ExecGuardSuggestion, String> colSgExePath;

    @FXML
    private TableColumn<ExecGuardSuggestion, String> colSgLastSeen;

    @FXML
    private TableColumn<ExecGuardSuggestion, String> colSgName;

    @FXML
    private TableColumn<WhitelistEntry, String> colWlName;

    @FXML
    private TableColumn<WhitelistEntry, String> colWlSha256;

    @FXML
    private Label lblGuardStatus;

    @FXML
    private Label lblSuggestionCount;

    @FXML
    private Label lblWhitelistCount;

    @FXML
    private TableView<ExecGuardSuggestion> suggestionTable;

    @FXML
    private TextField txtProcessName;

    @FXML
    private TextField txtSha256;

    @FXML
    private TextField txtSuggestionSearch;

    @FXML
    private TextField txtWhitelistSearch;

    @FXML
    private Button btnReloadSuggestions;

    @FXML
    private TableView<WhitelistEntry> whitelistTable;

    private final WhitelistService whitelistService = new WhitelistService();
    private final ExecGuardSuggestionService suggestionService = new ExecGuardSuggestionService();
    private final ExecGuardService execGuardService =
            new ExecGuardService(whitelistService, suggestionService);
    private final HashService hashService = new HashService();
    private final ObservableList<WhitelistEntry> whitelistItems = FXCollections.observableArrayList();
    private final ObservableList<ExecGuardSuggestion> suggestionItems = FXCollections.observableArrayList();
    private FilteredList<WhitelistEntry> filteredWhitelist;
    private FilteredList<ExecGuardSuggestion> filteredSuggestions;
    private static final DateTimeFormatter SUGGESTION_TIME =
            DateTimeFormatter.ofPattern("dd/MM HH:mm:ss");

    @FXML
    void initialize() {
        colWlName.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                data.getValue().getProcessName()));
        colWlSha256.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                data.getValue().getExpectedSha256()));
        colSgName.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                data.getValue().getProcessName()));
        colSgCount.setCellValueFactory(data -> new javafx.beans.property.SimpleIntegerProperty(
                data.getValue().getSeenCount()));
        colSgLastSeen.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                formatTime(data.getValue().getLastSeenAt())));
        colSgExePath.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                data.getValue().getExePath()));

        filteredWhitelist = new FilteredList<>(whitelistItems, item -> true);
        filteredSuggestions = new FilteredList<>(suggestionItems, item -> true);
        whitelistTable.setItems(filteredWhitelist);
        suggestionTable.setItems(filteredSuggestions);

        txtWhitelistSearch.textProperty().addListener((obs, oldValue, newValue) ->
                filteredWhitelist.setPredicate(item -> contains(item.getProcessName(), newValue)
                        || contains(item.getExpectedSha256(), newValue)));
        txtSuggestionSearch.textProperty().addListener((obs, oldValue, newValue) ->
                filteredSuggestions.setPredicate(item -> contains(item.getProcessName(), newValue)
                        || contains(item.getExePath(), newValue)));
        whitelistTable.getSelectionModel().selectedItemProperty().addListener((obs, oldValue, selected) ->
                selectWhitelist(selected));
        suggestionTable.getSelectionModel().selectedItemProperty().addListener((obs, oldValue, selected) ->
                updateSuggestionButtons());

        loadData();
        updateSuggestionButtons();
        updateGuardStatus();
    }

    @FXML
    void onAdd(ActionEvent event) {
        runSafely(() -> {
            whitelistService.add(txtProcessName.getText(), txtSha256.getText());
            reloadWhitelist();
            clearForm();
        });
    }

    @FXML
    void onReloadSuggestions(ActionEvent event) {
        runSafely(() -> {
            suggestionService.reload();   // Nạp lại từ execguard_suggestions.json trên đĩa
            reloadSuggestions();          // Đổ dữ liệu mới vào ObservableList cho UI
        });
    }

    @FXML
    void onAddSuggestion(ActionEvent event) {
        ExecGuardSuggestion selected = suggestionTable.getSelectionModel().getSelectedItem();
        runSafely(() -> {
            if (selected == null) {
                throw new IllegalArgumentException("Chưa chọn ứng viên.");
            }
            String hash = hashService.computeSha256(selected.getExePath());
            whitelistService.add(selected.getProcessName(), hash == null ? "" : hash);
            suggestionService.remove(selected);
            reloadWhitelist();
            reloadSuggestions();
        });
    }

    @FXML
    void onBrowse(ActionEvent event) {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Chọn file thực thi để đưa vào whitelist");
        File selected = chooser.showOpenDialog(windowOf(txtSha256));
        if (selected != null) {
            txtProcessName.setText(selected.getName());
            String hash = hashService.computeSha256(selected.getAbsolutePath());
            txtSha256.setText(hash == null ? "" : hash);
            if (hash == null) {
                showError("Không đọc được file", "Không thể tính SHA-256 của file đã chọn.");
            }
        }
    }

    @FXML
    void onClearForm(ActionEvent event) {
        clearForm();
    }

    @FXML
    void onClearSuggestions(ActionEvent event) {
        runSafely(() -> {
            suggestionService.clear();
            reloadSuggestions();
        });
    }

    @FXML
    void onDelete(ActionEvent event) {
        WhitelistEntry selected = whitelistTable.getSelectionModel().getSelectedItem();
        runSafely(() -> {
            whitelistService.remove(selected);
            reloadWhitelist();
            clearForm();
        });
    }

    @FXML
    void onIgnoreSuggestion(ActionEvent event) {
        ExecGuardSuggestion selected = suggestionTable.getSelectionModel().getSelectedItem();
        runSafely(() -> {
            if (selected == null) {
                throw new IllegalArgumentException("Chưa chọn ứng viên.");
            }
            suggestionService.remove(selected);
            reloadSuggestions();
        });
    }

    @FXML
    void onToggleGuard(ActionEvent event) {
        runSafely(() -> {
            if (chkGuardEnabled.isSelected()) {
                execGuardService.start(chkLogOnlyMode.isSelected());
            } else {
                execGuardService.stop();
            }
            updateGuardStatus();
        }, () -> {
            chkGuardEnabled.setSelected(false);
            updateGuardStatus();
        });
    }

    @FXML
    void onToggleLogOnly(ActionEvent event) {
        runSafely(() -> {
            boolean wantLogOnly = chkLogOnlyMode.isSelected();

            if (!execGuardService.isRunning()) {
                // ExecGuard đang tắt hẳn - tự động bật lên đúng theo chế độ vừa
                // chọn, đồng bộ luôn checkbox "Guard Enabled" để UI khớp với
                // trạng thái thật (tránh tình trạng tick Log-only mà bên dưới
                // không có gì chạy như bug vừa gặp).
                execGuardService.start(wantLogOnly);
                chkGuardEnabled.setSelected(true);
            } else {
                // ExecGuard đang chạy sẵn - chỉ đổi chế độ tức thời, không cần
                // dừng/khởi động lại fanotify.
                execGuardService.setLogOnly(wantLogOnly);
            }

            updateGuardStatus();
        }, () -> {
            chkLogOnlyMode.setSelected(!chkLogOnlyMode.isSelected());
            updateGuardStatus();
        });
    }

    @FXML
    void onUpdate(ActionEvent event) {
        WhitelistEntry selected = whitelistTable.getSelectionModel().getSelectedItem();
        runSafely(() -> {
            whitelistService.update(selected, txtProcessName.getText(), txtSha256.getText());
            reloadWhitelist();
            clearForm();
        });
    }

    private void loadData() {
        whitelistItems.setAll(whitelistService.getEntries());
        suggestionItems.setAll(suggestionService.getSuggestions());
        updateCounts();
    }

    private void reloadWhitelist() {
        whitelistItems.setAll(whitelistService.getEntries());
        updateCounts();
        updateWhitelistButtons();
    }

    private void reloadSuggestions() {
        suggestionItems.setAll(suggestionService.getSuggestions());
        updateCounts();
        updateSuggestionButtons();
    }

    private void selectWhitelist(WhitelistEntry selected) {
        if (selected == null) {
            updateWhitelistButtons();
            return;
        }
        txtProcessName.setText(selected.getProcessName());
        txtSha256.setText(selected.getExpectedSha256());
        updateWhitelistButtons();
    }

    private void clearForm() {
        whitelistTable.getSelectionModel().clearSelection();
        txtProcessName.clear();
        txtSha256.clear();
        updateWhitelistButtons();
    }

    private void updateWhitelistButtons() {
        boolean selected = whitelistTable.getSelectionModel().getSelectedItem() != null;
        btnUpdate.setDisable(!selected);
        btnDelete.setDisable(!selected);
    }

    private void updateSuggestionButtons() {
        boolean selected = suggestionTable.getSelectionModel().getSelectedItem() != null;
        btnAddSuggestion.setDisable(!selected);
        btnIgnoreSuggestion.setDisable(!selected);
    }

    private void updateCounts() {
        lblWhitelistCount.setText(whitelistItems.size() + " mục");
        lblSuggestionCount.setText(suggestionItems.size() + " mục");
    }

    private void updateGuardStatus() {
        boolean running = execGuardService.isRunning();
        lblGuardStatus.setText(running
                ? "● Đang chạy · " + (execGuardService.isLogOnly() ? "Log-only" : "Đang chặn")
                : "● Đang tắt");
        lblGuardStatus.getStyleClass().removeAll("guard-active", "guard-blocking");
        if (running) {
            lblGuardStatus.getStyleClass().add(execGuardService.isLogOnly()
                    ? "guard-active" : "guard-blocking");
        }
    }

    private void runSafely(CheckedAction action) {
        runSafely(action, () -> {
        });
    }

    private void runSafely(CheckedAction action, Runnable onError) {
        try {
            action.run();
        } catch (RuntimeException e) {
            onError.run();
            showError("Không thể thực hiện", rootMessage(e));
        }
    }

    private void showError(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && (current.getMessage() == null || current.getMessage().isBlank())) {
            current = current.getCause();
        }
        return current.getMessage() == null ? current.toString() : current.getMessage();
    }

    private static boolean contains(String value, String query) {
        return value != null && query != null
                && value.toLowerCase(Locale.ROOT).contains(query.trim().toLowerCase(Locale.ROOT));
    }

    private static String formatTime(OffsetDateTime value) {
        return value == null ? "" : value.format(SUGGESTION_TIME);
    }

    private static Window windowOf(javafx.scene.Node node) {
        return node == null || node.getScene() == null ? null : node.getScene().getWindow();
    }

    @FunctionalInterface
    private interface CheckedAction {
        void run();
    }

}
