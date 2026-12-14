package com.app.monitorprocess.models;

import com.app.monitorprocess.enums.ProcessState;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Thông tin cơ bản của 1 tiến trình, thu thập từ /proc/[pid]/status,
 * /proc/[pid]/cmdline, /proc/[pid]/exe.
 * Tương ứng chức năng 1: Liệt kê danh sách tiến trình.
 */
@Setter
@Getter
public class ProcessInfo {

    /** Mã tiến trình (Process ID). */
    private int pid;

    /** Mã tiến trình cha (Parent Process ID) - đọc từ /proc/[pid]/status. */
    private int ppid;

    /** Tên tiến trình (đọc từ /proc/[pid]/comm). */
    private String name = "";

    /** UID của user sở hữu tiến trình. */
    private Integer uid;

    /** Tên user sở hữu (map từ UID sang username, ví dụ qua /etc/passwd). */
    private String userName = "";

    /** Câu lệnh đầy đủ khi khởi chạy tiến trình (đọc từ /proc/[pid]/cmdline). */
    private String cmdLine = "";

    /** Đường dẫn thật của file thực thi (symlink /proc/[pid]/exe). Rỗng nếu tiến trình đã kết thúc hoặc không có quyền đọc. */
    private String exePath = "";

    /**
     * true nếu là kernel thread (kworker, ksoftirqd, kthreadd...). Loại này không có file thực thi
     * (/proc/[pid]/exe không đọc được) nên không thể nằm trong whitelist và không được coi là bất thường.
     */
    private boolean kernelThread;

    /** Trạng thái hiện tại của tiến trình. */
    private ProcessState state = ProcessState.UNKNOWN;

    /** Thời điểm tiến trình được khởi tạo (ước tính từ /proc/[pid]/stat). null nếu chưa xác định. */
    private LocalDateTime startTime;

    /** Thời điểm bản ghi này được thu thập (dùng để biết dữ liệu "mới" tới đâu). */
    private LocalDateTime collectedAt = LocalDateTime.now();

    @Override
    public String toString() {
        return String.format("[%d] %s (User: %s, State: %s) - %s", pid, name, userName, state, exePath);
    }

}