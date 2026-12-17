package com.uni.paylink.load;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uni.paylink.security.JwtService;
import com.uni.paylink.security.UserRole;
import com.uni.paylink.support.EmbeddedPostgresServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * NFR-03: 100 payments per second sustained for one minute against the real ElectroCo mock,
 * with more than 6000 distinct customers and bills, and p95 under two seconds.
 *
 * <p>This is an opt-in load test, not part of the default {@code mvn verify} run (Surefire only
 * picks {@code *Test} classes). Run it with ElectroCo's mock on port 9001 (or {@code ELECTROCO_URL})
 * and {@code .\mvnw.cmd -Dtest=LoadTestIT test}. The application is started on a random port
 * against a real PostgreSQL (embedded locally, or {@code SPRING_DATASOURCE_URL} in CI) and
 * payments go through the same HTTP API and security filter as production.
 *
 * <p>Setup writes the 6000 customer identities, wallets and opening TOP_UP ledger rows directly,
 * which keeps setup fast; every payment itself is a normal authenticated HTTP call. Each
 * customer pays one distinct ElectroCo bill once (352.50 EGP including the 2.50 fee), staying
 * below the Basic daily limit and the velocity threshold.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LoadTestIT {

    private static final int TOTAL_PAYMENTS = 6000;
    private static final int RATE_PER_SECOND = 100;
    private static final int WORKER_THREADS = 256;
    private static final long SEED_AMOUNT_CENTS = 50000L;
    private static final String ELECTRICITY_SERVICE = "11000000-0000-0000-0000-000000000001";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final String ELECTROCO_URL = System.getenv().getOrDefault(
            "ELECTROCO_URL", "http://localhost:9001");

    @LocalServerPort
    private int port;

    @Autowired
    private JwtService jwt;

    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        if (!hasExternalDatasource()) {
            registry.add("spring.datasource.url", EmbeddedPostgresServer::jdbcUrl);
            registry.add("spring.datasource.username", () -> "postgres");
            registry.add("spring.datasource.password", () -> "postgres");
        }
        registry.add("billers.electroco.url", () -> ELECTROCO_URL);
    }

    private static boolean hasExternalDatasource() {
        return present(System.getenv("SPRING_DATASOURCE_URL"))
                || present(System.getProperty("spring.datasource.url"));
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    @Test
    void sustainsOneHundredPaymentsPerSecondForOneMinute() throws Exception {
        String runId = Long.toString(System.currentTimeMillis() % 900_000L + 100_000L);
        List<UUID> customers = new ArrayList<>(TOTAL_PAYMENTS);
        seedCustomersAndOpeningBalances(runId, customers);
        List<String> tokens = customers.stream()
                .map(id -> jwt.generateToken(id, UserRole.CUSTOMER))
                .toList();
        List<String> meters = new ArrayList<>(TOTAL_PAYMENTS);
        seedElectroCoBills(runId, meters);

        String baseUrl = "http://localhost:" + port;
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        long[] latenciesNanos = new long[TOTAL_PAYMENTS];
        AtomicInteger successes = new AtomicInteger();
        ConcurrentLinkedQueue<String> errors = new ConcurrentLinkedQueue<>();
        CountDownLatch finished = new CountDownLatch(TOTAL_PAYMENTS);
        ExecutorService workers = Executors.newFixedThreadPool(WORKER_THREADS);
        ScheduledExecutorService dispatcher = Executors.newSingleThreadScheduledExecutor();
        AtomicInteger next = new AtomicInteger();
        long windowStart = System.nanoTime();

        Runnable payNext = () -> {
            int index = next.getAndIncrement();
            if (index >= TOTAL_PAYMENTS) {
                return;
            }
            workers.execute(() -> {
                long start = System.nanoTime();
                try {
                    HttpResponse<String> response = http.send(request(baseUrl, tokens.get(index),
                            meters.get(index), runId, index), HttpResponse.BodyHandlers.ofString());
                    latenciesNanos[index] = System.nanoTime() - start;
                    if (response.statusCode() == 200
                            && response.body().contains("\"status\":\"COMPLETED\"")) {
                        successes.incrementAndGet();
                    } else {
                        errors.add("index=" + index + " HTTP " + response.statusCode() + " "
                                + abbreviate(response.body()));
                    }
                } catch (IOException | InterruptedException failure) {
                    latenciesNanos[index] = System.nanoTime() - start;
                    if (failure instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                    }
                    errors.add("index=" + index + " " + failure.getClass().getSimpleName() + ": "
                            + failure.getMessage());
                } finally {
                    finished.countDown();
                }
            });
        };

        long intervalMillis = 1000L / RATE_PER_SECOND;
        dispatcher.scheduleAtFixedRate(payNext, 0, intervalMillis, TimeUnit.MILLISECONDS);
        boolean allFinished = finished.await(150, TimeUnit.SECONDS);
        long elapsedNanos = System.nanoTime() - windowStart;
        dispatcher.shutdownNow();
        workers.shutdownNow();
        workers.awaitTermination(10, TimeUnit.SECONDS);

        double elapsedSeconds = elapsedNanos / 1_000_000_000.0;
        int failed = errors.size();
        double successRate = 100.0 * successes.get() / TOTAL_PAYMENTS;
        long[] latencyMillis = new long[TOTAL_PAYMENTS];
        for (int i = 0; i < TOTAL_PAYMENTS; i++) {
            latencyMillis[i] = latenciesNanos[i] / 1_000_000L;
        }
        Arrays.sort(latencyMillis);
        long p50 = percentile(latencyMillis, 0.50);
        long p95 = percentile(latencyMillis, 0.95);
        long p99 = percentile(latencyMillis, 0.99);
        long max = latencyMillis[TOTAL_PAYMENTS - 1];
        String report = String.format(Locale.ROOT,
                "{\n  \"runId\": \"%s\",\n  \"offeredRatePerSecond\": %d,\n  \"targetDurationSeconds\": 60,\n"
                        + "  \"totalPayments\": %d,\n  \"successfulPayments\": %d,\n"
                        + "  \"failedPayments\": %d,\n  \"successRatePercent\": %.2f,\n"
                        + "  \"elapsedSeconds\": %.2f,\n  \"latencyMs\": {\"p50\": %d, \"p95\": %d,"
                        + " \"p99\": %d, \"max\": %d},\n  \"errorSamples\": [%s]\n}\n",
                runId, RATE_PER_SECOND, TOTAL_PAYMENTS, successes.get(), failed, successRate,
                elapsedSeconds, p50, p95, p99, max,
                errors.stream().limit(10).map(LoadTestIT::quote).reduce((a, b) -> a + ", " + b)
                        .orElse(""));
        Path reportPath = Path.of("target", "load-test-report.json");
        Files.createDirectories(reportPath.getParent());
        Files.writeString(reportPath, report);
        System.out.println("LOADTEST " + report);

        assertTrue(allFinished, "all payments should finish within 150 seconds");
        assertEquals(TOTAL_PAYMENTS, successes.get(),
                "every payment should complete; failures: " + errors.stream().limit(5).toList());
        assertTrue(elapsedSeconds >= 59.0,
                "the 60 second arrival window should be sustained, elapsed=" + elapsedSeconds);
        assertTrue(p95 < 2000, "p95 must be under 2000 ms but was " + p95 + " ms");
        verifyStoredResults(runId);
    }

    private void seedCustomersAndOpeningBalances(String runId, List<UUID> customers) {
        List<Object[]> userRows = new ArrayList<>(TOTAL_PAYMENTS);
        List<Object[]> walletRows = new ArrayList<>(TOTAL_PAYMENTS);
        List<Object[]> ledgerRows = new ArrayList<>(TOTAL_PAYMENTS);
        for (int i = 0; i < TOTAL_PAYMENTS; i++) {
            UUID userId = UUID.randomUUID();
            UUID walletId = UUID.randomUUID();
            customers.add(userId);
            userRows.add(new Object[] {userId, "Load Customer " + i,
                    "+2010" + runId + String.format("%04d", i % 10000),
                    "load-" + runId + "-" + i + "@example.com",
                    "$2a$10$loadtestseedpasswordhashnotusedforlogin"});
            walletRows.add(new Object[] {walletId, userId});
            ledgerRows.add(new Object[] {walletId, new BigDecimal("500.00"), new BigDecimal("500.00"),
                    BigDecimal.ZERO, "load-topup-" + runId + "-" + i, userId});
        }
        jdbc.batchUpdate("INSERT INTO users (id, user_type, full_name, phone, email, verification_level,"
                + " status, password_hash, created_at, updated_at) VALUES (?::uuid, 'CUSTOMER', ?, ?, ?,"
                + " 'BASIC', 'ACTIVE', ?, now(), now())", userRows);
        jdbc.batchUpdate("INSERT INTO wallets (id, user_id, user_type, currency, created_at)"
                + " VALUES (?::uuid, ?::uuid, 'CUSTOMER', 'EGP', now())", walletRows);
        jdbc.batchUpdate("INSERT INTO ledger_entries (wallet_id, entry_type, amount, available_after,"
                + " held_after, reference, reason, created_by, created_at) VALUES (?::uuid, 'TOP_UP',"
                + " ?, ?, ?, ?, 'Load test opening balance', ?::uuid, now())", ledgerRows);
    }

    private void seedElectroCoBills(String runId, List<String> meters) throws Exception {
        long base = Long.parseLong(runId) * 1_000_000L;
        for (int i = 0; i < TOTAL_PAYMENTS; i++) {
            meters.add(String.format("%010d", base + i));
        }
        HttpClient admin = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            CountDownLatch seeded = new CountDownLatch(TOTAL_PAYMENTS);
            ConcurrentLinkedQueue<String> failures = new ConcurrentLinkedQueue<>();
            for (int i = 0; i < TOTAL_PAYMENTS; i++) {
                String meter = meters.get(i);
                pool.execute(() -> {
                    try {
                        HttpRequest request = HttpRequest.newBuilder(
                                        URI.create(ELECTROCO_URL + "/admin/bills"))
                                .timeout(Duration.ofSeconds(10))
                                .header("Content-Type", "application/json")
                                .POST(HttpRequest.BodyPublishers.ofString(
                                        "{\"meterNumber\":\"" + meter
                                                + "\",\"amountDue\":\"350.00\"}"))
                                .build();
                        HttpResponse<String> response = admin.send(request,
                                HttpResponse.BodyHandlers.ofString());
                        if (response.statusCode() != 200) {
                            failures.add("meter " + meter + " HTTP " + response.statusCode());
                        }
                    } catch (IOException | InterruptedException failure) {
                        if (failure instanceof InterruptedException) {
                            Thread.currentThread().interrupt();
                        }
                        failures.add("meter " + meter + " " + failure.getMessage());
                    } finally {
                        seeded.countDown();
                    }
                });
            }
            assertTrue(seeded.await(120, TimeUnit.SECONDS), "mock bill seeding should finish");
            assertTrue(failures.isEmpty(), "ElectroCo bill seeding failed: "
                    + failures.stream().limit(5).toList());
        } finally {
            pool.shutdownNow();
        }
    }

    private static HttpRequest request(String baseUrl, String token, String meter, String runId,
            int index) {
        String body = "{\"serviceId\":\"" + ELECTRICITY_SERVICE + "\",\"fields\":{\"meterNumber\":\""
                + meter + "\"},\"amount\":350.00}";
        return HttpRequest.newBuilder(URI.create(baseUrl + "/api/payments"))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", "load-" + runId + "-" + index)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }

    private void verifyStoredResults(String runId) {
        Integer completed = jdbc.queryForObject(
                "SELECT count(*) FROM payments WHERE idempotency_key LIKE ? AND status = 'COMPLETED'",
                Integer.class, "load-" + runId + "-%");
        Integer distinctCustomers = jdbc.queryForObject(
                "SELECT count(DISTINCT customer_id) FROM payments WHERE idempotency_key LIKE ?",
                Integer.class, "load-" + runId + "-%");
        Integer distinctBills = jdbc.queryForObject(
                "SELECT count(DISTINCT account_identifier) FROM payments WHERE idempotency_key LIKE ?",
                Integer.class, "load-" + runId + "-%");
        assertEquals(TOTAL_PAYMENTS, completed, "stored completed payments");
        assertEquals(TOTAL_PAYMENTS, distinctCustomers, "distinct paying customers");
        assertEquals(TOTAL_PAYMENTS, distinctBills, "distinct paid bills");
    }

    private static long percentile(long[] sorted, double fraction) {
        int index = (int) Math.ceil(fraction * sorted.length) - 1;
        return sorted[Math.max(0, Math.min(index, sorted.length - 1))];
    }

    private static String abbreviate(String text) {
        return text == null ? "" : text.length() <= 160 ? text : text.substring(0, 160) + "...";
    }

    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", " ").replace("\r", " ") + "\"";
    }
}
