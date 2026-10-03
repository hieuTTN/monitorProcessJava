package com.app.monitorprocess.service.process;

import com.app.monitorprocess.models.ProcessActionResult;

import java.util.ArrayList;
import java.util.List;

/**
 * SIGKILL / SIGSTOP / SIGCONT
 * và restart process trên Linux.
 */
public final class ProcessControlService {

    public ProcessActionResult kill(
            int pid
    ) {

        return runSignal(
                "-KILL",
                pid,
                "tiêu diệt (SIGKILL)"
        );
    }

    public ProcessActionResult stop(
            int pid
    ) {

        return runSignal(
                "-STOP",
                pid,
                "tạm dừng (SIGSTOP)"
        );
    }

    public ProcessActionResult continueProcess(
            int pid
    ) {

        return runSignal(
                "-CONT",
                pid,
                "tiếp tục (SIGCONT)"
        );
    }

    public ProcessActionResult restart(
            int pid,
            String exePath,
            String cmdLine
    ) {

        if (
                exePath == null
                        || exePath.isBlank()
                        || exePath.startsWith("(")
        ) {

            return ProcessActionResult.fail(
                    "Không xác định được file thực thi "
                            + "của PID "
                            + pid
                            + "."
            );
        }

        ProcessActionResult killed =
                kill(pid);

        if (!killed.isSuccess()) {
            return killed;
        }

        try {

            List<String> args =
                    splitCommandLine(
                            cmdLine,
                            exePath
                    );

            new ProcessBuilder(args)
                    .start();

            return ProcessActionResult.ok(
                    "Đã khởi động lại PID "
                            + pid
                            + "."
            );

        } catch (Exception e) {

            return ProcessActionResult.fail(
                    "Không thể khởi động lại PID "
                            + pid
                            + ": "
                            + e.getMessage()
            );
        }
    }

    private ProcessActionResult runSignal(
            String signal,
            int pid,
            String desc
    ) {

        try {

            Process p =
                    new ProcessBuilder(
                            "kill",
                            signal,
                            String.valueOf(pid)
                    )
                            .redirectErrorStream(true)
                            .start();

            String output =
                    new String(
                            p.getInputStream()
                                    .readAllBytes()
                    ).trim();

            int code =
                    p.waitFor();

            if (code == 0) {

                return ProcessActionResult.ok(
                        "Đã gửi tín hiệu "
                                + desc
                                + " tới PID "
                                + pid
                                + "."
                );
            }

            return ProcessActionResult.fail(
                    "Không thể gửi tín hiệu "
                            + desc
                            + " tới PID "
                            + pid
                            + ". "
                            + output
            );

        } catch (Exception e) {

            return ProcessActionResult.fail(
                    "Lỗi khi gửi tín hiệu tới PID "
                            + pid
                            + ": "
                            + e.getMessage()
            );
        }
    }

    private List<String> splitCommandLine(
            String cmdLine,
            String exe
    ) {

        List<String> result =
                new ArrayList<>();

        result.add(exe);

        if (
                cmdLine == null
                        || cmdLine.isBlank()
        ) {

            return result;
        }

        String[] parts =
                cmdLine
                        .trim()
                        .split("\\s+");

        /*
         * cmdLine đã chứa executable ở phần đầu,
         * nên bỏ argument đầu tiên.
         */
        for (
                int i = 1;
                i < parts.length;
                i++
        ) {

            result.add(parts[i]);
        }

        return result;
    }
}