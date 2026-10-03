package com.app.monitorprocess.controllers;
import com.app.monitorprocess.models.KnownHashEntry;
import com.app.monitorprocess.models.ProcessActionResult;
import com.app.monitorprocess.service.HashIntegrityService;
import com.app.monitorprocess.service.HashService;
import com.app.monitorprocess.utils.AppPaths;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class HashIntegrityController {

    @FXML
    private HBox boxProgress;

    @FXML
    private Button btnAdd;

    @FXML
    private Button btnBrowse;

    @FXML
    private Button btnCancel;

    @FXML
    private Button btnDelete;

    @FXML
    private Button btnEdit;

    @FXML
    private Button btnRecalculate;

    @FXML
    private Button btnSave;

    @FXML
    private Button btnVerify;

    @FXML
    private TableColumn<KnownHashEntry, String> colHashDesc;

    @FXML
    private TableColumn<KnownHashEntry, String> colHashPath;

    @FXML
    private TableColumn<KnownHashEntry, String> colHashStatus;

    @FXML
    private TableColumn<KnownHashEntry, String> colHashValue;

    @FXML
    private TableView<KnownHashEntry> hashTable;

    @FXML
    private Label lblChanged;

    @FXML
    private Label lblMatched;

    @FXML
    private Label lblMissing;

    @FXML
    private Label lblProgress;

    @FXML
    private Label lblTotal;

    @FXML
    private ProgressBar progressHash;

    @FXML
    private TextField txtDescription;

    @FXML
    private TextField txtExePath;

    @FXML
    private TextField txtSearch;

    @FXML
    private TextField txtSha256;


    private final HashIntegrityService service =
            new HashIntegrityService(
                    AppPaths.dataFile(
                            "known_hashes.json"
                    ),
                    new HashService()
            );


    private final ObservableList<KnownHashEntry> tableItems =
            FXCollections.observableArrayList();


    private final Map<String, HashIntegrityService.HashStatus>
            statuses = new HashMap<>();


    private KnownHashEntry editingEntry;


    @FXML
    private void initialize() {

        colHashPath.setCellValueFactory(
                data -> new ReadOnlyStringWrapper(
                        data.getValue().getExePath()
                )
        );

        colHashValue.setCellValueFactory(
                data -> new ReadOnlyStringWrapper(
                        data.getValue().getSha256()
                )
        );

        colHashDesc.setCellValueFactory(
                data -> new ReadOnlyStringWrapper(
                        data.getValue().getDescription()
                )
        );

        colHashStatus.setCellValueFactory(
                data -> {

                    HashIntegrityService.HashStatus status =
                            statuses.getOrDefault(
                                    data.getValue().getExePath(),
                                    HashIntegrityService.HashStatus.UNKNOWN
                            );

                    return new ReadOnlyStringWrapper(
                            status.getLabel()
                    );
                }
        );


        hashTable.setItems(tableItems);


        hashTable.getSelectionModel()
                .selectedItemProperty()
                .addListener(
                        (obs, oldValue, newValue) -> {

                            boolean selected =
                                    newValue != null;

                            btnEdit.setDisable(
                                    !selected
                            );

                            btnDelete.setDisable(
                                    !selected
                            );

                            if (selected) {
                                fillForm(newValue);
                            }
                        }
                );


        txtSearch.textProperty()
                .addListener(
                        (obs, oldValue, newValue) ->
                                applyFilter()
                );


        hashTable.setRowFactory(
                table -> {

                    TableRow<KnownHashEntry> row =
                            new TableRow<>();

                    row.itemProperty()
                            .addListener(
                                    (obs, oldItem, item) ->
                                            updateRowStyle(
                                                    row,
                                                    item
                                            )
                            );

                    return row;
                }
        );


        refreshTable();
    }


    private void updateRowStyle(
            TableRow<KnownHashEntry> row,
            KnownHashEntry item) {

        row.getStyleClass()
                .removeAll(
                        "hash-row-changed",
                        "hash-row-missing"
                );

        if (item == null) {
            return;
        }

        HashIntegrityService.HashStatus status =
                statuses.get(
                        item.getExePath()
                );

        if (status ==
                HashIntegrityService.HashStatus.CHANGED) {

            row.getStyleClass()
                    .add("hash-row-changed");

        } else if (status ==
                HashIntegrityService.HashStatus.MISSING) {

            row.getStyleClass()
                    .add("hash-row-missing");
        }
    }


    @FXML
    void onAdd(ActionEvent event) {

        clearForm();

        txtExePath.requestFocus();
    }


    @FXML
    void onBrowse(ActionEvent event) {

        FileChooser chooser =
                new FileChooser();

        chooser.setTitle(
                "Chọn file thực thi"
        );

        File file =
                chooser.showOpenDialog(
                        btnBrowse
                                .getScene()
                                .getWindow()
                );

        if (file == null) {
            return;
        }

        txtExePath.setText(
                file.getAbsolutePath()
        );


        setBusy(
                true,
                "Đang tính SHA-256..."
        );


        Thread.ofVirtual().start(() -> {

            String hash =
                    new HashService()
                            .computeSha256(
                                    file.getAbsolutePath()
                            );

            Platform.runLater(() -> {

                setBusy(false, "");

                txtSha256.setText(
                        hash == null
                                ? "Không thể tính hash"
                                : hash
                );
            });
        });
    }


    @FXML
    void onCancel(ActionEvent event) {

        clearForm();

        hashTable.getSelectionModel()
                .clearSelection();
    }


    @FXML
    void onDelete(ActionEvent event) {

        KnownHashEntry selected =
                hashTable.getSelectionModel()
                        .getSelectedItem();

        if (selected == null) {
            return;
        }


        Alert confirm =
                new Alert(
                        Alert.AlertType.CONFIRMATION,
                        "Xóa baseline hash của:\n"
                                + selected.getExePath()
                                + "?",
                        ButtonType.YES,
                        ButtonType.NO
                );

        confirm.setTitle(
                "Xác nhận xóa"
        );

        confirm.setHeaderText(null);


        confirm.showAndWait()
                .ifPresent(button -> {

                    if (button == ButtonType.YES) {

                        service.delete(
                                selected.getExePath()
                        );

                        clearForm();

                        refreshTable();
                    }
                });
    }


    @FXML
    void onEdit(ActionEvent event) {

        KnownHashEntry selected =
                hashTable.getSelectionModel()
                        .getSelectedItem();

        if (selected != null) {

            editingEntry = selected;

            fillForm(selected);

            txtDescription.requestFocus();
        }
    }


    @FXML
    void onRecalculate(ActionEvent event) {

        if (service.getAll().isEmpty()) {

            showInfo(
                    "Không có baseline",
                    "CSDL hash hiện chưa có file nào."
            );

            return;
        }


        Alert confirm =
                new Alert(
                        Alert.AlertType.CONFIRMATION,
                        "Tính lại hash sẽ dùng nội dung hiện tại "
                                + "của file để ghi đè baseline.\n"
                                + "Chỉ nên dùng khi bạn chắc chắn "
                                + "các file hiện tại là phiên bản "
                                + "đáng tin cậy.\n\n"
                                + "Tiếp tục?",
                        ButtonType.YES,
                        ButtonType.NO
                );

        confirm.setTitle(
                "Tính lại baseline"
        );

        confirm.setHeaderText(
                "Cảnh báo: baseline sẽ bị cập nhật"
        );


        confirm.showAndWait()
                .ifPresent(button -> {

                    if (button != ButtonType.YES) {
                        return;
                    }

                    setBusy(
                            true,
                            "Đang tính lại SHA-256..."
                    );


                    Thread.ofVirtual().start(() -> {

                        try {

                            int count =
                                    service.recalculateAll();

                            Platform.runLater(() -> {

                                setBusy(false, "");

                                refreshTable();

                                showInfo(
                                        "Hoàn tất",
                                        "Đã cập nhật baseline cho "
                                                + count
                                                + " file."
                                );
                            });

                        } catch (RuntimeException ex) {

                            Platform.runLater(() -> {

                                setBusy(false, "");

                                showError(
                                        "Không thể cập nhật baseline",
                                        ex.getMessage()
                                );
                            });
                        }
                    });
                });
    }


    @FXML
    void onSave(ActionEvent event) {

        String path =
                txtExePath.getText() == null
                        ? ""
                        : txtExePath.getText().trim();


        String description =
                txtDescription.getText();


        if (path.isBlank()) {

            showError(
                    "Thiếu đường dẫn",
                    "Vui lòng chọn hoặc nhập đường dẫn file."
            );

            return;
        }


        String originalPath =
                editingEntry == null
                        ? null
                        : editingEntry.getExePath();


        setBusy(
                true,
                "Đang tính SHA-256..."
        );


        Thread.ofVirtual().start(() -> {

            try {

                ProcessActionResult result =
                        service.update(
                                originalPath,
                                path,
                                description
                        );


                Platform.runLater(() -> {

                    setBusy(false, "");

                    if (result.isSuccess()) {

                        clearForm();

                        refreshTable();

                        showInfo(
                                "Đã lưu",
                                result.getMessage()
                        );

                    } else {

                        showError(
                                "Không thể lưu",
                                result.getMessage()
                        );
                    }
                });

            } catch (RuntimeException ex) {

                Platform.runLater(() -> {

                    setBusy(false, "");

                    showError(
                            "Không thể lưu",
                            ex.getMessage()
                    );
                });
            }
        });
    }


    @FXML
    void onVerify(ActionEvent event) {

        List<KnownHashEntry> entries =
                service.getAll();


        if (entries.isEmpty()) {

            showInfo(
                    "Không có baseline",
                    "CSDL hash hiện chưa có file nào "
                            + "để kiểm tra."
            );

            return;
        }


        setBusy(
                true,
                "Đang kiểm tra toàn vẹn..."
        );


        Thread.ofVirtual().start(() -> {

            Map<String, HashIntegrityService.HashStatus>
                    result =
                    service.verifyAll();


            Platform.runLater(() -> {

                statuses.clear();

                statuses.putAll(result);

                setBusy(false, "");

                updateSummary(result);

                applyFilter();

                hashTable.refresh();
            });
        });
    }


    private void refreshTable() {

        service.load();

        statuses.clear();

        tableItems.setAll(
                service.getAll()
        );

        updateSummary(
                statuses
        );

        applyFilter();
    }


    private void applyFilter() {

        String keyword =
                txtSearch.getText() == null
                        ? ""
                        : txtSearch.getText()
                        .trim()
                        .toLowerCase();


        List<KnownHashEntry> filtered =
                new ArrayList<>();


        for (KnownHashEntry entry :
                service.getAll()) {

            String path =
                    entry.getExePath() == null
                            ? ""
                            : entry.getExePath()
                            .toLowerCase();

            String description =
                    entry.getDescription() == null
                            ? ""
                            : entry.getDescription()
                            .toLowerCase();


            if (keyword.isBlank()
                    || path.contains(keyword)
                    || description.contains(keyword)) {

                filtered.add(entry);
            }
        }


        tableItems.setAll(filtered);
    }


    private void updateSummary(
            Map<String, HashIntegrityService.HashStatus>
                    result) {

        int total =
                service.getAll().size();

        int matched = 0;
        int changed = 0;
        int missing = 0;


        for (HashIntegrityService.HashStatus status :
                result.values()) {

            if (status ==
                    HashIntegrityService.HashStatus.MATCHED) {

                matched++;

            } else if (status ==
                    HashIntegrityService.HashStatus.CHANGED) {

                changed++;

            } else if (status ==
                    HashIntegrityService.HashStatus.MISSING) {

                missing++;
            }
        }


        lblTotal.setText(
                "Tổng: " + total
        );

        lblMatched.setText(
                "Khớp: " + matched
        );

        lblChanged.setText(
                "Bị thay đổi: " + changed
        );

        lblMissing.setText(
                "Không tìm thấy file: " + missing
        );
    }


    private void fillForm(
            KnownHashEntry entry) {

        editingEntry = entry;

        txtExePath.setText(
                entry.getExePath()
        );

        txtSha256.setText(
                entry.getSha256()
        );

        txtDescription.setText(
                entry.getDescription()
        );
    }


    private void clearForm() {

        editingEntry = null;

        txtExePath.clear();

        txtSha256.clear();

        txtDescription.clear();
    }


    private void setBusy(
            boolean busy,
            String message) {

        boxProgress.setVisible(busy);

        boxProgress.setManaged(busy);

        progressHash.setProgress(
                busy
                        ? ProgressBar.INDETERMINATE_PROGRESS
                        : 0
        );

        lblProgress.setText(
                message
        );


        btnAdd.setDisable(busy);

        btnEdit.setDisable(
                busy ||
                        hashTable
                                .getSelectionModel()
                                .getSelectedItem() == null
        );

        btnDelete.setDisable(
                busy ||
                        hashTable
                                .getSelectionModel()
                                .getSelectedItem() == null
        );

        btnRecalculate.setDisable(busy);

        btnVerify.setDisable(busy);

        btnSave.setDisable(busy);

        btnBrowse.setDisable(busy);
    }


    private void showInfo(
            String title,
            String message) {

        Alert alert =
                new Alert(
                        Alert.AlertType.INFORMATION
                );

        alert.setTitle(title);

        alert.setHeaderText(null);

        alert.setContentText(message);

        alert.showAndWait();
    }


    private void showError(
            String title,
            String message) {

        Alert alert =
                new Alert(
                        Alert.AlertType.ERROR
                );

        alert.setTitle(title);

        alert.setHeaderText(null);

        alert.setContentText(
                message == null
                        ? "Lỗi không xác định."
                        : message
        );

        alert.showAndWait();
    }
}

