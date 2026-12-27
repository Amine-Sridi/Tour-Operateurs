package tn.enit.touroperateur.paiement;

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

/** Contract between paiement and the tour orchestrator. Do not change this file: change the service until it passes. */
class ContratPaiementTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static ConfigurableApplicationContext app;
    private static String base;

    private record Rep(int status, JsonNode body, HttpResponse<String> raw) {
        String code() { return body.path("code").asText(); }
    }

    @BeforeAll
    static void start() {
        app = SpringApplication.run(PaiementServiceApplication.class, "--server.port=0",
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
        assertEquals(405, call("DELETE", "/api/v1/comptes", null).status());
    }

    private static String create(String balance) throws Exception {
        String numero = "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Rep r = call("POST", "/api/v1/comptes", "{\"numero\":\"" + numero + "\",\"soldeInitial\":" + balance + "}");
        assertEquals(201, r.status(), r.body().toString());
        return "/api/v1/comptes/" + numero;
    }

    private static void expectBalance(String expected, String compte) throws Exception {
        java.math.BigDecimal solde = call("GET", compte, null).body().path("solde").decimalValue();
        assertTrue(new java.math.BigDecimal(expected).compareTo(solde) == 0, "expected " + expected + ", was " + solde);
    }

    @Test
    void defaultPortIs8081() throws Exception {
        try (java.io.InputStream in = getClass().getResourceAsStream("/application.yml")) {
            assertTrue(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).contains("port: 8081"),
                    "server.port must be 8081");
        }
    }

    @Test
    void debitThenCredit() throws Exception {
        String compte = create("500");
        assertEquals(200, call("POST", compte + "/debit", "{\"montant\":120.50,\"reference\":\"BK-1\"}").status());
        expectBalance("379.50", compte);
        assertEquals(200, call("POST", compte + "/credit", "{\"montant\":120.50,\"reference\":\"BK-1\"}").status());
        expectBalance("500", compte);
        assertEquals("BK-1", call("GET", compte + "/operations", null).body().path(0).path("reference").asText());
    }

    @Test
    void debitNeverGoesBelowZero() throws Exception {
        String compte = create("100");
        expectError(call("POST", compte + "/debit", "{\"montant\":100.01}"), 422, "SOLDE_INSUFFISANT");
        expectBalance("100", compte);
        assertEquals(200, call("POST", compte + "/debit", "{\"montant\":100}").status());
        expectBalance("0", compte);
    }

    @Test
    void sameKeyIsAppliedOnce() throws Exception {
        String compte = create("100");
        String k = UUID.randomUUID().toString();
        assertEquals(200, call("POST", compte + "/debit", "{\"montant\":60}", key(k)).status());
        // The balance is now 40: a replay must still answer 200, not 422.
        assertEquals(200, call("POST", compte + "/debit", "{\"montant\":60}", key(k)).status());
        expectBalance("40", compte);
        assertEquals(2, call("GET", compte + "/operations", null).body().size());
        expectError(call("POST", compte + "/debit", "{\"montant\":10}", key(k)), 409, "IDEMPOTENCY_KEY_REUSED");
        String k2 = UUID.randomUUID().toString();
        call("POST", compte + "/credit", "{\"montant\":60}", key(k2));
        call("POST", compte + "/credit", "{\"montant\":60}", key(k2));
        expectBalance("100", compte);
    }

    @Test
    void simultaneousDebitsNeverOverdraw() throws Exception {
        String compte = create("300");
        List<Integer> codes = together(12, i -> key(UUID.randomUUID().toString()), compte + "/debit", "{\"montant\":100}");
        long ok = codes.stream().filter(c -> c == 200).count();
        assertTrue(codes.stream().allMatch(c -> c == 200 || c == 409 || c == 422), "codes " + codes);
        expectBalance(String.valueOf(300 - 100 * ok), compte);
        String other = create("300");
        String k = UUID.randomUUID().toString();
        List<Integer> same = together(6, i -> key(k), other + "/debit", "{\"montant\":100}");
        assertTrue(same.stream().allMatch(c -> c == 200 || c == 409), "codes " + same);
        expectBalance("200", other);
    }

    @Test
    void balanceCheck() throws Exception {
        String compte = create("100");
        assertEquals("true", call("GET", compte + "/solde-suffisant?montant=100", null).body().path("suffisant").asText());
        Rep no = call("GET", compte + "/solde-suffisant?montant=100.01", null);
        assertEquals(200, no.status());
        assertEquals("false", no.body().path("suffisant").asText());
    }

    @Test
    void transfer() throws Exception {
        String a = create("100");
        String b = create("0");
        String na = a.substring(a.lastIndexOf('/') + 1);
        String nb = b.substring(b.lastIndexOf('/') + 1);
        String body = "{\"compteSource\":\"" + na + "\",\"compteDestination\":\"" + nb + "\",\"montant\":70}";
        assertEquals(200, call("POST", "/api/v1/comptes/virement", body).status());
        expectBalance("30", a);
        expectBalance("70", b);
        expectError(call("POST", "/api/v1/comptes/virement", body), 422, "SOLDE_INSUFFISANT");
        expectError(call("POST", "/api/v1/comptes/virement", body.replace(nb, na)), 422, "VIREMENT_MEME_COMPTE");
    }

    @Test
    void errors() throws Exception {
        expectError(call("GET", "/api/v1/comptes/NOPE", null), 404, "COMPTE_NOT_FOUND");
        expectError(call("GET", "/api/v1/comptes/NOPE/operations", null), 404, "COMPTE_NOT_FOUND");
        expectError(call("GET", "/api/v1/comptes/NOPE/solde-suffisant?montant=1", null), 404, "COMPTE_NOT_FOUND");
        expectError(call("POST", "/api/v1/comptes/NOPE/debit", "{\"montant\":1}"), 404, "COMPTE_NOT_FOUND");
        expectError(call("POST", "/api/v1/comptes", "{\"numero\":\"CPT-0001\",\"soldeInitial\":1}"), 409, "COMPTE_ALREADY_EXISTS");
        expectError(call("POST", "/api/v1/comptes/CPT-0001/debit", "{\"montant\":-5}"), 400, "VALIDATION_ERROR");
        expectError(call("POST", "/api/v1/comptes/CPT-0001/debit", "{\"montant\":"), 400, "MALFORMED_REQUEST");
        expectError(call("GET", "/api/v1/comptes/CPT-0001/solde-suffisant", null), 400, "MISSING_PARAMETER");
    }
}
