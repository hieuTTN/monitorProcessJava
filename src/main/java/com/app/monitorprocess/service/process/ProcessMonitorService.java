package com.app.monitorprocess.service.process;

import com.app.monitorprocess.controllers.ProcessRowViewModel;
import com.app.monitorprocess.models.AlertLog;
import com.app.monitorprocess.models.IoStats;
import com.app.monitorprocess.models.NetworkConnection;
import com.app.monitorprocess.models.ProcessActionResult;
import com.app.monitorprocess.models.ProcessInfo;
import com.app.monitorprocess.models.ProcessSnapshot;
import com.app.monitorprocess.models.ResourceUsage;
import com.app.monitorprocess.models.RiskScoreResult;
import com.app.monitorprocess.service.*;
import com.app.monitorprocess.utils.AppPaths;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Service trung tâm cho module quản lý tiến trình.
 *
 * <p>
 * Service này điều phối các service hiện có.
 * Hạn chế tối đa việc sửa các service khác.
 *
 * <p>
 * Luồng chính:
 *
 * <pre>
 * /proc
 *   |
 *   v
 * ProcessEnumeratorService
 *   |
 *   +--> ResourceMonitorService
 *   +--> IoMonitorService
 *   +--> NetworkMonitorService
 *   +--> PathAnomalyDetectionService
 *   +--> DangerousProcessDbService
 *   +--> WhitelistService
 *   +--> ThresholdConfigService
 *   +--> RiskScoringService
 *   |
 *   v
 * ProcessSnapshot
 *   |
 *   v
 * ProcessRowViewModel
 * </pre>
 */
public final class ProcessMonitorService {

    private static final ProcessMonitorService SHARED_INSTANCE = new ProcessMonitorService();

    private volatile ScanResult lastScanResult;

    public static ProcessMonitorService getSharedInstance() {
        return SHARED_INSTANCE;
    }

    private final ProcessEnumeratorService enumerator;
    private final ResourceMonitorService resourceMonitor;
    private final IoMonitorService ioMonitor;
    private final NetworkMonitorService networkMonitor;
    private final PathAnomalyDetectionService pathChecker;
    private final DangerousProcessDbService dangerousDb;
    private final ThresholdConfigService thresholdChecker;
    private final RiskScoringService riskScoring;
    private final WhitelistService whitelist;
    private final ProcessControlService processControl;
    private final ProcessNotificationService notificationService;

    /**
     * PID của lần scan trước.
     *
     * <p>
     * null = chưa có baseline.
     */
    private Set<Integer> previousPids;

    public ProcessMonitorService() {

        HashService hashService = new HashService();

        UserResolverService users = new UserResolverService();

        this.notificationService = new ProcessNotificationService();

        this.enumerator = new ProcessEnumeratorService(users);

        this.resourceMonitor = new ResourceMonitorService();

        this.ioMonitor = new IoMonitorService();

        this.networkMonitor = new NetworkMonitorService();

        this.pathChecker = new PathAnomalyDetectionService();

        this.dangerousDb = new DangerousProcessDbService(AppPaths.dataFile("dangerous_processes.json"), hashService);

        this.thresholdChecker = new ThresholdConfigService(AppPaths.dataFile("threshold_config.json"));

        this.riskScoring = new RiskScoringService(AppPaths.dataFile("risk_scoring_config.json"), AppPaths.dataFile("known_hashes.json"), hashService);

        /*
         * Dùng constructor mặc định để giữ nguyên
         * cấu trúc WhitelistService hiện tại.
         */
        this.whitelist = new WhitelistService();

        this.processControl = new ProcessControlService();
    }

    /**
     * Quét toàn bộ tiến trình và xây dựng dữ liệu cho Process List.
     * Đường scan này giữ nguyên các hành vi monitor: cập nhật baseline,
     * gửi notification và xử lý process mới theo whitelist.
     *
     * @return kết quả scan
     */
    public synchronized ScanResult scan() {
        return scanInternal(true, true, true);
    }

    /**
     * Scan dữ liệu phục vụ AI. Không cập nhật baseline, không gửi notification
     * và không tự động xử lý process mới.
     */
    public synchronized ScanResult scanForAnalysis() {
        return scanInternal(false, false, false);
    }

    private ScanResult scanInternal(
            boolean notifyAlerts,
            boolean enforceNewProcessPolicy,
            boolean updateBaseline
    ) {

        /*
         * =========================================================
         * 1. ENUMERATE PROCESS
         * =========================================================
         */
        List<ProcessInfo> processes = enumerator.getAllProcesses();

        /*
         * =========================================================
         * 2. CURRENT PID SET
         * =========================================================
         */
        Set<Integer> currentPids = processes.stream().map(ProcessInfo::getPid).collect(Collectors.toSet());

        /*
         * =========================================================
         * 3. DETECT NEW PROCESS
         * =========================================================
         *
         * Giống bản C#:
         *
         * - Scan đầu tiên:
         *     tạo baseline
         *     KHÔNG tự kill process đang tồn tại.
         *
         * - Các scan sau:
         *     PID mới xuất hiện được xem là process mới.
         */
        boolean firstScan = previousPids == null;

        Set<Integer> newPids = new HashSet<>();

        if (updateBaseline) {
            if (!firstScan) {
                newPids.addAll(currentPids);
                newPids.removeAll(previousPids);
            }

            previousPids = new HashSet<>(currentPids);
        }

        /*
         * =========================================================
         * 4. NETWORK
         * =========================================================
         *
         * Chỉ scan network một lần.
         * Sau đó map:
         *
         * PID -> List<NetworkConnection>
         */
        Map<Integer, List<NetworkConnection>> networkByPid = new HashMap<>();

        List<NetworkConnection> connections = networkMonitor.getAllConnections();

        for (NetworkConnection connection : connections) {

            networkByPid.computeIfAbsent(connection.getPid(), ignored -> new ArrayList<>()).add(connection);
        }

        /*
         * =========================================================
         * 5. BUILD ROWS
         * =========================================================
         */
        List<ProcessRowViewModel> rows = new ArrayList<>();

        for (ProcessInfo process : processes) {

            boolean isNew = newPids.contains(process.getPid());

            ProcessSnapshot snapshot = buildSnapshot(process, networkByPid.getOrDefault(process.getPid(), List.of()), isNew, enforceNewProcessPolicy);

            /*
             * Risk score.
             */
            double cpu = snapshot.getResource().getCpuPercent();

            List<Integer> listenPorts = snapshot.getConnections().stream().filter(connection -> "LISTEN".equalsIgnoreCase(connection.getState())).map(NetworkConnection::getLocalPort).distinct().toList();

            RiskScoreResult risk = riskScoring.check(process, cpu, listenPorts);

            /*
             * RiskScoringService hiện tại luôn trả
             * RiskScoreResult, nhưng vẫn kiểm tra null
             * để module an toàn hơn.
             */
            int riskScore = 0;

            String riskReason = "";

            if (risk != null) {

                riskScore = risk.getScore();

                if (risk.getReasons() != null) {

                    riskReason = String.join("; ", risk.getReasons());
                }

                /*
                 * Nếu risk vượt ngưỡng,
                 * tạo AlertLog cho process.
                 */
                if (risk.isDangerous()) {

                    AlertLog alert = createRiskAlert(process, risk);

                    snapshot.getAlerts().add(alert);
                }
            }

            /*
             * Gửi cảnh báo Telegram / Email.
             *
             * Chỉ gửi những alert mới.
             * ProcessNotificationService tự chống gửi lặp.
             */
            if (notifyAlerts) {
                notificationService.notifyAlerts(snapshot.getAlerts());
            }

            /*
             * Chuyển sang ViewModel.
             */
            ProcessRowViewModel row = ProcessRowViewModel.from(snapshot, riskScore, riskReason, "");

            rows.add(row);
        }

        /*
         * =========================================================
         * 6. CLEAN DEAD PROCESS SAMPLES
         * =========================================================
         *
         * CPU và I/O giữ sample giữa các lần scan.
         * Process đã chết thì xóa sample.
         */
        resourceMonitor.forgetDeadProcesses(currentPids);

        ioMonitor.forgetDeadProcesses(currentPids);

        notificationService.forgetDeadProcesses(currentPids);

        ScanResult result = new ScanResult(rows, currentPids, newPids, firstScan);
        lastScanResult = result;
        return result;
    }

    /**
     * Xây dựng ProcessSnapshot.
     */
    private ProcessSnapshot buildSnapshot(ProcessInfo process, List<NetworkConnection> connections, boolean isNewProcess, boolean enforceNewProcessPolicy) {

        ProcessSnapshot snapshot = new ProcessSnapshot();

        snapshot.setInfo(process);

        snapshot.setConnections(connections == null ? new ArrayList<>() : new ArrayList<>(connections));

        /*
         * ---------------------------------------------------------
         * RESOURCE
         * ---------------------------------------------------------
         */
        ResourceUsage resource = resourceMonitor.measure(process.getPid());

        /*
         * Process có thể chết ngay sau khi enumerate.
         * Không để null lọt xuống UI.
         */
        if (resource == null) {

            resource = new ResourceUsage();

            resource.setPid(process.getPid());

            resource.setCpuPercent(0);
            resource.setMemoryKb(0);
            resource.setMemoryPercent(0);
        }

        snapshot.setResource(resource);

        /*
         * ---------------------------------------------------------
         * IO
         * ---------------------------------------------------------
         */
        IoStats io = ioMonitor.measure(process.getPid());

        if (io == null) {

            io = new IoStats();

            io.setPid(process.getPid());

            io.setReadBytesTotal(0);
            io.setWriteBytesTotal(0);
            io.setReadSpeedBps(0);
            io.setWriteSpeedBps(0);
        }

        snapshot.setIo(io);

        /*
         * ---------------------------------------------------------
         * ALERTS
         * ---------------------------------------------------------
         */
        List<AlertLog> alerts = new ArrayList<>();

        /*
         * ---------------------------------------------------------
         * 1. DANGEROUS PATH
         * ---------------------------------------------------------
         */
        AlertLog pathAlert = pathChecker.check(process);

        if (pathAlert != null) {

            alerts.add(pathAlert);
        }

        /*
         * ---------------------------------------------------------
         * 2. DANGEROUS PROCESS DATABASE
         * ---------------------------------------------------------
         *
         * Trùng tên hoặc SHA-256.
         */
        AlertLog dangerousAlert = dangerousDb.check(process);

        if (dangerousAlert != null) {

            alerts.add(dangerousAlert);
        }

        /*
         * ---------------------------------------------------------
         * 3. CPU / RAM THRESHOLD
         * ---------------------------------------------------------
         */
        List<AlertLog> thresholdAlerts = thresholdChecker.check(process, resource.getCpuPercent(), resource.getMemoryPercent());

        if (thresholdAlerts != null) {

            alerts.addAll(thresholdAlerts);
        }

        /*
         * ---------------------------------------------------------
         * 4. WHITELIST
         * ---------------------------------------------------------
         *
         * Bản C#:
         *
         * Process mới + không whitelist
         *     -> kill.
         *
         * Process đã tồn tại trước baseline
         *     -> cảnh báo nhưng không kill ngay.
         */
        AlertLog whitelistAlert = whitelist.check(process);

        if (whitelistAlert != null) {

            if (isNewProcess && enforceNewProcessPolicy) {

                whitelistAlert.setMessage(whitelistAlert.getMessage() + " [MỚI - đã tự động chặn]");

                alerts.add(whitelistAlert);

                /*
                 * Tự động kill process mới
                 * không nằm whitelist.
                 */
                ProcessActionResult killResult = processControl.kill(process.getPid());

                if (killResult.isSuccess()) {

                    AlertLog killAlert = new AlertLog();

                    killAlert.setPid(process.getPid());

                    killAlert.setProcessName(process.getName());

                    killAlert.setExePath(process.getExePath());

                    killAlert.setUserName(process.getUserName());

                    killAlert.setMessage("→ Đã TỰ ĐỘNG KILL " + "(tiến trình mới, " + "không nằm trong whitelist).");

                    alerts.add(killAlert);

                } else {

                    /*
                     * Kill thất bại cũng phải ghi nhận
                     * để người dùng biết.
                     */
                    AlertLog killFailedAlert = new AlertLog();

                    killFailedAlert.setPid(process.getPid());

                    killFailedAlert.setProcessName(process.getName());

                    killFailedAlert.setExePath(process.getExePath());

                    killFailedAlert.setUserName(process.getUserName());

                    killFailedAlert.setMessage("→ Không thể tự động KILL: " + killResult.getMessage());

                    alerts.add(killFailedAlert);
                }

            } else {

                if (!enforceNewProcessPolicy) {
                    whitelistAlert.setMessage(
                            whitelistAlert.getMessage() + " [AI: chỉ phân tích - không tự động xử lý]"
                    );
                } else {
                    /*
                     * Process đã tồn tại trước khi
                     * bật/bắt đầu giám sát.
                     */
                    whitelistAlert.setMessage(whitelistAlert.getMessage() + " [Đã chạy từ trước khi " + "bật giám sát - không tự động xử lý]");
                }

                alerts.add(whitelistAlert);
            }
        }

        snapshot.setAlerts(alerts);

        return snapshot;
    }

    /**
     * Tạo alert từ RiskScoreResult.
     */
    private AlertLog createRiskAlert(ProcessInfo process, RiskScoreResult risk) {

        AlertLog alert = new AlertLog();

        alert.setPid(process.getPid());

        alert.setProcessName(process.getName());

        alert.setExePath(process.getExePath());

        alert.setUserName(process.getUserName());

        String reason = risk.getReasons() == null ? "" : String.join("; ", risk.getReasons());

        alert.setMessage("[RỦI RO " + risk.getScore() + "/100] " + reason);

        return alert;
    }

    /*
     * =============================================================
     * PROCESS CONTROL
     * =============================================================
     */

    /**
     * Nạp lại các cấu hình mà màn hình Settings vừa ghi ra file (chấm điểm rủi ro, hash đáng tin cậy,
     * ngưỡng CPU/RAM, CSDL tiến trình nguy hiểm). Settings dùng instance service riêng nên instance
     * của monitor không tự biết file đã đổi; gọi hàm này để lần quét kế tiếp dùng giá trị mới ngay.
     */
    public void reloadConfigs() {
        riskScoring.loadConfig();
        riskScoring.loadHashDb();
        thresholdChecker.load();
        dangerousDb.load();
    }

    public ProcessActionResult kill(int pid) {
        return processControl.kill(pid);
    }

    public ProcessActionResult stop(int pid) {
        return processControl.stop(pid);
    }

    public ProcessActionResult continueProcess(int pid) {
        return processControl.continueProcess(pid);
    }

    public ProcessActionResult restart(int pid, String exePath, String cmdLine) {
        return processControl.restart(pid, exePath, cmdLine);
    }

    /**
     * Kết quả scan gần nhất, dùng để chia sẻ dữ liệu giữa các màn hình.
     */
    public ScanResult getLastScanResult() {
        return lastScanResult;
    }

    /**
     * Reset baseline.
     *
     * <p>
     * Lần scan kế tiếp sẽ trở thành baseline mới.
     */
    public synchronized void resetBaseline() {
        previousPids = null;
    }

    /**
     * Kết quả của một lần quét.
     */
    public record ScanResult(List<ProcessRowViewModel> rows, Set<Integer> currentPids, Set<Integer> newPids,
                             boolean firstScan) {
    }
}