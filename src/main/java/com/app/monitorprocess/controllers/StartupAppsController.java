package com.app.monitorprocess.controllers;

import com.app.monitorprocess.models.StartupItem;
import com.app.monitorprocess.service.StartupAppsService;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class StartupAppsController {

    @FXML
    private Button btnRefresh;

    @FXML
    private ComboBox<String> cboSource;

    @FXML
    private TableColumn<StartupItem, Void> colAction;

    @FXML
    private TableColumn<StartupItem, String> colCommand;

    @FXML
    private TableColumn<StartupItem, String> colDescription;

    @FXML
    private TableColumn<StartupItem, String> colName;

    @FXML
    private TableColumn<StartupItem, String> colSource;

    @FXML
    private TableColumn<StartupItem, String> colStatus;

    @FXML
    private Label lblDisabled;

    @FXML
    private Label lblEnabled;

    @FXML
    private Label lblTotal;

    @FXML
    private TableView<StartupItem> startupTable;

    @FXML
    private TextField txtSearch;


    private final StartupAppsService startupAppsService =
            new StartupAppsService();

    private final ObservableList<StartupItem> visibleItems =
            FXCollections.observableArrayList();

    private List<StartupItem> allItems =
            new ArrayList<>();


    @FXML
    private void initialize() {

        setupTable();

        setupFilters();

        refreshData();
    }


    /**
     * Cấu hình TableView.
     */
    private void setupTable() {

        colName.setCellValueFactory(
                new PropertyValueFactory<>("name")
        );

        colDescription.setCellValueFactory(
                new PropertyValueFactory<>("description")
        );

        colSource.setCellValueFactory(
                new PropertyValueFactory<>("sourceLabel")
        );

        colStatus.setCellValueFactory(
                new PropertyValueFactory<>("enabledLabel")
        );

        colCommand.setCellValueFactory(
                new PropertyValueFactory<>("command")
        );


        /*
         * Màu trạng thái:
         *
         * Đang bật  -> xanh
         * Đã tắt    -> đỏ
         */
        colStatus.setCellFactory(
                column -> new TableCell<>() {

                    @Override
                    protected void updateItem(
                            String value,
                            boolean empty
                    ) {

                        super.updateItem(
                                value,
                                empty
                        );

                        if (empty) {

                            setText(null);
                            setStyle("");

                            return;
                        }

                        setText(value);

                        StartupItem item =
                                getTableView()
                                        .getItems()
                                        .get(getIndex());

                        setStyle(
                                item.isEnabled()
                                        ? "-fx-text-fill: lightgreen;"
                                        : "-fx-text-fill: orangered;"
                        );
                    }
                }
        );


        /*
         * Cột thao tác:
         *
         * Đang bật -> Tắt
         * Đã tắt  -> Bật
         */
        colAction.setCellFactory(
                column -> new TableCell<>() {

                    private final Button button =
                            new Button();

                    {

                        button.setMaxWidth(
                                Double.MAX_VALUE
                        );

                        button.setOnAction(event -> {

                            StartupItem item =
                                    getTableView()
                                            .getItems()
                                            .get(getIndex());

                            toggleItem(item);
                        });
                    }


                    @Override
                    protected void updateItem(
                            Void ignored,
                            boolean empty
                    ) {

                        super.updateItem(
                                ignored,
                                empty
                        );

                        if (empty) {

                            setGraphic(null);

                            return;
                        }

                        StartupItem item =
                                getTableView()
                                        .getItems()
                                        .get(getIndex());

                        button.setText(
                                item.getToggleLabel()
                        );

                        button.getStyleClass()
                                .removeAll(
                                        "btn-secondary",
                                        "btn-danger"
                                );

                        button.getStyleClass()
                                .add(
                                        item.isEnabled()
                                                ? "btn-danger"
                                                : "btn-secondary"
                                );

                        setGraphic(button);
                    }
                }
        );


        startupTable.setItems(
                visibleItems
        );
    }


    /**
     * Search + ComboBox filter.
     */
    private void setupFilters() {

        txtSearch.textProperty()
                .addListener(
                        (observable,
                         oldValue,
                         newValue) -> applyFilter()
                );

        cboSource.valueProperty()
                .addListener(
                        (observable,
                         oldValue,
                         newValue) -> applyFilter()
                );
    }


    @FXML
    private void onRefresh(
            ActionEvent event
    ) {

        refreshData();
    }


    /**
     * Đọc startup ở background thread.
     *
     * Không đọc systemctl/file system trực tiếp
     * trên JavaFX Application Thread.
     */
    private void refreshData() {

        btnRefresh.setDisable(true);

        Thread.ofVirtual().start(() -> {

            List<StartupItem> loaded =
                    startupAppsService
                            .getStartupItems();

            Platform.runLater(() -> {

                allItems = loaded;

                applyFilter();

                btnRefresh.setDisable(false);
            });
        });
    }


    /**
     * Áp dụng search + source filter.
     */
    private void applyFilter() {

        String keyword =
                txtSearch.getText() == null
                        ? ""
                        : txtSearch
                        .getText()
                        .trim()
                        .toLowerCase(
                                Locale.ROOT
                        );

        String source =
                cboSource.getValue();


        List<StartupItem> filtered =
                allItems.stream()

                        .filter(item ->
                                matchesSource(
                                        item,
                                        source
                                )
                        )

                        .filter(item ->
                                keyword.isEmpty()
                                        || matchesKeyword(
                                        item,
                                        keyword
                                )
                        )

                        .toList();


        visibleItems.setAll(
                filtered
        );

        updateCounters(
                filtered
        );
    }


    private boolean matchesSource(
            StartupItem item,
            String source
    ) {

        if (source == null
                || source.equals("Mọi nguồn")) {

            return true;
        }

        return item.getSourceLabel()
                .equals(source);
    }


    private boolean matchesKeyword(
            StartupItem item,
            String keyword
    ) {

        return contains(
                item.getName(),
                keyword
        )
                || contains(
                item.getCommand(),
                keyword
        )
                || contains(
                item.getDescription(),
                keyword
        )
                || contains(
                item.getFilePath(),
                keyword
        );
    }


    private boolean contains(
            String value,
            String keyword
    ) {

        return value != null
                && value
                .toLowerCase(Locale.ROOT)
                .contains(keyword);
    }


    /**
     * Cập nhật:
     *
     * Tổng
     * Đang bật
     * Đã tắt
     */
    private void updateCounters(
            List<StartupItem> filtered
    ) {

        long enabled =
                filtered.stream()
                        .filter(
                                StartupItem::isEnabled
                        )
                        .count();

        long disabled =
                filtered.size() - enabled;


        lblTotal.setText(
                "Tổng: " + filtered.size()
        );

        lblEnabled.setText(
                "Đang bật: " + enabled
        );

        lblDisabled.setText(
                "Đã tắt: " + disabled
        );
    }


    /**
     * Bật/tắt startup.
     */
    private void toggleItem(
            StartupItem item
    ) {

        boolean enable =
                !item.isEnabled();


        StartupAppsService.ToggleResult result =
                startupAppsService.toggleEnabled(
                        item,
                        enable
                );


        showStatus(
                result.success(),
                result.message()
        );


        if (result.success()) {

            refreshData();
        }
    }


    /**
     * Hiển thị kết quả.
     */
    private void showStatus(
            boolean success,
            String message
    ) {

        Alert alert =
                new Alert(
                        success
                                ? Alert.AlertType.INFORMATION
                                : Alert.AlertType.ERROR
                );

        alert.setTitle(
                success
                        ? "Startup Apps"
                        : "Không thể thay đổi trạng thái"
        );

        alert.setHeaderText(
                success
                        ? "Đã cập nhật"
                        : "Có lỗi xảy ra"
        );

        alert.setContentText(
                message
        );


        Window owner =
                startupTable.getScene() == null
                        ? null
                        : startupTable
                        .getScene()
                        .getWindow();

        if (owner != null) {
            alert.initOwner(owner);
        }

        alert.showAndWait();
    }
}