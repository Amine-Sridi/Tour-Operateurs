package tn.enit.touroperateur.tour;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import tn.enit.touroperateur.tour.config.TourProperties;
import tn.enit.touroperateur.tour.resilience.Disjoncteur;
import tn.enit.touroperateur.tour.resilience.Disjoncteur.Etat;
import tn.enit.touroperateur.tour.resilience.LimiteurDebit;
import tn.enit.touroperateur.tour.securite.Jetons;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/** Composants sans réseau ni base, avec une horloge simulée. */
class ComposantsTest {

    private final AtomicLong horloge = new AtomicLong();

    private Disjoncteur disjoncteur() {
        return new Disjoncteur(10, 5, 50, 1000, 2, horloge::get);
    }

    private static void echecs(Disjoncteur d, int n) {
        for (int i = 0; i < n; i++) {
            d.autoriser();
            d.echec();
        }
    }

    @Test
    void disjoncteurAttendLeMinimumDAppels() {
        Disjoncteur d = disjoncteur();
        echecs(d, 4);
        assertEquals(Etat.FERME, d.etat());
        echecs(d, 1);
        assertEquals(Etat.OUVERT, d.etat());
        assertFalse(d.autoriser());
    }

    @Test
    void disjoncteurSeRefermeApresDeuxEssaisReussis() {
        Disjoncteur d = disjoncteur();
        echecs(d, 5);
        horloge.addAndGet(1000);
        assertTrue(d.autoriser());
        assertTrue(d.autoriser());
        assertFalse(d.autoriser());
        d.succes();
        assertEquals(Etat.SEMI_OUVERT, d.etat());
        d.succes();
        assertEquals(Etat.FERME, d.etat());
    }

    @Test
    void disjoncteurSeRouvreSiUnEssaiEchoue() {
        Disjoncteur d = disjoncteur();
        echecs(d, 5);
        horloge.addAndGet(1000);
        d.autoriser();
        d.echec();
        assertEquals(Etat.OUVERT, d.etat());
        assertFalse(d.autoriser());
    }

    @Test
    void limiteurAccepteUneRafalePuisFreine() {
        LimiteurDebit l = new LimiteurDebit(3, horloge::get);
        assertTrue(l.accepter() && l.accepter() && l.accepter());
        assertFalse(l.accepter());
        horloge.addAndGet(400_000_000L);
        assertTrue(l.accepter());
        assertFalse(l.accepter());
    }

    private static Jetons jetons(String secret, long duree) {
        return new Jetons(new TourProperties(null, null, null, null,
                new TourProperties.Securite(secret, duree, Map.of())), new ObjectMapper());
    }

    @Test
    void jetonFalsifieOuExpireRefuse() {
        Jetons j = jetons("a".repeat(32), 60);
        String jeton = j.emettre("alice");
        assertEquals("alice", j.verifier(jeton).orElse(""));
        String[] p = jeton.split("\\.");
        String autre = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"sub\":\"bob\",\"exp\":9999999999}".getBytes(StandardCharsets.UTF_8));
        String sansAlgo = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
        assertTrue(j.verifier(p[0] + "." + autre + "." + p[2]).isEmpty());
        assertTrue(j.verifier(sansAlgo + "." + autre + ".").isEmpty());
        assertTrue(j.verifier("n'importe quoi").isEmpty());
        assertTrue(jetons("b".repeat(32), 60).verifier(jeton).isEmpty());
        Jetons expire = jetons("a".repeat(32), 0);
        assertTrue(expire.verifier(expire.emettre("alice")).isEmpty());
    }
}
