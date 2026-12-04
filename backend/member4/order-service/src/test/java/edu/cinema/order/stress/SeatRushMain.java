package edu.cinema.order.stress;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicLong;

/**
 * HTTP 压测工具（P7-02 / T01）：200 个并发请求竞争同场次 10 个座位（每座 20 个用户）。
 *
 * <p>用法（先启动 local 实例并重启以清空数据）：
 * {@code mvn -Dexec.mainClass=edu.cinema.order.stress.SeatRushMain -Dexec.args="http://127.0.0.1:8080 200 10 20 1" test-compile exec:java}
 *
 * <p>输出：控制台汇总 + evidence/stress-*.json 原始结果（每请求一行）。
 */
public final class SeatRushMain {

    private SeatRushMain() {
    }

    public static void main(String[] args) throws Exception {
        String baseUrl = args.length > 0 ? args[0] : "http://127.0.0.1:8080";
        int requests = args.length > 1 ? Integer.parseInt(args[1]) : 200;
        int seats = args.length > 2 ? Integer.parseInt(args[2]) : 10;
        int usersPerSeat = args.length > 3 ? Integer.parseInt(args[3]) : 20;
        long showtimeId = args.length > 4 ? Long.parseLong(args[4]) : 1;
        long firstSeatId = args.length > 5 ? Long.parseLong(args[5]) : 101;

        ObjectMapper mapper = new ObjectMapper();
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();

        CountDownLatch start = new CountDownLatch(1);
        Map<String, Long> results = new ConcurrentHashMap<>(); // key -> httpStatus/error
        List<String> lines = java.util.Collections.synchronizedList(new ArrayList<>());
        AtomicLong maxLatency = new AtomicLong();
        AtomicLong totalLatency = new AtomicLong();
        long begin = System.currentTimeMillis();

        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < requests; i++) {
            final int idx = i;
            Thread t = new Thread(() -> {
                long seatId = firstSeatId + (idx % seats);
                long userId = 1000 + idx;
                String key = "rush-" + System.currentTimeMillis() + "-" + idx;
                String body = "{\"showtimeId\":" + showtimeId + ",\"seatId\":" + seatId + "}";
                long t0 = System.nanoTime();
                try {
                    start.await();
                    HttpRequest req = HttpRequest.newBuilder()
                            .uri(URI.create(baseUrl + "/api/orders"))
                            .timeout(Duration.ofSeconds(30))
                            .header("Content-Type", "application/json")
                            .header("Idempotency-Key", key)
                            .header("X-Debug-User-Id", String.valueOf(userId))
                            .POST(HttpRequest.BodyPublishers.ofString(body))
                            .build();
                    HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
                    long latency = (System.nanoTime() - t0) / 1_000_000;
                    totalLatency.addAndGet(latency);
                    maxLatency.accumulateAndGet(latency, Math::max);
                    String tag;
                    if (resp.statusCode() == 200 || resp.statusCode() == 201) {
                        JsonNode node = mapper.readTree(resp.body());
                        tag = "success:" + node.path("orderNo").asText();
                    } else {
                        JsonNode node = mapper.readTree(resp.body());
                        tag = resp.statusCode() + ":" + node.path("code").asText();
                    }
                    results.merge(tag, 1L, Long::sum);
                    lines.add(String.format("%d\tseatId=%d\tuserId=%d\tlatencyMs=%d\t%s",
                            idx, seatId, userId, latency, tag));
                } catch (Exception e) {
                    results.merge("exception:" + e.getClass().getSimpleName(), 1L, Long::sum);
                    lines.add(idx + "\tseatId=" + seatId + "\texception\t" + e.getMessage());
                }
            });
            threads.add(t);
            t.start();
        }
        start.countDown();
        for (Thread t : threads) {
            t.join(120_000);
        }
        long wall = System.currentTimeMillis() - begin;

        // 汇总
        StringBuilder summary = new StringBuilder();
        summary.append("=== SeatRush stress result ===\n");
        summary.append("time=").append(LocalDateTime.now()).append('\n');
        summary.append("target=").append(baseUrl).append('\n');
        summary.append("requests=").append(requests).append(" seats=").append(seats)
                .append(" usersPerSeat=").append(usersPerSeat).append('\n');
        summary.append("wallClockMs=").append(wall)
                .append(" avgLatencyMs=").append(totalLatency.get() / Math.max(requests, 1))
                .append(" maxLatencyMs=").append(maxLatency.get()).append('\n');
        results.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e ->
                summary.append("result ").append(e.getKey()).append(" = ").append(e.getValue()).append('\n'));
        System.out.println(summary);

        Path evidence = Path.of("evidence");
        Files.createDirectories(evidence);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path file = evidence.resolve("stress-" + stamp + ".txt");
        StringBuilder out = new StringBuilder(summary);
        lines.forEach(l -> out.append(l).append('\n'));
        Files.writeString(file, out);
        System.out.println("raw data written to " + file.toAbsolutePath());
    }
}
