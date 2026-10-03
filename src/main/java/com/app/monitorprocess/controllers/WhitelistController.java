package com.app.monitorprocess.controllers;

import com.app.monitorprocess.models.ExecGuardSuggestion;
import com.app.monitorprocess.models.WhitelistApp;
import com.app.monitorprocess.models.WhitelistEntry;
import com.app.monitorprocess.service.ExecGuardService;
import com.app.monitorprocess.service.ExecGuardSuggestionService;
import com.app.monitorprocess.service.HashService;
import com.app.monitorprocess.service.WhitelistService;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ButtonBar;
import javafx.stage.Window;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class WhitelistController {

    @FXML private Button btnDeleteApp;
    @FXML private Button btnIgnoreSuggestion;
    @FXML private Button btnClearSuggestions;
    @FXML private Button btnReloadSuggestions;
    @FXML private Button btnMergeSuggestions;

    @FXML private CheckBox chkGuardEnabled;
    @FXML private CheckBox chkLogOnlyMode;
    @FXML private CheckBox chkSelectAllSuggestions;

    @FXML private TableColumn<WhitelistApp, String> colWlAppName;
    @FXML private TableColumn<WhitelistApp, Boolean> colWlAccepted;
    @FXML private TableColumn<WhitelistApp, Number> colWlEntryCount;
    @FXML private TableColumn<WhitelistEntry, String> colEntryName;
    @FXML private TableColumn<WhitelistEntry, String> colEntrySha256;

    @FXML private TableColumn<ExecGuardSuggestion, Boolean> colSgSelect;
    @FXML private TableColumn<ExecGuardSuggestion, String> colSgName;
    @FXML private TableColumn<ExecGuardSuggestion, Number> colSgCount;
    @FXML private TableColumn<ExecGuardSuggestion, String> colSgLastSeen;
    @FXML private TableColumn<ExecGuardSuggestion, String> colSgExePath;

    @FXML private Label lblGuardStatus;
    @FXML private Label lblSuggestionCount;
    @FXML private Label lblWhitelistCount;
    @FXML private Label lblSelectedSuggestionCount;

    @FXML private TableView<WhitelistApp> whitelistTable;
    @FXML private TableView<WhitelistEntry> entryTable;
    @FXML private TableView<ExecGuardSuggestion> suggestionTable;
    @FXML private TextField txtSuggestionSearch;
    @FXML private TextField txtWhitelistSearch;

    private final WhitelistService whitelistService = new WhitelistService();
    private final ExecGuardSuggestionService suggestionService = new ExecGuardSuggestionService();
    private final ExecGuardService execGuardService =
            new ExecGuardService(whitelistService, suggestionService);
    private final HashService hashService = new HashService();

    private final ObservableList<WhitelistApp> whitelistItems = FXCollections.observableArrayList();
    private final ObservableList<WhitelistEntry> entryItems = FXCollections.observableArrayList();
    private final ObservableList<ExecGuardSuggestion> suggestionItems = FXCollections.observableArrayList();

    private FilteredList<WhitelistApp> filteredWhitelist;
    private FilteredList<ExecGuardSuggestion> filteredSuggestions;

    /** Chỉ lưu path để checkbox selection không phụ thuộc object identity. */
    private final Set<String> selectedSuggestionPaths = new HashSet<>();
    private boolean updatingSelectAllState;

    private static final DateTimeFormatter SUGGESTION_TIME =
            DateTimeFormatter.ofPattern("dd/MM HH:mm:ss");

    @FXML
    void initialize() {
        setupWhitelistTable();
        setupEntryTable();
        setupSuggestionTable();
        setupFilters();
        setupSelectionListeners();

        loadData();
        updateSuggestionButtons();
        updateGuardStatus();
    }

    private void setupWhitelistTable() {
        colWlAppName.setCellValueFactory(data ->
                new SimpleStringProperty(data.getValue().getAppName()));
        colWlAccepted.setCellValueFactory(data ->
                new SimpleBooleanProperty(Boolean.TRUE.equals(data.getValue().getIsAccept())));
        colWlEntryCount.setCellValueFactory(data ->
                new SimpleIntegerProperty(data.getValue().getWhitelistEntries() == null
                        ? 0 : data.getValue().getWhitelistEntries().size()));

        colWlAccepted.setCellFactory(column -> new TableCell<>() {
            private final CheckBox checkBox = new CheckBox();

            {
                checkBox.setOnAction(event -> {
                    WhitelistApp app = getTableView().getItems().get(getIndex());
                    runSafely(() -> {
                        whitelistService.setAppAccepted(app, checkBox.isSelected());
                        reloadWhitelist();
                    }, () -> checkBox.setSelected(Boolean.TRUE.equals(app.getIsAccept())));
                });
            }

            @Override
            protected void updateItem(Boolean accepted, boolean empty) {
                super.updateItem(accepted, empty);
                if (empty) {
                    setGraphic(null);
                } else {
                    checkBox.setSelected(Boolean.TRUE.equals(accepted));
                    setGraphic(checkBox);
                }
            }
        });

        whitelistTable.getSelectionModel().selectedItemProperty().addListener((obs, oldValue, selected) -> {
            entryItems.clear();
            if (selected != null && selected.getWhitelistEntries() != null) {
                entryItems.addAll(selected.getWhitelistEntries());
            }
            updateWhitelistButtons();
        });
    }

    private void setupEntryTable() {
        colEntryName.setCellValueFactory(data ->
                new SimpleStringProperty(data.getValue().getProcessName()));
        colEntrySha256.setCellValueFactory(data ->
                new SimpleStringProperty(data.getValue().getExpectedSha256()));
        entryTable.setItems(entryItems);
    }

    private void setupSuggestionTable() {
        colSgSelect.setCellValueFactory(data ->
                new SimpleBooleanProperty(isSuggestionSelected(data.getValue())));
        colSgSelect.setCellFactory(column -> new TableCell<>() {
            private final CheckBox checkBox = new CheckBox();

            {
                checkBox.setOnAction(event -> {
                    ExecGuardSuggestion suggestion = getTableView().getItems().get(getIndex());
                    setSuggestionSelected(suggestion, checkBox.isSelected());
                });
            }

            @Override
            protected void updateItem(Boolean selected, boolean empty) {
                super.updateItem(selected, empty);
                if (empty) {
                    setGraphic(null);
                } else {
                    checkBox.setSelected(Boolean.TRUE.equals(selected));
                    setGraphic(checkBox);
                }
            }
        });

        chkSelectAllSuggestions.selectedProperty().addListener((obs, oldValue, selected) -> {
            if (updatingSelectAllState) {
                return;
            }
            if (Boolean.TRUE.equals(selected)) {
                filteredSuggestions.forEach(item -> selectedSuggestionPaths.add(keyOf(item)));
            } else {
                filteredSuggestions.forEach(item -> selectedSuggestionPaths.remove(keyOf(item)));
            }
            suggestionTable.refresh();
            updateSuggestionButtons();
        });
        colSgSelect.setGraphic(chkSelectAllSuggestions);
        colSgSelect.setText("");

        colSgName.setCellValueFactory(data ->
                new SimpleStringProperty(data.getValue().getProcessName()));
        colSgCount.setCellValueFactory(data ->
                new SimpleIntegerProperty(data.getValue().getSeenCount()));
        colSgLastSeen.setCellValueFactory(data ->
                new SimpleStringProperty(formatTime(data.getValue().getLastSeenAt())));
        colSgExePath.setCellValueFactory(data ->
                new SimpleStringProperty(data.getValue().getExePath()));

        suggestionTable.setItems(FXCollections.observableArrayList());
        suggestionTable.getSelectionModel().selectedItemProperty().addListener(
                (obs, oldValue, selected) -> updateSuggestionButtons());

        // Click vào một hàng không làm mất checkbox-selection.
        suggestionTable.setOnMouseClicked(event -> updateSuggestionButtons());
    }

    private void setupFilters() {
        filteredWhitelist = new FilteredList<>(whitelistItems, item -> true);
        filteredSuggestions = new FilteredList<>(suggestionItems, item -> true);
        whitelistTable.setItems(filteredWhitelist);
        suggestionTable.setItems(filteredSuggestions);

        txtWhitelistSearch.textProperty().addListener((obs, oldValue, newValue) -> {
            String query = newValue == null ? "" : newValue.trim();
            filteredWhitelist.setPredicate(item -> contains(item.getAppName(), query)
                    || (item.getWhitelistEntries() != null && item.getWhitelistEntries().stream()
                    .anyMatch(entry -> contains(entry.getProcessName(), query))));
        });

        txtSuggestionSearch.textProperty().addListener((obs, oldValue, newValue) -> {
            String query = newValue == null ? "" : newValue.trim();
            filteredSuggestions.setPredicate(item -> contains(item.getProcessName(), query)
                    || contains(item.getExePath(), query));
            updateSelectAllState();
            suggestionTable.refresh();
        });

        filteredSuggestions.addListener((ListChangeListener<ExecGuardSuggestion>) change -> {
            updateSelectAllState();
            updateSuggestionButtons();
        });
    }

    private void setupSelectionListeners() {
        entryTable.getSelectionModel().setSelectionMode(javafx.scene.control.SelectionMode.SINGLE);
    }

    @FXML
    void onReloadSuggestions(ActionEvent event) {
        runSafely(() -> {
            suggestionService.reload();
            selectedSuggestionPaths.clear();
            reloadSuggestions();
        });
    }

    @FXML
    void onMergeSuggestions(ActionEvent event) {
        List<ExecGuardSuggestion> selected = getSelectedSuggestions();
        if (selected.isEmpty()) {
            showError("Chưa chọn ứng viên", "Hãy chọn ít nhất một ứng viên để gộp thành phần mềm.");
            return;
        }

        String appName = showMergeAppDialog(selected.size());
        if (appName == null) {
            return;
        }

        runSafely(() -> {
            Map<String, WhitelistEntry> uniqueEntries = new LinkedHashMap<>();

            for (ExecGuardSuggestion suggestion : selected) {
                String processName = WhitelistService.basename(suggestion.getProcessName());
                if (processName.isBlank()) {
                    processName = WhitelistService.basename(suggestion.getExePath());
                }
                if (processName.isBlank()) {
                    continue;
                }

                String hash = hashService.computeSha256(suggestion.getExePath());
                if (hash == null) {
                    hash = "";
                }

                String key = processName.toLowerCase(Locale.ROOT) + "|" + hash.toLowerCase(Locale.ROOT);
                WhitelistEntry entry = new WhitelistEntry();
                entry.setProcessName(processName);
                entry.setExpectedSha256(hash);
                uniqueEntries.putIfAbsent(key, entry);
            }

            if (uniqueEntries.isEmpty()) {
                throw new IllegalArgumentException("Không có ứng viên hợp lệ để đưa vào phần mềm.");
            }

            whitelistService.addMergedApp(appName, new ArrayList<>(uniqueEntries.values()));

            for (ExecGuardSuggestion suggestion : selected) {
                suggestionService.remove(suggestion);
            }

            selectedSuggestionPaths.clear();
            reloadWhitelist();
            reloadSuggestions();
            whitelistTable.getSelectionModel().selectFirst();
        });
    }

    @FXML
    void onIgnoreSuggestion(ActionEvent event) {
        List<ExecGuardSuggestion> selected = getSelectedSuggestions();
        if (selected.isEmpty()) {
            ExecGuardSuggestion rowSelected = suggestionTable.getSelectionModel().getSelectedItem();
            if (rowSelected != null) {
                selected = List.of(rowSelected);
            }
        }

        final List<ExecGuardSuggestion> toRemove = selected;
        runSafely(() -> {
            if (toRemove.isEmpty()) {
                throw new IllegalArgumentException("Chưa chọn ứng viên.");
            }
            for (ExecGuardSuggestion suggestion : toRemove) {
                suggestionService.remove(suggestion);
            }
            selectedSuggestionPaths.clear();
            reloadSuggestions();
        });
    }

    @FXML
    void onClearSuggestions(ActionEvent event) {
        runSafely(() -> {
            suggestionService.clear();
            selectedSuggestionPaths.clear();
            reloadSuggestions();
        });
    }

    @FXML
    void onDeleteApp(ActionEvent event) {
        WhitelistApp selected = whitelistTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showError("Chưa chọn phần mềm", "Hãy chọn một phần mềm trong whitelist.");
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.initOwner(windowOf(whitelistTable));
        confirm.setTitle("Xóa phần mềm khỏi whitelist");
        confirm.setHeaderText(null);
        confirm.setContentText("Xóa '" + selected.getAppName() + "' và toàn bộ tiến trình bên trong?");

        confirm.showAndWait().filter(ButtonType.OK::equals).ifPresent(ok ->
                runSafely(() -> {
                    whitelistService.removeApp(selected);
                    reloadWhitelist();
                    entryItems.clear();
                })
        );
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
                execGuardService.start(wantLogOnly);
                chkGuardEnabled.setSelected(true);
            } else {
                execGuardService.setLogOnly(wantLogOnly);
            }
            updateGuardStatus();
        }, () -> {
            chkLogOnlyMode.setSelected(!chkLogOnlyMode.isSelected());
            updateGuardStatus();
        });
    }

    private void loadData() {
        reloadWhitelist();
        reloadSuggestions();
    }

    private void reloadWhitelist() {
        whitelistItems.setAll(whitelistService.getApps());
        WhitelistApp selected = whitelistTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            WhitelistApp refreshed = whitelistItems.stream()
                    .filter(item -> item.getAppName().equalsIgnoreCase(selected.getAppName()))
                    .findFirst().orElse(null);
            whitelistTable.getSelectionModel().select(refreshed);
            if (refreshed != null) {
                entryItems.setAll(refreshed.getWhitelistEntries());
            }
        }
        updateCounts();
        updateWhitelistButtons();
    }

    private void reloadSuggestions() {
        suggestionItems.setAll(suggestionService.getSuggestions());
        suggestionTable.refresh();
        updateCounts();
        updateSelectAllState();
        updateSuggestionButtons();
    }

    private void updateWhitelistButtons() {
        btnDeleteApp.setDisable(whitelistTable.getSelectionModel().getSelectedItem() == null);
    }

    private void updateSuggestionButtons() {
        int selectedCount = getSelectedSuggestions().size();
        lblSelectedSuggestionCount.setText(selectedCount + " đã chọn");
        btnMergeSuggestions.setDisable(selectedCount == 0);
        btnIgnoreSuggestion.setDisable(selectedCount == 0 && suggestionTable.getSelectionModel().getSelectedItem() == null);
    }

    private void updateCounts() {
        lblWhitelistCount.setText(whitelistItems.size() + " phần mềm");
        lblSuggestionCount.setText(suggestionItems.size() + " ứng viên");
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

    private boolean isSuggestionSelected(ExecGuardSuggestion suggestion) {
        return suggestion != null && selectedSuggestionPaths.contains(keyOf(suggestion));
    }

    private void setSuggestionSelected(ExecGuardSuggestion suggestion, boolean selected) {
        if (suggestion == null) {
            return;
        }
        String key = keyOf(suggestion);
        if (selected) {
            selectedSuggestionPaths.add(key);
        } else {
            selectedSuggestionPaths.remove(key);
        }
        updateSelectAllState();
        updateSuggestionButtons();
    }

    private List<ExecGuardSuggestion> getSelectedSuggestions() {
        return filteredSuggestions.stream()
                .filter(this::isSuggestionSelected)
                .collect(Collectors.toList());
    }

    private void updateSelectAllState() {
        boolean hasItems = !filteredSuggestions.isEmpty();
        boolean anySelected = hasItems && filteredSuggestions.stream().anyMatch(this::isSuggestionSelected);
        boolean allSelected = hasItems && filteredSuggestions.stream().allMatch(this::isSuggestionSelected);

        updatingSelectAllState = true;
        try {
            chkSelectAllSuggestions.setIndeterminate(anySelected && !allSelected);
            chkSelectAllSuggestions.setSelected(allSelected);
        } finally {
            updatingSelectAllState = false;
        }
    }

    private String showMergeAppDialog(int selectedCount) {
        Dialog<String> dialog = new Dialog<>();
        dialog.initOwner(windowOf(suggestionTable));
        dialog.setTitle("Gộp ứng viên thành phần mềm");
        dialog.setHeaderText("Đã chọn " + selectedCount + " ứng viên");

        ButtonType confirmType = new ButtonType("Xác nhận", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(confirmType, ButtonType.CANCEL);

        javafx.scene.layout.VBox content = new javafx.scene.layout.VBox(10);
        Label hint = new Label("Nhập tên phần mềm. Các tiến trình đã chọn sẽ được lưu vào whitelist.json như một nhóm và nhóm này mặc định được bật.");
        hint.setWrapText(true);
        TextField field = new TextField();
        field.setPromptText("Ví dụ: Vim");
        content.getChildren().addAll(hint, field);
        dialog.getDialogPane().setContent(content);

        Node confirmButton = dialog.getDialogPane().lookupButton(confirmType);
        confirmButton.setDisable(true);
        field.textProperty().addListener((obs, oldValue, newValue) ->
                confirmButton.setDisable(newValue == null || newValue.trim().isBlank()));

        dialog.setResultConverter(button -> button == confirmType ? field.getText().trim() : null);
        field.requestFocus();
        return dialog.showAndWait().orElse(null);
    }

    private void runSafely(CheckedAction action) {
        runSafely(action, () -> { });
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
        alert.initOwner(windowOf(suggestionTable));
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

    private static String keyOf(ExecGuardSuggestion suggestion) {
        return suggestion == null || suggestion.getExePath() == null ? "" : suggestion.getExePath().trim();
    }

    private static Window windowOf(Node node) {
        return node == null || node.getScene() == null ? null : node.getScene().getWindow();
    }

    @FunctionalInterface
    private interface CheckedAction {
        void run();
    }
}
