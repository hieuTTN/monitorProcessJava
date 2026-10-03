package com.app.monitorprocess.controllers;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.stage.Stage;

import java.io.IOException;

public class WelcomeController {

    @FXML
    private Button btnEnterSystem;

    @FXML
    private void onEnterSystem(ActionEvent event) {
        try {
            // Tải giao diện quản lý chính (ví dụ: main-view.fxml)
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/views/main-view.fxml"));
            Parent root = loader.load();

            // Lấy Stage hiện tại và chuyển sang giao diện chính
            Stage stage = (Stage) ((Node) event.getSource()).getScene().getWindow();
            Scene scene = new Scene(root, 1280, 800);

            stage.setScene(scene);
            stage.setTitle("Monitor Process - Dashboard Quản Lý");
            stage.centerOnScreen();
            stage.show();

        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}