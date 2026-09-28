module com.app.monitorprocess {
    requires javafx.controls;
    requires javafx.fxml;
    requires static lombok;

    // Package root
    opens com.app.monitorprocess to javafx.fxml;
    exports com.app.monitorprocess;

    // Cấp quyền cho javafx.fxml truy cập vào Controller (Giải quyết lỗi IllegalAccessException)
    opens com.app.monitorprocess.controllers to javafx.fxml;
    exports com.app.monitorprocess.controllers;

    // Cấp quyền cho javafx.base/fxml đọc các model (cho TableView, ListView,...)
    opens com.app.monitorprocess.models to javafx.base, javafx.fxml;
    exports com.app.monitorprocess.models;
}