package tn.enit.touroperateur.hotel;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Contract between hotel and the tour orchestrator. Do not change this file: change the service until it passes. */
class ContratHotelTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static ConfigurableApplicationContext app;
    private static String base;

    private record Rep(int status, JsonNode body, HttpResponse<String> raw) {
        String code() { return body.path("code").asText(); }
    }

    @BeforeAll
    static void start() {
        app = SpringApplication.run(HotelServiceApplication.class, "--server.port=0",
                "--spring.datasource.url=jdbc:h2:mem:contrat;DB_CLOSE_DELAY=-1");
        base = "http://localhost:" + app.getEnvironment().getProperty("local.server.port");
    }

    @AfterAll
    static void stop() {
        app.close();
    }

    private static Rep call(String method, String path, String body, String... headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (headers.length > 0) {
            b.headers(headers);
        }
        HttpResponse<String> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return new Rep(r.statusCode(), JSON.readTree(r.body().isEmpty() ? "{}" : r.body()), r);
    }

    private static String[] key(String k) {
        return new String[]{"Idempotency-Key", k};
    }

    private static void expectError(Rep r, int status, String code) {
        assertEquals(status, r.status(), r.body().toString());
        assertEquals(code, r.code(), r.body().toString());
        for (String field : List.of("timestamp", "status", "error", "code", "message", "path", "details")) {
            assertTrue(r.body().has(field), "missing field " + field);
        }
    }

    /** Sends the same call n times at once and returns the status codes. */
    private static List<Integer> together(int n, java.util.function.IntFunction<String[]> headers,
                                          String path, String body) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            List<Future<Rep>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                String[] h = headers.apply(i);
                futures.add(pool.submit(() -> call("POST", path, body, h)));
            }
            List<Integer> codes = new ArrayList<>();
            for (Future<Rep> f : futures) {
                codes.add(f.get().status());
            }
            return codes;
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void healthAndCorrelation() throws Exception {
        assertEquals("UP", call("GET", "/health/live", null).body().path("status").asText());
        assertEquals("UP", call("GET", "/health/ready", null).body().path("status").asText());
        Rep r = call("GET", "/health/live", null, "X-Correlation-Id", "contrat-12345");
        assertEquals("contrat-12345", r.raw().headers().firstValue("X-Correlation-Id").orElse(""));
        String replaced = call("GET", "/health/live", null, "X-Correlation-Id", "bad id!")
                .raw().headers().firstValue("X-Correlation-Id").orElse("");
        assertTrue(replaced.length() >= 8 && !replaced.contains(" "), "an invalid id must be replaced");
    }

    @Test
    void unknownUrlIs404AndWrongMethodIs405() throws Exception {
        assertEquals(404, call("GET", "/api/v1/nothing-here", null).status());
        assertEquals(405, call("DELETE", "/api/v1/chambres", null).status());
    }

    private static final java.util.concurrent.atomic.AtomicInteger SEQ = new java.util.concurrent.atomic.AtomicInteger();

    private static String create(int rooms) throws Exception {
        String type = "TEST_" + (char) ('A' + SEQ.getAndIncrement());
        Rep r = call("POST", "/api/v1/chambres", "{\"type\":\"" + type + "\",\"capacite\":2,\"nombreDisponible\":"
                + rooms + ",\"prix\":100}");
        assertEquals(201, r.status(), r.body().toString());
        return "/api/v1/chambres/" + r.body().path("id").asLong();
    }

    private static int rooms(String chambre) throws Exception {
        return call("GET", chambre, null).body().path("nombreDisponible").asInt();
    }

    @Test
    void sameKeyIsAppliedOnce() throws Exception {
        String chambre = create(5);
        String k = UUID.randomUUID().toString();
        String body = "{\"nombreChambres\":2,\"nombrePersonnes\":4}";
        assertEquals(200, call("POST", chambre + "/reserver", body, key(k)).status());
        assertEquals(200, call("POST", chambre + "/reserver", body, key(k)).status());
        assertEquals(3, rooms(chambre));
        expectError(call("POST", chambre + "/reserver", "{\"nombreChambres\":1}", key(k)), 409, "IDEMPOTENCY_KEY_REUSED");
        String k2 = UUID.randomUUID().toString();
        call("POST", chambre + "/liberer", "{\"nombreChambres\":2}", key(k2));
        call("POST", chambre + "/liberer", "{\"nombreChambres\":2}", key(k2));
        assertEquals(5, rooms(chambre));
    }

    @Test
    void refusedRequestDoesNotUseTheKey() throws Exception {
        String chambre = create(1);
        String k = UUID.randomUUID().toString();
        expectError(call("POST", chambre + "/reserver", "{\"nombreChambres\":2}", key(k)), 422, "CHAMBRES_INDISPONIBLES");
        call("POST", chambre + "/liberer", "{\"nombreChambres\":1}");
        assertEquals(200, call("POST", chambre + "/reserver", "{\"nombreChambres\":2}", key(k)).status());
        assertEquals(0, rooms(chambre));
    }

    @Test
    void simultaneousBookingsNeverOversell() throws Exception {
        String chambre = create(3);
        List<Integer> codes = together(12, i -> key(UUID.randomUUID().toString()), chambre + "/reserver", "{\"nombreChambres\":1}");
        long ok = codes.stream().filter(c -> c == 200).count();
        assertTrue(codes.stream().allMatch(c -> c == 200 || c == 409 || c == 422), "codes " + codes);
        assertEquals(3 - (int) ok, rooms(chambre));
        String other = create(10);
        String k = UUID.randomUUID().toString();
        List<Integer> same = together(6, i -> key(k), other + "/reserver", "{\"nombreChambres\":1}");
        assertTrue(same.stream().allMatch(c -> c == 200 || c == 409), "codes " + same);
        assertEquals(9, rooms(other));
    }

    @Test
    void existingBehaviourIsUnchanged() throws Exception {
        String chambre = create(5);
        assertEquals(200, call("POST", chambre + "/reserver", "{\"nombreChambres\":2}").status());
        assertEquals(200, call("POST", chambre + "/liberer", "{\"nombreChambres\":2}").status());
        assertEquals(5, rooms(chambre));
        expectError(call("GET", "/api/v1/chambres/99999", null), 404, "CHAMBRE_NOT_FOUND");
        expectError(call("POST", chambre + "/reserver", "{\"nombreChambres\":1,\"nombrePersonnes\":3}"), 422, "CAPACITE_INSUFFISANTE");
        expectError(call("POST", chambre + "/reserver", "{\"nombreChambres\":0}"), 400, "VALIDATION_ERROR");
    }
}
