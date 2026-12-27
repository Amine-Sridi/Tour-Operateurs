package tn.enit.touroperateur.paiement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/** Scenarios qui completent ContratPaiementTest : saga, reprises, concurrence, entrees limites. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:scenarios;DB_CLOSE_DELAY=-1")
class ScenariosPaiementTest {

    private static final String COMPTES = "/api/v1/comptes";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    private record Reponse(int statut, JsonNode corps) {
        String code() { return corps.path("code").asText(); }
    }

    // ---------- saga ----------

    @Test
    void saga_verifier_debiter_puis_rembourser() throws Exception {
        String numero = creer("1000");
        String reservation = "BK-" + UUID.randomUUID();

        assertTrue(appel("GET", chemin(numero) + "/solde-suffisant?montant=820", null).corps().path("suffisant").asBoolean());
        assertEquals(200, debit(numero, "820", reservation, "debit-" + reservation).statut());
        assertSolde("180", numero);
        // Annulation : le credit compense le debit, avec sa propre cle et la meme reference.
        assertEquals(200, credit(numero, "820", reservation, "credit-" + reservation).statut());
        // L'orchestrateur n'a pas recu la reponse et recommence : aucun second remboursement.
        assertEquals(200, credit(numero, "820", reservation, "credit-" + reservation).statut());
        assertSolde("1000", numero);

        JsonNode ops = operations(numero);
        assertEquals(List.of("CREDIT", "DEBIT", "CREDIT"), types(ops));
        assertEquals(reservation, ops.path(0).path("reference").asText());
        assertEquals(reservation, ops.path(1).path("reference").asText());
    }

    @Test
    void verification_positive_mais_solde_depense_entre_temps() throws Exception {
        String numero = creer("100");
        assertTrue(appel("GET", chemin(numero) + "/solde-suffisant?montant=80", null).corps().path("suffisant").asBoolean());
        assertEquals(200, debit(numero, "50", null, null).statut());
        assertErreur(debit(numero, "80", null, null), 422, "SOLDE_INSUFFISANT");
        assertSolde("50", numero);
    }

    // ---------- idempotence ----------

    @Test
    void une_demande_refusee_n_enregistre_pas_sa_cle() throws Exception {
        String numero = creer("10");
        String cle = UUID.randomUUID().toString();
        assertErreur(debit(numero, "60", null, cle), 422, "SOLDE_INSUFFISANT");
        credit(numero, "100", null, null);
        assertEquals(200, debit(numero, "60", null, cle).statut());
        assertSolde("50", numero);
    }

    @Test
    void la_meme_cle_ne_sert_pas_pour_un_debit_puis_un_credit() throws Exception {
        String numero = creer("100");
        String cle = UUID.randomUUID().toString();
        assertEquals(200, debit(numero, "10", null, cle).statut());
        assertErreur(credit(numero, "10", null, cle), 409, "IDEMPOTENCY_KEY_REUSED");
        assertSolde("90", numero);
    }

    @Test
    void une_cle_vide_ou_trop_longue_est_refusee_avec_400() throws Exception {
        String numero = creer("100");
        assertErreur(debit(numero, "10", null, "k".repeat(101)), 400, "VALIDATION_ERROR");
        assertErreur(debit(numero, "10", null, ""), 400, "VALIDATION_ERROR");
        assertErreur(credit(numero, "10", null, "k".repeat(101)), 400, "VALIDATION_ERROR");
        assertSolde("100", numero);
        assertEquals(200, debit(numero, "10", null, "k".repeat(100)).statut());
    }

    // ---------- concurrence ----------

    @Test
    void apres_un_409_le_perdant_recommence_et_chaque_debit_passe_une_fois() throws Exception {
        String numero = creer("1000");
        List<Callable<Integer>> debits = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String cle = UUID.randomUUID().toString();
            debits.add(() -> {
                int statut = 409;
                for (int essai = 0; essai < 50 && statut == 409; essai++) {
                    statut = debit(numero, "100", null, cle).statut();
                }
                return statut;
            });
        }
        assertTrue(ensemble(debits).stream().allMatch(s -> s == 200));
        assertSolde("200", numero);
        assertEquals(9, operations(numero).size());
    }

    @Test
    void virements_croises_simultanes_ni_500_ni_argent_perdu() throws Exception {
        String a = creer("1000");
        String b = creer("1000");
        List<Callable<Integer>> virements = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            boolean aller = i % 2 == 0;
            virements.add(() -> virement(aller ? a : b, aller ? b : a, "10").statut());
        }
        List<Integer> statuts = ensemble(virements);
        assertTrue(statuts.stream().allMatch(s -> s == 200 || s == 409), "statuts " + statuts);
        assertEquals(0, new BigDecimal("2000").compareTo(solde(a).add(solde(b))));
    }

    @Test
    void creations_simultanees_du_meme_numero_une_seule_reussit() throws Exception {
        String corps = "{\"numero\":\"" + nouveauNumero() + "\",\"soldeInitial\":5}";
        List<Callable<Integer>> creations = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            creations.add(() -> appel("POST", COMPTES, corps).statut());
        }
        List<Integer> statuts = ensemble(creations);
        assertEquals(1, statuts.stream().filter(s -> s == 201).count(), "statuts " + statuts);
        assertEquals(7, statuts.stream().filter(s -> s == 409).count(), "statuts " + statuts);
    }

    // ---------- virement ----------

    @Test
    void virement_vers_un_compte_inconnu_ne_debite_pas_la_source() throws Exception {
        String source = creer("100");
        assertErreur(virement(source, "INCONNU", "40"), 404, "COMPTE_NOT_FOUND");
        assertSolde("100", source);
        assertEquals(1, operations(source).size());
    }

    @Test
    void virement_ecrit_une_operation_sur_chaque_compte() throws Exception {
        String source = creer("100");
        String destination = creer("0");
        assertEquals(200, virement(source, destination, "40").statut());
        assertEquals("VIREMENT_EMIS", operations(source).path(0).path("type").asText());
        assertEquals("VIREMENT_RECU", operations(destination).path(0).path("type").asText());
    }

    // ---------- correction et suppression ----------

    @Test
    void correction_du_solde_refus_et_trace() throws Exception {
        String numero = creer("100");
        assertErreur(appel("PUT", chemin(numero), "{\"solde\":-1}"), 400, "VALIDATION_ERROR");
        assertErreur(appel("PUT", chemin("INCONNU"), "{\"solde\":1}"), 404, "COMPTE_NOT_FOUND");
        assertEquals(200, appel("PUT", chemin(numero), "{\"solde\":70}").statut());
        JsonNode derniere = operations(numero).path(0);
        assertEquals("AJUSTEMENT", derniere.path("type").asText());
        assertEquals(0, new BigDecimal("-30").compareTo(derniere.path("montant").decimalValue()));
    }

    @Test
    void suppression_puis_404() throws Exception {
        String numero = creer("100");
        assertEquals(204, appel("DELETE", chemin(numero), null).statut());
        assertErreur(appel("GET", chemin(numero), null), 404, "COMPTE_NOT_FOUND");
        assertErreur(appel("DELETE", chemin(numero), null), 404, "COMPTE_NOT_FOUND");
    }

    // ---------- entrees limites ----------

    @Test
    void creation_invalide_donne_un_detail_par_champ() throws Exception {
        Reponse r = appel("POST", COMPTES, "{\"numero\":\"minuscule\",\"soldeInitial\":-1}");
        assertErreur(r, 400, "VALIDATION_ERROR");
        assertEquals(List.of("numero", "soldeInitial"),
                List.of(r.corps().path("details").path(0).path("field").asText(),
                        r.corps().path("details").path(1).path("field").asText()));
    }

    @Test
    void montants_interdits_dans_le_debit() throws Exception {
        String numero = creer("100");
        for (String montant : List.of("0", "-1", "1.005", "null", "1E+1000000")) {
            assertErreur(debit(numero, montant, null, null), 400, "VALIDATION_ERROR");
        }
        assertErreur(debit(numero, "1", "r".repeat(51), null), 400, "VALIDATION_ERROR");
        assertSolde("100", numero);
    }

    @Test
    void montants_interdits_dans_la_verification() throws Exception {
        String url = chemin(creer("100")) + "/solde-suffisant?montant=";
        for (String montant : List.of("0", "-1", "100.004", "1E%2B1000000")) {
            assertErreur(appel("GET", url + montant, null), 400, "VALIDATION_ERROR");
        }
        assertErreur(appel("GET", url + "abc", null), 400, "INVALID_PARAMETER");
    }

    @Test
    void depassement_de_la_capacite_du_solde_est_refuse_sans_rien_changer() throws Exception {
        String numero = creer("9999999999999.99");
        assertErreur(credit(numero, "1", null, null), 409, "DATA_INTEGRITY_VIOLATION");
        assertSolde("9999999999999.99", numero);
    }

    // ---------- contrat publie ----------

    @Test
    void openapi_annonce_les_vrais_codes() throws Exception {
        JsonNode paths = appel("GET", "/v3/api-docs", null).corps().path("paths");
        assertEquals(List.of("201", "400", "409"), codes(paths, COMPTES, "post"));
        assertEquals(List.of("200"), codes(paths, COMPTES, "get"));
        assertEquals(List.of("200", "404"), codes(paths, COMPTES + "/{numero}", "get"));
        assertEquals(List.of("200", "400", "404", "409"), codes(paths, COMPTES + "/{numero}", "put"));
        assertEquals(List.of("204", "404", "409"), codes(paths, COMPTES + "/{numero}", "delete"));
        assertEquals(List.of("200", "400", "404", "409", "422"), codes(paths, COMPTES + "/{numero}/debit", "post"));
        assertEquals(List.of("200", "400", "404", "409"), codes(paths, COMPTES + "/{numero}/credit", "post"));
        assertEquals(List.of("200", "400", "404", "409", "422"), codes(paths, COMPTES + "/virement", "post"));
        assertEquals(List.of("200", "400", "404"), codes(paths, COMPTES + "/{numero}/solde-suffisant", "get"));
        assertEquals(List.of("200", "404"), codes(paths, COMPTES + "/{numero}/operations", "get"));
        assertFalse(paths.path(COMPTES).path("post").path("responses").path("201").path("content").isEmpty());
    }

    // ---------- outils ----------

    private static List<String> codes(JsonNode paths, String chemin, String methode) {
        List<String> codes = new ArrayList<>();
        paths.path(chemin).path(methode).path("responses").fieldNames().forEachRemaining(codes::add);
        return codes.stream().sorted().toList();
    }

    private static List<String> types(JsonNode operations) {
        List<String> types = new ArrayList<>();
        operations.forEach(o -> types.add(o.path("type").asText()));
        return types;
    }

    private static List<Integer> ensemble(List<Callable<Integer>> appels) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Integer> statuts = new ArrayList<>();
            for (Future<Integer> f : pool.invokeAll(appels)) {
                statuts.add(f.get());
            }
            return statuts;
        } finally {
            pool.shutdown();
        }
    }

    private static String nouveauNumero() {
        return "S-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
    }

    private static String chemin(String numero) {
        return COMPTES + "/" + numero;
    }

    private String creer(String solde) throws Exception {
        String numero = nouveauNumero();
        assertEquals(201, appel("POST", COMPTES, "{\"numero\":\"" + numero + "\",\"soldeInitial\":" + solde + "}").statut());
        return numero;
    }

    private Reponse debit(String numero, String montant, String reference, String cle) throws Exception {
        return mouvement(numero, "/debit", montant, reference, cle);
    }

    private Reponse credit(String numero, String montant, String reference, String cle) throws Exception {
        return mouvement(numero, "/credit", montant, reference, cle);
    }

    private Reponse mouvement(String numero, String action, String montant, String reference, String cle) throws Exception {
        String corps = "{\"montant\":" + montant + (reference == null ? "" : ",\"reference\":\"" + reference + "\"") + "}";
        return cle == null ? appel("POST", chemin(numero) + action, corps)
                : appel("POST", chemin(numero) + action, corps, "Idempotency-Key", cle);
    }

    private Reponse virement(String source, String destination, String montant) throws Exception {
        return appel("POST", COMPTES + "/virement", "{\"compteSource\":\"" + source + "\",\"compteDestination\":\""
                + destination + "\",\"montant\":" + montant + "}");
    }

    private JsonNode operations(String numero) throws Exception {
        return appel("GET", chemin(numero) + "/operations", null).corps();
    }

    private BigDecimal solde(String numero) throws Exception {
        return appel("GET", chemin(numero), null).corps().path("solde").decimalValue();
    }

    private void assertSolde(String attendu, String numero) throws Exception {
        assertEquals(0, new BigDecimal(attendu).compareTo(solde(numero)), "solde " + solde(numero));
    }

    private static void assertErreur(Reponse r, int statut, String code) {
        assertEquals(statut, r.statut(), r.corps().toString());
        assertEquals(code, r.code(), r.corps().toString());
    }

    private Reponse appel(String methode, String chemin, String corps, String... entetes) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + chemin))
                .header("Content-Type", "application/json")
                .method(methode, corps == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(corps));
        if (entetes.length > 0) {
            b.headers(entetes);
        }
        HttpResponse<String> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return new Reponse(r.statusCode(), JSON.readTree(r.body().isEmpty() ? "{}" : r.body()));
    }
}
