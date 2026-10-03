package com.app.monitorprocess.controllers;

import com.app.monitorprocess.models.NetworkConnection;
import com.app.monitorprocess.models.ProcessSnapshot;
import javafx.beans.property.*;

import java.util.stream.Collectors;

/**
 * Dữ liệu một dòng process, dùng JavaFX Property để TableView cập nhật ổn định.
 */
public final class ProcessRowViewModel {

    private final IntegerProperty pid = new SimpleIntegerProperty();
    private final StringProperty name = new SimpleStringProperty("");
    private final StringProperty user = new SimpleStringProperty("");
    private final StringProperty state = new SimpleStringProperty("");
    private final DoubleProperty cpu = new SimpleDoubleProperty();
    private final StringProperty ram = new SimpleStringProperty("");
    private final StringProperty ioRead = new SimpleStringProperty("");
    private final StringProperty ioWrite = new SimpleStringProperty("");
    private final StringProperty ports = new SimpleStringProperty("");
    private final IntegerProperty risk = new SimpleIntegerProperty();
    private final StringProperty alert = new SimpleStringProperty("");
    private final StringProperty exePath = new SimpleStringProperty("");

    private ProcessSnapshot snapshot;
    private String sha256 = "";
    private int riskScore;
    private String riskReason = "";

    public static ProcessRowViewModel from(
            ProcessSnapshot s,
            int riskScore,
            String riskReason,
            String sha256
    ) {
        ProcessRowViewModel r = new ProcessRowViewModel();

        r.snapshot = s;
        r.riskScore = riskScore;
        r.riskReason = riskReason == null ? "" : riskReason;
        r.sha256 = sha256 == null ? "" : sha256;

        r.pid.set(s.getInfo().getPid());
        r.name.set(s.getInfo().getName());
        r.user.set(s.getInfo().getUserName());
        r.state.set(s.getInfo().getState().getDisplayName());

        r.cpu.set(s.getResource().getCpuPercent());

        r.ram.set(
                formatRam(
                        s.getResource().getMemoryKb()
                )
        );

        r.ioRead.set(
                formatSpeed(
                        s.getIo().getReadSpeedBps()
                )
        );

        r.ioWrite.set(
                formatSpeed(
                        s.getIo().getWriteSpeedBps()
                )
        );

        // ===== PORT / NETWORK =====
        r.ports.set(r.getPortsText());

        r.risk.set(riskScore);

        r.alert.set(
                s.getAlerts()
                        .stream()
                        .map(a -> a.getMessage())
                        .reduce((a, b) -> a + " | " + b)
                        .orElse("")
        );

        String exePath = s.getInfo().getExePath();

        r.exePath.set(
                exePath == null || exePath.isBlank()
                        ? "(không xác định)"
                        : exePath
        );

        return r;
    }

    public ProcessSnapshot getSnapshot() {
        return snapshot;
    }

    public String getSha256() {
        return sha256;
    }

    public int getRiskScore() {
        return riskScore;
    }

    public String getRiskReason() {
        return riskReason;
    }

    public int getPid() {
        return pid.get();
    }

    public IntegerProperty pidProperty() {
        return pid;
    }

    public String getName() {
        return name.get();
    }

    public StringProperty nameProperty() {
        return name;
    }

    public String getUser() {
        return user.get();
    }

    public StringProperty userProperty() {
        return user;
    }

    public String getState() {
        return state.get();
    }

    public StringProperty stateProperty() {
        return state;
    }

    public double getCpu() {
        return cpu.get();
    }

    public DoubleProperty cpuProperty() {
        return cpu;
    }

    public String getRam() {
        return ram.get();
    }

    public StringProperty ramProperty() {
        return ram;
    }

    public String getIoRead() {
        return ioRead.get();
    }

    public StringProperty ioReadProperty() {
        return ioRead;
    }

    public String getIoWrite() {
        return ioWrite.get();
    }

    public StringProperty ioWriteProperty() {
        return ioWrite;
    }

    // ===== PORT =====

    public String getPorts() {
        return ports.get();
    }

    public StringProperty portsProperty() {
        return ports;
    }

    public int getRisk() {
        return risk.get();
    }

    public IntegerProperty riskProperty() {
        return risk;
    }

    public String getAlert() {
        return alert.get();
    }

    public StringProperty alertProperty() {
        return alert;
    }

    public String getExePath() {
        return exePath.get();
    }

    public StringProperty exePathProperty() {
        return exePath;
    }

    public boolean isSuspicious() {
        return snapshot != null
                && !snapshot.getAlerts().isEmpty();
    }

    /**
     * Chuỗi hiển thị port của process trên bảng chính.
     *
     * Ví dụ:
     * TCP:8080 (LISTEN)
     * TCP:443 (LISTEN), UDP:53
     */
    public String getPortsText() {

        if (snapshot == null
                || snapshot.getConnections() == null
                || snapshot.getConnections().isEmpty()) {
            return "";
        }

        return snapshot.getConnections()
                .stream()
                .map(this::formatConnection)
                .distinct()
                .collect(Collectors.joining(", "));
    }

    private String formatConnection(NetworkConnection c) {

        String protocol = c.getProtocol() == null
                ? ""
                : c.getProtocol();

        String state = c.getState() == null
                ? ""
                : c.getState();

        int port = c.getLocalPort();

        if (!state.isBlank()) {
            return protocol + ":" + port + " (" + state + ")";
        }

        return protocol + ":" + port;
    }

    private static String formatRam(long kb) {
        return String.format(
                "%.1f MB",
                kb / 1024.0
        );
    }

    public static String formatSpeed(double b) {

        if (b >= 1024 * 1024) {
            return String.format(
                    "%.1f MB/s",
                    b / (1024 * 1024)
            );
        }

        if (b >= 1024) {
            return String.format(
                    "%.1f KB/s",
                    b / 1024
            );
        }

        return String.format(
                "%.0f B/s",
                b
        );
    }
}