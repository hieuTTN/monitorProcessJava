package com.app.monitorprocess.service;

import com.app.monitorprocess.models.ExecGuardSuggestion;
import com.app.monitorprocess.util.JsonUtil;
import com.app.monitorprocess.utils.AppPaths;

import java.io.IOException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Lưu các executable được gặp khi ExecGuard chạy ở chế độ Log-only.
 * Một đường dẫn chỉ chiếm một dòng và tăng SeenCount qua mỗi lần gặp.
 */
public class ExecGuardSuggestionService {

    private static final String FILE_NAME = "execguard_suggestions.json";

    private final Path filePath;
    private final List<ExecGuardSuggestion> suggestions = new CopyOnWriteArrayList<>();

    public ExecGuardSuggestionService() {
        this(Path.of(AppPaths.dataFile(FILE_NAME)));
    }

    public ExecGuardSuggestionService(Path filePath) {
        this.filePath = Objects.requireNonNull(filePath, "filePath");
        reload();
    }

    public synchronized void reload() {
        try {
            List<ExecGuardSuggestion> loaded = JsonUtil.readList(filePath.toString(), ExecGuardSuggestion.class);
            suggestions.clear();
            if (loaded != null) {
                loaded.stream().filter(Objects::nonNull).forEach(this::normaliseAndAdd);
            }
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Không thể đọc danh sách ứng viên: " + filePath, e);
        }
    }

    public synchronized ExecGuardSuggestion record(String exePath, String processName) {
        String path = exePath == null ? "" : exePath.trim();
        ExecGuardSuggestion existing = suggestions.stream()
                .filter(item -> Objects.equals(item.getExePath(), path))
                .findFirst()
                .orElse(null);
        OffsetDateTime now = OffsetDateTime.now();
        if (existing == null) {
            existing = new ExecGuardSuggestion();
            existing.setExePath(path);
            existing.setProcessName(WhitelistService.basename(processName));
            existing.setSeenCount(1);
            existing.setFirstSeenAt(now);
            existing.setLastSeenAt(now);
            suggestions.add(existing);
        } else {
            existing.setSeenCount(existing.getSeenCount() + 1);
            existing.setLastSeenAt(now);
            if (existing.getProcessName() == null || existing.getProcessName().isBlank()) {
                existing.setProcessName(WhitelistService.basename(processName));
            }
        }
        save();
        return copy(existing);
    }

    public synchronized List<ExecGuardSuggestion> getSuggestions() {
        return suggestions.stream()
                .map(ExecGuardSuggestionService::copy)
                .sorted(Comparator.comparing(ExecGuardSuggestion::getLastSeenAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    public synchronized void remove(ExecGuardSuggestion selected) {
        if (selected == null) {
            return;
        }
        suggestions.removeIf(item -> Objects.equals(item.getExePath(), selected.getExePath()));
        save();
    }

    public synchronized void clear() {
        suggestions.clear();
        save();
    }

    public Path getFilePath() {
        return filePath;
    }

    private void normaliseAndAdd(ExecGuardSuggestion input) {
        ExecGuardSuggestion item = copy(input);
        if (item.getExePath() == null) {
            item.setExePath("");
        }
        if (item.getProcessName() == null) {
            item.setProcessName("");
        }
        if (item.getSeenCount() < 1) {
            item.setSeenCount(1);
        }
        suggestions.removeIf(existing -> Objects.equals(existing.getExePath(), item.getExePath()));
        suggestions.add(item);
    }

    private void save() {
        try {
            JsonUtil.writeValue(filePath.toString(), new ArrayList<>(suggestions));
        } catch (IOException e) {
            throw new IllegalStateException("Không thể ghi danh sách ứng viên: " + filePath, e);
        }
    }

    private static ExecGuardSuggestion copy(ExecGuardSuggestion source) {
        ExecGuardSuggestion copy = new ExecGuardSuggestion();
        copy.setExePath(source.getExePath());
        copy.setProcessName(source.getProcessName());
        copy.setSeenCount(source.getSeenCount());
        copy.setFirstSeenAt(source.getFirstSeenAt());
        copy.setLastSeenAt(source.getLastSeenAt());
        return copy;
    }
}