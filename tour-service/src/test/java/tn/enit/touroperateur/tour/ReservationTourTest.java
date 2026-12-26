package tn.enit.touroperateur.tour;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import tn.enit.touroperateur.tour.FauxParticipant.Panne;
import tn.enit.touroperateur.tour.client.Participants;
import tn.enit.touroperateur.tour.client.ServiceIndisponibleException;
import tn.enit.touroperateur.tour.entity.Reservation;
import tn.enit.touroperateur.tour.entity.StatutEtape;
import tn.enit.touroperateur.tour.entity.TypeEtape;
import tn.enit.touroperateur.tour.saga.JournalSaga;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * La saga de bout en bout, par HTTP, avec de faux participants que l'on met en panne.
 * Invariant vérifié partout : à l'état final, soit tout est réservé et payé, soit tout est comme avant.
 */
class ReservationTourTest {

    private static final int SIEGES = 10;
    private static final int CHAMBRES = 5;
    private static final int SOLDE = 1000;
    /** 2 sièges à 100 et 1 chambre à 150. */
    private static final int PRIX = 350;
    private static final String DEMANDE = "{\"compte\":\"CPT-0001\",\"vol\":\"TU712\",\"nombreSieges\":2,"
            + "\"chambreId\":2,\"nombreChambres\":1,\"nombrePersonnes\":2}";

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static FauxParticipant vols;
    private static FauxParticipant hotel;
    private static FauxParticipant paiement;
    private static Path dossier;
    private static ConfigurableApplicationContext app;
    private static String jeton;

    private record Rep(int statut, JsonNode corps, HttpResponse<String> brute) {
        String entete(String nom) { return brute.headers().firstValue(nom).orElse(""); }
    }

    @BeforeAll
    static void demarrer() throws Exception {
        vols = new FauxParticipant(100);
        hotel = new FauxParticipant(150);
        paiement = new FauxParticipant(0);
        dossier = Files.createTempDirectory("tour-test");
        lancerApplication();
    }

    @AfterAll
    static void arreter() {
        app.close();
        vols.arreter();
        hotel.arreter();
        paiement.arreter();
    }

    private static void lancerApplication() throws Exception {
        app = SpringApplication.run(TourServiceApplication.class, "--server.port=0",
                "--spring.datasource.url=jdbc:h2:file:" + dossier.resolve("tour").toString().replace('\\', '/'),
                "--tour.services.vols.url=" + vols.url(), "--tour.services.hotel.url=" + hotel.url(),
                "--tour.services.paiement.url=" + paiement.url(),
                "--tour.securite.secret=secret-de-test-secret-de-test-secret",
                "--tour.resilience.delai-reponse-ms=300", "--tour.resilience.attente-initiale-ms=20",
                "--tour.resilience.disjoncteur-ouverture-ms=400", "--tour.limite.reservations-par-seconde=30",
                "--tour.reprise.intervalle-ms=200", "--tour.reprise.attente-initiale-ms=300",
                "--tour.reprise.verrou-ms=1500");
        jeton = appeler("POST", "/api/v1/auth/token", "{\"utilisateur\":\"alice\",\"motDePasse\":\"demo-alice\"}")
                .corps().path("accessToken").asText();
    }

    @BeforeEach
    void remettreANeuf() throws Exception {
        vols.preparer(SIEGES);
        hotel.preparer(CHAMBRES);
        paiement.preparer(SOLDE);
        // Laisse les disjoncteurs se refermer entre deux tests.
        attendre(() -> {
            appeler("GET", "/api/v1/devis?vol=TU712&sieges=1&chambreId=2&chambres=1&personnes=1", null);
            try {
                app.getBean(Participants.class).soldeSuffisant("CPT-0001", BigDecimal.ONE);
            } catch (ServiceIndisponibleException e) {
                return false;
            }
            JsonNode etats = appeler("GET", "/health/ready", null).corps().path("disjoncteurs");
            return List.of("vols", "hotel", "paiement").stream().allMatch(x -> etats.path(x).asText().equals("FERME"));
        });
        vols.ecritures.clear();
        hotel.ecritures.clear();
        paiement.ecritures.clear();
        vols.correlations.clear();
    }

    // ---------- cas nominal ----------

    @Test
    void reservationConfirmee() throws Exception {
        Rep r = reserver(null);
        assertEquals(201, r.statut(), r.corps().toString());
        assertEquals("CONFIRMEE", r.corps().path("statut").asText());
        assertEquals(PRIX, r.corps().path("montantTotal").asInt());
        toutEstReserve();
        assertEquals(200, appeler("GET", r.entete("Location"), null).statut());
        JsonNode journal = appeler("GET", r.entete("Location") + "/journal", null).corps();
        assertEquals("CONFIRMEE", journal.path(journal.size() - 1).path("evenement").asText());
    }

    // ---------- compensation ----------

    @Test
    void refusAvantLaSagaNeModifieRien() throws Exception {
        hotel.preparer(0);
        Rep r = reserver(null);
        assertEquals(422, r.statut());
        assertEquals("CHAMBRES_INDISPONIBLES", r.corps().path("code").asText());
        assertEquals(0, vols.ecritures.size());
        assertEquals("REFUSEE", etat(r));
    }

    @Test
    void paiementRefuseCompenseHotelPuisVol() throws Exception {
        paiement.panne(Panne.REFUS, 1);
        Rep r = reserver(null);
        assertEquals(422, r.statut());
        assertEquals("REFUSEE", etat(r));
        toutEstCommeAvant();
        assertEquals(List.of("reserver", "liberer"), vols.ecritures);
        assertEquals(List.of("reserver", "liberer"), hotel.ecritures);
        List<String> evenements = journal(r);
        assertTrue(evenements.indexOf("HOTEL_COMPENSEE") < evenements.indexOf("VOL_COMPENSEE"), "ordre inverse attendu");
    }

    @Test
    void erreurs500DeLHotelPuisReprise() throws Exception {
        hotel.panne(Panne.ERREUR_500, 3);
        Rep r = reserver(null);
        assertEquals(202, r.statut(), "un 500 ne dit pas si l'opération a été faite");
        attendreEtat(r, "ECHOUEE");
        toutEstCommeAvant();
    }

    @Test
    void serviceInjoignableDonne503() throws Exception {
        hotel.arreter();
        try {
            Rep r = reserver(null);
            assertEquals(503, r.statut());
            assertEquals("SERVICE_INDISPONIBLE", r.corps().path("code").asText());
            assertEquals("10", r.entete("Retry-After"));
            assertEquals("ECHOUEE", etat(r));
            toutEstCommeAvant();
        } finally {
            hotel.redemarrer();
        }
    }

    // ---------- tolérance aux pannes et garanties ----------

    @Test
    void pannesPassageresAbsorbeesParLeRetry() throws Exception {
        paiement.panne(Panne.ERREUR_500, 2);
        assertEquals(201, reserver(null).statut());
        toutEstReserve();
    }

    @Test
    void reponsePerdueNeDebitePasDeuxFois() throws Exception {
        paiement.panne(Panne.REPONSE_PERDUE, 1);
        assertEquals(201, reserver(null).statut());
        toutEstReserve();
        assertEquals(List.of("debit", "debit:rejouee"), paiement.ecritures);
    }

    @Test
    void debitIncertainFinitRembourse() throws Exception {
        paiement.panne(Panne.REPONSE_PERDUE, 3);
        Rep r = reserver(null);
        assertEquals(202, r.statut());
        attendreEtat(r, "ECHOUEE");
        toutEstCommeAvant();
        assertTrue(paiement.ecritures.contains("credit"), "le débit était fait, il doit être remboursé");
    }

    @Test
    void compensationReessayeeJusquAuRetourDuService() throws Exception {
        Rep r = reserver(null);
        vols.panne(Panne.ERREUR_500, 4);
        Rep annulation = appeler("POST", r.entete("Location") + "/annuler", null);
        assertEquals(202, annulation.statut());
        assertEquals(SOLDE, paiement.stock(), "la panne des vols ne bloque pas le remboursement");
        attendreEtat(r, "ANNULEE");
        toutEstCommeAvant();
    }

    @Test
    void sagaInterrompueParUnArretEstReprise() throws Exception {
        // Même situation qu'un arrêt brutal juste après l'appel à l'hôtel : étape EN_COURS en base, résultat jamais écrit.
        JournalSaga journal = app.getBean(JournalSaga.class);
        Reservation s = journal.demarrer(new Reservation("alice", null, "x", "CPT-0001", "TU712", 2, 2, 1, 2, "test-arret"));
        s = journal.fixerMontant(s, new BigDecimal(PRIX));
        Participants participants = app.getBean(Participants.class);
        s = journal.marquer(s, TypeEtape.VOL, StatutEtape.EN_COURS, null);
        participants.reserverSieges("TU712", 2, s.cle(TypeEtape.VOL, "faire"));
        s = journal.marquer(s, TypeEtape.VOL, StatutEtape.FAITE, null);
        s = journal.marquer(s, TypeEtape.HOTEL, StatutEtape.EN_COURS, null);
        participants.reserverChambres(2, 1, 2, s.cle(TypeEtape.HOTEL, "faire"));
        assertEquals(SIEGES - 2, vols.stock());
        app.close();
        lancerApplication();
        String chemin = "/api/v1/reservations/" + s.getId();
        attendre(() -> appeler("GET", chemin, null).corps().path("statut").asText().equals("ECHOUEE"));
        toutEstCommeAvant();
    }

    @Test
    void annulationRembourseEtEstIdempotente() throws Exception {
        Rep r = reserver(null);
        assertEquals("ANNULEE", appeler("POST", r.entete("Location") + "/annuler", null).corps().path("statut").asText());
        assertEquals(200, appeler("POST", r.entete("Location") + "/annuler", null).statut());
        toutEstCommeAvant();
        assertEquals(1, (int) paiement.ecritures.stream().filter("credit"::equals).count());
    }

    @Test
    void memeCleUneSeuleReservation() throws Exception {
        String cle = UUID.randomUUID().toString();
        ExecutorService groupe = Executors.newFixedThreadPool(5);
        List<Future<Rep>> envois = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            envois.add(groupe.submit(() -> reserver(cle)));
        }
        int creees = 0;
        for (Future<Rep> f : envois) {
            int statut = f.get().statut();
            assertTrue(statut == 201 || statut == 200 || statut == 202, "statut " + statut);
            creees += statut == 201 ? 1 : 0;
        }
        groupe.shutdown();
        assertEquals(1, creees);
        toutEstReserve();
        assertEquals(200, reserver(cle).statut());
        Rep autre = appeler("POST", "/api/v1/reservations", DEMANDE.replace("\"nombreSieges\":2", "\"nombreSieges\":1"),
                "Idempotency-Key", cle);
        assertEquals("IDEMPOTENCY_KEY_REUSED", autre.corps().path("code").asText());
    }

    @Test
    void disjoncteurOuvertRepondVite() throws Exception {
        hotel.arreter();
        try {
            for (int i = 0; i < 3; i++) {
                reserver(null);
            }
            long debut = System.nanoTime();
            Rep r = reserver(null);
            long ms = (System.nanoTime() - debut) / 1_000_000;
            assertEquals(503, r.statut());
            assertTrue(r.corps().path("message").asText().contains("disjoncteur ouvert"), r.corps().toString());
            assertTrue(ms < 300, "réponse en " + ms + " ms");
        } finally {
            hotel.redemarrer();
        }
    }

    @Test
    void devisDegradeSiUnServiceEstEnPanne() throws Exception {
        hotel.arreter();
        try {
            Rep r = appeler("GET", "/api/v1/devis?vol=TU712&sieges=2&chambreId=2&chambres=1&personnes=2", null);
            assertEquals(200, r.statut());
            assertEquals(200, r.corps().path("vol").path("prix").asInt());
            assertTrue(r.corps().path("hotel").isNull());
            assertEquals("hotel", r.corps().path("servicesIndisponibles").path(0).asText());
            assertEquals("false", r.corps().path("reservable").asText());
        } finally {
            hotel.redemarrer();
        }
    }

    // ---------- sécurité et observabilité ----------

    @Test
    void jetonObligatoire() throws Exception {
        String bon = jeton;
        try {
            jeton = null;
            Rep sans = reserver(null);
            assertEquals(401, sans.statut());
            assertEquals("Bearer", sans.entete("WWW-Authenticate"));
            jeton = bon.substring(0, bon.length() - 3) + "AAA";
            assertEquals(401, reserver(null).statut());
        } finally {
            jeton = bon;
        }
        assertEquals(401, appeler("POST", "/api/v1/auth/token",
                "{\"utilisateur\":\"alice\",\"motDePasse\":\"faux\"}").statut());
        assertEquals(SIEGES, vols.stock());
    }

    @Test
    void reservationInvisiblePourUnAutreClient() throws Exception {
        Rep r = reserver(null);
        String alice = jeton;
        try {
            jeton = appeler("POST", "/api/v1/auth/token", "{\"utilisateur\":\"bob\",\"motDePasse\":\"demo-bob\"}")
                    .corps().path("accessToken").asText();
            assertEquals(404, appeler("GET", r.entete("Location"), null).statut());
            assertEquals(404, appeler("POST", r.entete("Location") + "/annuler", null).statut());
        } finally {
            jeton = alice;
        }
        toutEstReserve();
    }

    @Test
    void debitLimite() throws Exception {
        int refuses = 0;
        for (int i = 0; i < 80 && refuses == 0; i++) {
            Rep r = appeler("POST", "/api/v1/reservations", "{}");
            refuses += r.statut() == 429 ? 1 : 0;
        }
        assertEquals(1, refuses, "un 429 attendu");
        Thread.sleep(1100);
    }

    @Test
    void entreesInvalides() throws Exception {
        Rep r = appeler("POST", "/api/v1/reservations", DEMANDE.replace("TU712", "../x").replace("\"nombreSieges\":2", "\"nombreSieges\":0"));
        assertEquals(400, r.statut());
        assertEquals("VALIDATION_ERROR", r.corps().path("code").asText());
        assertEquals(2, r.corps().path("details").size());
        assertEquals(404, appeler("GET", "/api/v1/inconnu", null).statut());
        assertEquals(405, appeler("DELETE", "/api/v1/reservations", null).statut());
    }

    @Test
    void correlationTransmiseAuxParticipants() throws Exception {
        Rep r = appeler("POST", "/api/v1/reservations", DEMANDE, "X-Correlation-Id", "suivi-12345678");
        assertEquals("suivi-12345678", r.entete("X-Correlation-Id"));
        assertTrue(vols.correlations.stream().allMatch("suivi-12345678"::equals) && vols.correlations.size() == 2,
                vols.correlations.toString());
        String metriques = appeler("GET", "/metrics", null).brute().body();
        assertTrue(metriques.contains("tour_reservations_total{statut=\"CONFIRMEE\"}"), metriques);
        assertTrue(metriques.contains("tour_disjoncteur_etat{service=\"hotel\"}"), metriques);
    }

    // ---------- outils ----------

    private static void toutEstReserve() {
        assertEquals(SIEGES - 2, vols.stock(), "sièges");
        assertEquals(CHAMBRES - 1, hotel.stock(), "chambres");
        assertEquals(SOLDE - PRIX, paiement.stock(), "solde");
    }

    private static void toutEstCommeAvant() {
        assertEquals(SIEGES, vols.stock(), "sièges");
        assertEquals(CHAMBRES, hotel.stock(), "chambres");
        assertEquals(SOLDE, paiement.stock(), "solde");
    }

    private static Rep reserver(String cle) throws Exception {
        return cle == null ? appeler("POST", "/api/v1/reservations", DEMANDE)
                : appeler("POST", "/api/v1/reservations", DEMANDE, "Idempotency-Key", cle);
    }

    private static String etat(Rep r) throws Exception {
        return appeler("GET", r.entete("Location"), null).corps().path("statut").asText();
    }

    private static List<String> journal(Rep r) throws Exception {
        List<String> noms = new ArrayList<>();
        appeler("GET", r.entete("Location") + "/journal", null).corps().forEach(e -> noms.add(e.path("evenement").asText()));
        return noms;
    }

    private static void attendreEtat(Rep r, String attendu) throws Exception {
        attendre(() -> etat(r).equals(attendu));
    }

    private interface Condition {
        boolean vraie() throws Exception;
    }

    private static void attendre(Condition c) throws Exception {
        long limite = System.nanoTime() + 15_000_000_000L;
        while (!c.vraie()) {
            assertTrue(System.nanoTime() < limite, "état attendu non atteint en 15 s");
            Thread.sleep(100);
        }
    }

    private static Rep appeler(String methode, String chemin, String corps, String... entetes) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:"
                        + app.getEnvironment().getProperty("local.server.port") + chemin))
                .header("Content-Type", "application/json")
                .method(methode, corps == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(corps));
        if (jeton != null) {
            b.header("Authorization", "Bearer " + jeton);
        }
        if (entetes.length > 0) {
            b.headers(entetes);
        }
        HttpResponse<String> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
        JsonNode n;
        try {
            n = JSON.readTree(r.body().isEmpty() ? "{}" : r.body());
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            n = JSON.createObjectNode();
        }
        return new Rep(r.statusCode(), n, r);
    }
}
