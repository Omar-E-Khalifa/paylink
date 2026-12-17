package com.uni.paylink.mock.common;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Small HTTP server shared by the three mocks. Adds the /admin endpoints every mock has:
 * mode (fail on purpose), reset, settlement file and stats. Delay and "down" apply only to
 * the biller endpoints, never to /admin.
 */
public final class MockServer {

    /** {@code headers} has lower-case names, one value each. */
    public record Request(String method, String path, Map<String, String> query, String body,
                          List<String> params, Map<String, String> headers) {
        public String param(int i) {
            return params.get(i);
        }

        public String header(String name) {
            return headers.get(name.toLowerCase(Locale.ROOT));
        }
    }

    public record Response(int status, String contentType, String body) {
        public static Response json(int status, String body) {
            return new Response(status, "application/json", body);
        }

        public static Response xml(int status, String body) {
            return new Response(status, "text/xml; charset=utf-8", body);
        }

        public static Response text(int status, String body) {
            return new Response(status, "text/plain; charset=utf-8", body);
        }
    }

    @FunctionalInterface
    public interface Handler {
        Response handle(Request request) throws Exception;
    }

    private record Route(String method, Pattern path, Handler handler) {
    }

    private final String name;
    private final int port;
    private final Mode mode;
    private final LongSupplier normalDelayMs;
    private final Settlement settlement = new Settlement();
    private final AtomicInteger payRequests = new AtomicInteger();
    private final List<Route> routes = new CopyOnWriteArrayList<>();
    private final List<Runnable> resetHooks = new CopyOnWriteArrayList<>();
    private final AtomicInteger injected = new AtomicInteger();

    public MockServer(String name, int port, Set<String> failureCodes, boolean asyncCallbacks,
                      LongSupplier normalDelayMs) {
        this.name = name;
        this.port = port;
        this.mode = new Mode(failureCodes, asyncCallbacks);
        this.normalDelayMs = normalDelayMs;
        registerAdmin();
    }

    public Mode mode() {
        return mode;
    }

    public Settlement settlement() {
        return settlement;
    }

    /** Call once per payment request received, duplicates included (hard case 1 checks this). */
    public void countPayRequest() {
        payRequests.incrementAndGet();
    }

    public void onReset(Runnable hook) {
        resetHooks.add(hook);
    }

    public MockServer route(String method, String pathRegex, Handler handler) {
        routes.add(new Route(method, Pattern.compile(pathRegex), handler));
        return this;
    }

    public void start() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", this::dispatch);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        log("listening on port " + port);
    }

    public void log(String message) {
        System.out.println(Instant.now() + " [" + name + "] " + message);
    }

    public static String required(Map<String, String> fields, String key) {
        String v = fields.get(key);
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException("Missing field " + key);
        }
        return v.trim();
    }

    private void dispatch(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        Response response;
        try {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            boolean admin = path.startsWith("/admin");
            if (!admin && mode.isDown()) {
                response = Response.json(503, Json.obj("error", "SERVICE_UNAVAILABLE",
                        "message", name + " is down (admin mode)"));
            } else {
                if (!admin) {
                    long delay = mode.delayMs() >= 0 ? mode.delayMs() : normalDelayMs.getAsLong();
                    Thread.sleep(delay);
                }
                response = route(method, path, query(exchange.getRequestURI().getRawQuery()), body,
                        headers(exchange));
            }
        } catch (IllegalArgumentException e) {
            response = Response.json(400, Json.obj("error", "BAD_REQUEST", "message", e.getMessage()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            response = Response.json(500, Json.obj("error", "INTERRUPTED"));
        } catch (Exception e) {
            response = Response.json(500, Json.obj("error", "INTERNAL", "message", e.toString()));
        }
        log(method + " " + path + " -> " + response.status());
        try {
            byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", response.contentType());
            exchange.sendResponseHeaders(response.status(), bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        } catch (IOException e) {
            // Caller gave up (e.g. PayLink's 10 s timeout). The work above is already done,
            // which is exactly what a real biller does: it may have taken the money anyway.
            log("caller left before the answer was sent: " + method + " " + path);
        } finally {
            exchange.close();
        }
    }

    private static Map<String, String> headers(HttpExchange exchange) {
        Map<String, String> headers = new HashMap<>();
        exchange.getRequestHeaders().forEach((name, values) -> {
            if (!values.isEmpty()) {
                headers.put(name.toLowerCase(Locale.ROOT), values.get(0));
            }
        });
        return headers;
    }

    private Response route(String method, String path, Map<String, String> query, String body,
                           Map<String, String> headers) throws Exception {
        boolean pathKnown = false;
        for (Route r : routes) {
            Matcher m = r.path().matcher(path);
            if (!m.matches()) {
                continue;
            }
            pathKnown = true;
            if (!r.method().equals(method)) {
                continue;
            }
            List<String> params = new ArrayList<>();
            for (int i = 1; i <= m.groupCount(); i++) {
                params.add(m.group(i));
            }
            return r.handler().handle(new Request(method, path, query, body, params, headers));
        }
        return pathKnown
                ? Response.json(405, Json.obj("error", "METHOD_NOT_ALLOWED"))
                : Response.json(404, Json.obj("error", "NO_SUCH_ENDPOINT", "path", path));
    }

    private void registerAdmin() {
        route("GET", "/admin/mode", r -> Response.json(200, mode.toJson()));
        route("POST", "/admin/mode", r -> {
            mode.update(Json.parse(r.body()));
            log("mode changed: " + mode.toJson());
            return Response.json(200, mode.toJson());
        });
        route("POST", "/admin/reset", r -> {
            mode.reset();
            settlement.clear();
            payRequests.set(0);
            resetHooks.forEach(Runnable::run);
            log("reset");
            return Response.json(200, Json.obj("reset", true));
        });
        route("GET", "/admin/settlement", r -> Response.text(200, settlement.csv()));
        // Adds a line PayLink may not have (hard case 7: settlement lists a payment PayLink has as Failed).
        route("POST", "/admin/settlement", r -> {
            Map<String, String> f = Json.parse(r.body());
            String ref = required(f, "reference");
            BigDecimal amount = Amounts.parse(f.get("amount"), "amount");
            String billerRef = f.getOrDefault("billerReference", "INJECTED-" + injected.incrementAndGet());
            settlement.add(new Settlement.Line(ref, billerRef, required(f, "account"), amount, Instant.now()));
            return Response.json(201, Json.obj("added", ref));
        });
        route("GET", "/admin/stats", r -> Response.json(200,
                Json.obj("payRequests", payRequests.get(), "settled", settlement.size())));
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            String k = eq < 0 ? pair : pair.substring(0, eq);
            String v = eq < 0 ? "" : pair.substring(eq + 1);
            out.put(URLDecoder.decode(k, StandardCharsets.UTF_8), URLDecoder.decode(v, StandardCharsets.UTF_8));
        }
        return out;
    }
}
