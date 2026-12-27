package tn.enit.touroperateur.vols;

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

/** Contract between vols and the tour orchestrator. Do not change this file: change the service until it passes. */
class ContratVolsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static ConfigurableApplicationContext app;
    private static String base;

    private record Rep(int status, JsonNode body, HttpResponse<String> raw) {
        String code() { return body.path("code").asText(); }
    }

    @BeforeAll
    static void start() {
        app = SpringApplication.run(VolsApplication.class, "--server.port=0",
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
        assertEquals(405, call("DELETE", "/api/v1/vols", null).status());
    }

    private static String create(int seats) throws Exception {
        String numero = "T" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        Rep r = call("POST", "/api/v1/vols",
                "{\"numero\":\"" + numero + "\",\"nombreSiegesDisponibles\":" + seats + ",\"prix\":100.50}");
        assertEquals(201, r.status(), r.body().toString());
        return "/api/v1/vols/" + numero;
    }

    private static int seats(String vol) throws Exception {
        return call("GET", vol, null).body().path("nombreSiegesDisponibles").asInt();
    }

    @Test
    void availability() throws Exception {
        String vol = create(5);
        JsonNode yes = call("GET", vol + "/disponibilite?sieges=3", null).body();
        assertTrue(yes.path("disponible").asBoolean());
        assertEquals(3, yes.path("nombreDemande").asInt());
        assertEquals(5, yes.path("nombreDisponible").asInt());
        assertEquals(0, yes.path("prixTotal").decimalValue().compareTo(new java.math.BigDecimal("301.50")));
        Rep no = call("GET", vol + "/disponibilite?sieges=6", null);
        assertEquals(200, no.status());
        assertEquals("false", no.body().path("disponible").asText());
    }

    @Test
    void reserveThenRelease() throws Exception {
        String vol = create(5);
        Rep r = call("POST", vol + "/reserver", "{\"nombreSieges\":2}");
        assertEquals(200, r.status());
        assertEquals(3, r.body().path("nombreSiegesDisponibles").asInt());
        assertEquals(200, call("POST", vol + "/liberer", "{\"nombreSieges\":2}").status());
        assertEquals(5, seats(vol));
    }

    @Test
    void sameKeyIsAppliedOnce() throws Exception {
        String vol = create(5);
        String k = UUID.randomUUID().toString();
        assertEquals(200, call("POST", vol + "/reserver", "{\"nombreSieges\":2}", key(k)).status());
        assertEquals(200, call("POST", vol + "/reserver", "{\"nombreSieges\":2}", key(k)).status());
        assertEquals(3, seats(vol));
        expectError(call("POST", vol + "/reserver", "{\"nombreSieges\":1}", key(k)), 409, "IDEMPOTENCY_KEY_REUSED");
        String k2 = UUID.randomUUID().toString();
        call("POST", vol + "/liberer", "{\"nombreSieges\":2}", key(k2));
        call("POST", vol + "/liberer", "{\"nombreSieges\":2}", key(k2));
        assertEquals(5, seats(vol));
    }

    @Test
    void refusedRequestDoesNotUseTheKey() throws Exception {
        String vol = create(1);
        String k = UUID.randomUUID().toString();
        expectError(call("POST", vol + "/reserver", "{\"nombreSieges\":2}", key(k)), 422, "SIEGES_INSUFFISANTS");
        assertEquals(1, seats(vol));
        call("POST", vol + "/liberer", "{\"nombreSieges\":1}");
        assertEquals(200, call("POST", vol + "/reserver", "{\"nombreSieges\":2}", key(k)).status());
        assertEquals(0, seats(vol));
    }

    @Test
    void simultaneousBookingsNeverOversell() throws Exception {
        String vol = create(3);
        List<Integer> codes = together(12, i -> key(UUID.randomUUID().toString()), vol + "/reserver", "{\"nombreSieges\":1}");
        long ok = codes.stream().filter(c -> c == 200).count();
        assertTrue(codes.stream().allMatch(c -> c == 200 || c == 409 || c == 422), "codes " + codes);
        assertEquals(3 - (int) ok, seats(vol));
        String k = UUID.randomUUID().toString();
        String other = create(10);
        List<Integer> same = together(6, i -> key(k), other + "/reserver", "{\"nombreSieges\":1}");
        assertTrue(same.stream().allMatch(c -> c == 200 || c == 409), "codes " + same);
        assertEquals(9, seats(other));
    }

    @Test
    void errors() throws Exception {
        expectError(call("GET", "/api/v1/vols/XX999", null), 404, "VOL_NOT_FOUND");
        expectError(call("GET", "/api/v1/vols/XX999/disponibilite?sieges=1", null), 404, "VOL_NOT_FOUND");
        expectError(call("POST", "/api/v1/vols/XX999/reserver", "{\"nombreSieges\":1}"), 404, "VOL_NOT_FOUND");
        expectError(call("DELETE", "/api/v1/vols/XX999", null), 404, "VOL_NOT_FOUND");
        String vol = create(1);
        expectError(call("POST", "/api/v1/vols", "{\"numero\":\"" + vol.substring(vol.lastIndexOf('/') + 1)
                + "\",\"nombreSiegesDisponibles\":1,\"prix\":1}"), 409, "VOL_ALREADY_EXISTS");
        expectError(call("POST", vol + "/reserver", "{\"nombreSieges\":0}"), 400, "VALIDATION_ERROR");
        expectError(call("POST", vol + "/reserver", "{\"nombreSieges\":"), 400, "MALFORMED_REQUEST");
        expectError(call("GET", vol + "/disponibilite?sieges=0", null), 400, "VALIDATION_ERROR");
        expectError(call("GET", vol + "/disponibilite", null), 400, "MISSING_PARAMETER");
        expectError(call("GET", vol + "/disponibilite?sieges=abc", null), 400, "INVALID_PARAMETER");
    }

    @Test
    void crudStillWorks() throws Exception {
        String vol = create(4);
        assertEquals(200, call("PUT", vol, "{\"nombreSiegesDisponibles\":9,\"prix\":80}").status());
        assertEquals(9, seats(vol));
        assertTrue(call("GET", "/api/v1/vols?siegesMin=100", null).body().size() >= 1, "TU712 has 150 seats");
        assertEquals(204, call("DELETE", vol, null).status());
        assertEquals(404, call("GET", vol, null).status());
    }
}
