package tn.enit.touroperateur.tour.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import tn.enit.touroperateur.tour.config.TourProperties.Resilience;
import tn.enit.touroperateur.tour.observabilite.FiltreCorrelation;
import tn.enit.touroperateur.tour.observabilite.Metriques;
import tn.enit.touroperateur.tour.resilience.Disjoncteur;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Accès HTTP à un microservice participant, protégé par : timeout, retry, disjoncteur et cloison.
 * Une instance par service, pour qu'une panne de l'un ne consomme pas les ressources des autres.
 */
public class ServiceDistant {

    private static final Logger log = LoggerFactory.getLogger(ServiceDistant.class);

    /** Conflits passagers entre deux écritures : rien n'a été exécuté, on peut réessayer. */
    private static final Set<String> CONFLITS_PASSAGERS = Set.of("CONCURRENT_MODIFICATION", "DATA_INTEGRITY_VIOLATION");

    private final String nom;
    private final String baseUrl;
    private final Resilience reglages;
    private final ObjectMapper json;
    private final Metriques metriques;
    private final HttpClient http;
    private final Semaphore cloison;
    private final Disjoncteur disjoncteur;

    public ServiceDistant(String nom, String baseUrl, Resilience reglages, ObjectMapper json, Metriques metriques) {
        this.nom = nom;
        this.baseUrl = baseUrl;
        this.reglages = reglages;
        this.json = json;
        this.metriques = metriques;
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(reglages.delaiConnexionMs()))
                .build();
        this.cloison = new Semaphore(reglages.appelsSimultanesMax());
        this.disjoncteur = new Disjoncteur(reglages.disjoncteurFenetre(), reglages.disjoncteurMinimum(),
                reglages.disjoncteurSeuilEchec(), reglages.disjoncteurOuvertureMs(), reglages.disjoncteurEssais(),
                () -> System.nanoTime() / 1_000_000);
        metriques.suivreDisjoncteur(nom, disjoncteur);
    }

    public JsonNode lire(String chemin) {
        return appeler("GET", chemin, null, null);
    }

    /** Écriture. La clé d'idempotence rend le retry sûr : le participant n'applique l'opération qu'une fois. */
    public JsonNode ecrire(String chemin, Object corps, String cleIdempotence) {
        return appeler("POST", chemin, corps, cleIdempotence);
    }

    private JsonNode appeler(String methode, String chemin, Object corps, String cleIdempotence) {
        if (!cloison.tryAcquire()) {
            metriques.appel(nom, "cloison_pleine", 0);
            throw new ServiceIndisponibleException(nom, "trop d'appels simultanés", false);
        }
        try {
            return appelerAvecReprises(methode, chemin, corps, cleIdempotence);
        } finally {
            cloison.release();
        }
    }

    private JsonNode appelerAvecReprises(String methode, String chemin, Object corps, String cleIdempotence) {
        boolean incertain = false;
        String cause = "";
        for (int essai = 1; essai <= reglages.tentatives(); essai++) {
            if (essai > 1) {
                attendre(essai, incertain);
            }
            if (!disjoncteur.autoriser()) {
                metriques.appel(nom, "disjoncteur_ouvert", 0);
                throw new ServiceIndisponibleException(nom, "disjoncteur ouvert", incertain);
            }
            long debut = System.nanoTime();
            HttpResponse<String> reponse;
            try {
                reponse = http.send(requete(methode, chemin, corps, cleIdempotence),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            } catch (ConnectException | HttpConnectTimeoutException e) {
                // Connexion jamais établie : la demande n'a pas pu être exécutée.
                cause = "connexion impossible";
                echec(methode, chemin, essai, cause, debut);
                continue;
            } catch (IOException e) {
                // Dont HttpTimeoutException : la demande est peut-être arrivée.
                cause = "pas de réponse (" + e.getClass().getSimpleName() + ")";
                incertain = true;
                echec(methode, chemin, essai, cause, debut);
                continue;
            } catch (InterruptedException e) {
                disjoncteur.echec();
                Thread.currentThread().interrupt();
                throw new ServiceIndisponibleException(nom, "appel interrompu", true);
            }

            int statut = reponse.statusCode();
            if (statut >= 500) {
                cause = "HTTP " + statut;
                incertain = true;
                echec(methode, chemin, essai, cause, debut);
                continue;
            }
            // En dessous de 500, le service répond : il est en bonne santé pour le disjoncteur.
            disjoncteur.succes();
            JsonNode contenu = lireJson(reponse.body());
            metriques.appel(nom, statut < 400 ? "succes" : "refus", msDepuis(debut));
            log.info("appel {} {} {} -> {} en {} ms (essai {})", nom, methode, chemin, statut, msDepuis(debut), essai);
            if (statut < 400) {
                return contenu;
            }
            String code = contenu.path("code").asText("HTTP_" + statut);
            if (statut == 429 || statut == 409 && CONFLITS_PASSAGERS.contains(code)) {
                cause = code;
                continue;
            }
            throw new RefusMetierException(statut, code, contenu.path("message").asText("Refus du service " + nom));
        }
        throw new ServiceIndisponibleException(nom, cause + " après " + reglages.tentatives() + " tentatives", incertain);
    }

    private void echec(String methode, String chemin, int essai, String cause, long debut) {
        disjoncteur.echec();
        metriques.appel(nom, "panne", msDepuis(debut));
        log.warn("appel {} {} {} -> {} en {} ms (essai {}, disjoncteur {})",
                nom, methode, chemin, cause, msDepuis(debut), essai, disjoncteur.etat());
    }

    private HttpRequest requete(String methode, String chemin, Object corps, String cleIdempotence) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(baseUrl + chemin))
                .timeout(Duration.ofMillis(reglages.delaiReponseMs()))
                .header("Accept", "application/json");
        String correlation = MDC.get(FiltreCorrelation.CLE_MDC);
        if (correlation != null) {
            b.header(FiltreCorrelation.ENTETE, correlation);
        }
        if (cleIdempotence != null) {
            b.header("Idempotency-Key", cleIdempotence);
        }
        if (corps == null) {
            return b.method(methode, HttpRequest.BodyPublishers.noBody()).build();
        }
        try {
            return b.header("Content-Type", "application/json")
                    .method(methode, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(corps)))
                    .build();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Corps de requête non sérialisable", e);
        }
    }

    private JsonNode lireJson(String corps) {
        try {
            return json.readTree(corps == null || corps.isBlank() ? "{}" : corps);
        } catch (JsonProcessingException e) {
            return json.createObjectNode();
        }
    }

    /** Attente exponentielle avec une part aléatoire, pour ne pas réessayer tous en même temps. */
    private void attendre(int essai, boolean incertain) {
        long base = (long) reglages.attenteInitialeMs() << (essai - 2);
        try {
            Thread.sleep(base + ThreadLocalRandom.current().nextLong(base / 2 + 1));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServiceIndisponibleException(nom, "attente interrompue", incertain);
        }
    }

    private static long msDepuis(long debutNs) {
        return (System.nanoTime() - debutNs) / 1_000_000;
    }
}
