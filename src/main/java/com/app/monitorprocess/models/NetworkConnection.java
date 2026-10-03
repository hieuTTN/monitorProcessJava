package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Thông tin 1 kết nối/socket của tiến trình, đối chiếu từ /proc/net/tcp,
 * /proc/net/udp và /proc/[pid]/fd/.
 * Tương ứng chức năng 9: Giám sát mạng của tiến trình (Network Binding).
 */
@Setter
@Getter
public class NetworkConnection {

    /** PID của tiến trình sở hữu socket này (map ngược qua /proc/[pid]/fd/). */
    private int pid;

    /** Giao thức: TCP hoặc UDP. */
    private String protocol = "";

    private String localAddress = "";

    private int localPort;

    private String remoteAddress = "";

    private int remotePort;

    /** Trạng thái socket (LISTEN, ESTABLISHED, TIME_WAIT...), chỉ có ý nghĩa với TCP. */
    private String state = "";

    private LocalDateTime sampledAt = LocalDateTime.now();

    @Override
    public String toString() {
        return String.format("%s %s:%d -> %s:%d [%s]", protocol, localAddress, localPort, remoteAddress, remotePort, state);
    }

}
