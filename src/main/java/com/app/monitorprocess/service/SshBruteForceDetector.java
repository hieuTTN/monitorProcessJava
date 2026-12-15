package com.app.monitorprocess.service;

import com.app.monitorprocess.models.SshFailedLogin;
import com.app.monitorprocess.models.SshIpStats;

import java.time.Instant;
import java.util.*;

/**
 * Lưu các lần đăng nhập SSH sai theo IP và đánh giá brute-force bằng cửa sổ trượt:
 * một IP bị coi là brute-force khi có từ {@code maxAttempts} lần sai trở lên trong
 * {@code windowSeconds} giây. Chỉ giữ dữ liệu trong bộ nhớ; không đọc file, không gọi hệ thống.
 */
public final class SshBruteForceDetector {

    private static final int MAX_EVENTS = 100_000;
    private static final Comparator<SshFailedLogin> BY_TIME = Comparator.comparing(SshFailedLogin::time);

    /** Sự kiện của từng IP, luôn sắp xếp tăng dần theo thời gian. */
    private final Map<String, List<SshFailedLogin>> byIp = new HashMap<>();
    private final ArrayDeque<SshFailedLogin> insertionOrder = new ArrayDeque<>();
    private final Set<String> seen = new HashSet<>();

    /** Thêm sự kiện mới, bỏ qua sự kiện đã có. Trả về số sự kiện thực sự được thêm. */
    public synchronized int addAll(Collection<SshFailedLogin> events) {
        int added = 0;
        for (SshFailedLogin e : events) {
            if (e == null || e.ip() == null || !seen.add(e.key())) {
                continue;
            }
            List<SshFailedLogin> list = byIp.computeIfAbsent(e.ip(), k -> new ArrayList<>());
            int index = Collections.binarySearch(list, e, BY_TIME);
            index = index < 0 ? -index - 1 : index + 1;
            list.add(index, e);
            insertionOrder.addLast(e);
            added++;
            if (insertionOrder.size() > MAX_EVENTS) {
                remove(insertionOrder.pollFirst());
            }
        }
        return added;
    }

    /** Xóa các sự kiện cũ hơn mốc cho trước. */
    public synchronized int prune(Instant cutoff) {
        int removed = 0;
        Iterator<SshFailedLogin> it = insertionOrder.iterator();
        while (it.hasNext()) {
            SshFailedLogin e = it.next();
            if (e.time().isBefore(cutoff)) {
                it.remove();
                remove(e);
                removed++;
            }
        }
        return removed;
    }

    private void remove(SshFailedLogin e) {
        seen.remove(e.key());
        List<SshFailedLogin> list = byIp.get(e.ip());
        if (list != null) {
            list.remove(e);
            if (list.isEmpty()) {
                byIp.remove(e.ip());
            }
        }
    }

    public synchronized int totalEvents() {
        return insertionOrder.size();
    }

    /**
     * Tính thống kê cho từng IP. Kết quả được tính lại từ dữ liệu gốc mỗi lần gọi nên đổi
     * ngưỡng (số lần / thời gian) có hiệu lực ngay, kể cả với dữ liệu đã đọc trước đó.
     */
    public synchronized List<SshIpStats> analyze(int maxAttempts, long windowSeconds, Instant now) {
        List<SshIpStats> result = new ArrayList<>();
        Instant windowStart = now.minusSeconds(windowSeconds);

        for (Map.Entry<String, List<SshFailedLogin>> entry : byIp.entrySet()) {
            List<SshFailedLogin> list = entry.getValue();
            int n = list.size();

            int lo = 0;
            int maxIn = 0;
            Instant firstBurst = null;
            Instant lastBurst = null;
            for (int hi = 0; hi < n; hi++) {
                Instant start = list.get(hi).time().minusSeconds(windowSeconds);
                while (list.get(lo).time().isBefore(start)) {
                    lo++;
                }
                int count = hi - lo + 1;
                maxIn = Math.max(maxIn, count);
                if (count >= maxAttempts) {
                    if (firstBurst == null) {
                        firstBurst = list.get(hi).time();
                    }
                    lastBurst = list.get(hi).time();
                }
            }

            int inWindow = 0;
            for (int i = n - 1; i >= 0 && !list.get(i).time().isBefore(windowStart); i--) {
                inWindow++;
            }

            SshIpStats.Status status = inWindow >= maxAttempts ? SshIpStats.Status.ACTIVE_ATTACK
                    : lastBurst != null ? SshIpStats.Status.DETECTED
                    : SshIpStats.Status.WATCHING;

            result.add(new SshIpStats(entry.getKey(), n, inWindow, maxIn,
                    list.get(0).time(), list.get(n - 1).time(), firstBurst, lastBurst,
                    usersByFrequency(list), status));
        }

        result.sort(Comparator.comparing(SshIpStats::status)
                .thenComparing(SshIpStats::last, Comparator.reverseOrder()));
        return result;
    }

    private static List<String> usersByFrequency(List<SshFailedLogin> list) {
        Map<String, Integer> freq = new HashMap<>();
        for (SshFailedLogin e : list) {
            freq.merge(e.user(), 1, Integer::sum);
        }
        List<String> users = new ArrayList<>(freq.keySet());
        users.sort(Comparator.<String, Integer>comparing(freq::get).reversed().thenComparing(Comparator.naturalOrder()));
        return users;
    }

    /** Các lần sai của một IP, mới nhất trước. */
    public synchronized List<SshFailedLogin> eventsOf(String ip, int limit) {
        List<SshFailedLogin> list = byIp.get(ip);
        if (list == null) {
            return List.of();
        }
        List<SshFailedLogin> out = new ArrayList<>(Math.min(limit, list.size()));
        for (int i = list.size() - 1; i >= 0 && out.size() < limit; i--) {
            out.add(list.get(i));
        }
        return out;
    }

    /** Các lần sai gần nhất của mọi IP, mới nhất trước. */
    public synchronized List<SshFailedLogin> latest(int limit) {
        List<SshFailedLogin> out = new ArrayList<>(Math.min(limit, insertionOrder.size()));
        Iterator<SshFailedLogin> it = insertionOrder.descendingIterator();
        while (it.hasNext() && out.size() < limit) {
            out.add(it.next());
        }
        out.sort(BY_TIME.reversed());
        return out;
    }
}