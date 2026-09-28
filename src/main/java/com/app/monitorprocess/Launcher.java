package com.app.monitorprocess;

import com.app.monitorprocess.models.WhitelistEntry;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.IOException;

public class Launcher extends Application{

    @Override
    public void start(Stage stage) throws IOException {
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/views/welcome-view.fxml"));
        Parent root = loader.load();
        Scene scene = new Scene(root);
        String css = getClass().getResource("/css/welcome-style.css").toExternalForm();
        scene.getStylesheets().add(css);
        stage.setTitle("Monitor Process - System Monitor Pro");
        stage.setScene(scene);
        stage.centerOnScreen(); // Hiển thị giữa màn hình
        stage.show();
    }
    public static void main(String[] args) {
        launch();
    }

}
