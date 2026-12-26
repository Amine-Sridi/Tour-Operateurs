package tn.enit.touroperateur.tour;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/**
 * Faux microservice : un stock (sièges, chambres ou solde), les mêmes chemins que le vrai, la déduplication
 * par clé d'idempotence, et des pannes déclenchées à la demande sur les écritures.
 */
class FauxParticipant {

    enum Panne {
        AUCUNE,
        /** Répond 500 sans rien exécuter. */
        ERREUR_500,
        /** Exécute l'opération mais la réponse arrive après le timeout : l'appelant ne sait pas. */
        REPONSE_PERDUE,
        /** Refus métier au moment de l'écriture, alors que la vérification avait dit oui. */
        REFUS
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    final List<String> ecritures = new CopyOnWriteArrayList<>();
    final List<String> correlations = new CopyOnWriteArrayList<>();
    private final Set<String> cles = new HashSet<>();
    private final int port;
    private final int prix;
    private HttpServer serveur;
    private int stock;
    private Panne panne = Panne.AUCUNE;
    private int pannesRestantes;

    FauxParticipant(int prix) throws IOException {
        this.prix = prix;
        this.serveur = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        this.port = serveur.getAddress().getPort();
        lancer();
    }

    String url() {
        return "http://localhost:" + port;
    }

    synchronized void preparer(int stock) {
        this.stock = stock;
        panne(Panne.AUCUNE, 0);
        ecritures.clear();
        correlations.clear();
    }

    synchronized int stock() {
        return stock;
    }

    synchronized void panne(Panne panne, int nombre) {
        this.panne = panne;
        this.pannesRestantes = nombre;
    }

    void arreter() {
        serveur.stop(0);
    }

    void redemarrer() throws IOException {
        serveur = HttpServer.create(new InetSocketAddress("localhost", port), 0);
        lancer();
    }

    private void lancer() {
        serveur.createContext("/", this::traiter);
        serveur.setExecutor(Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r);
            t.setDaemon(true);
            return t;
        }));
        serveur.start();
    }

    private void traiter(HttpExchange e) throws IOException {
        String chemin = e.getRequestURI().getPath();
        String requete = String.valueOf(e.getRequestURI().getQuery());
        correlations.add(String.valueOf(e.getRequestHeaders().getFirst("X-Correlation-Id")));
        if (e.getRequestMethod().equals("GET")) {
            int n = Integer.parseInt(requete.replaceAll("^(sieges|chambres|montant)=(\\d+).*$", "$2"));
            boolean ok = stock() >= n;
            repondre(e, 200, "{\"disponible\":" + ok + ",\"suffisant\":" + ok + ",\"capaciteSuffisante\":true,"
                    + "\"nombreDisponible\":" + stock() + ",\"prixTotal\":" + n * prix + "}");
            return;
        }
        JsonNode corps = JSON.readTree(e.getRequestBody());
        int n = corps.path("nombreSieges").asInt(corps.path("nombreChambres").asInt(corps.path("montant").asInt()));
        String cle = e.getRequestHeaders().getFirst("Idempotency-Key");
        String action = chemin.substring(chemin.lastIndexOf('/') + 1);
        Panne active;
        boolean refus = false;
        synchronized (this) {
            active = pannesRestantes > 0 ? panne : Panne.AUCUNE;
            if (pannesRestantes > 0) {
                pannesRestantes--;
            }
            if (active == Panne.ERREUR_500) {
                ecritures.add(action + ":500");
            } else if (active == Panne.REFUS) {
                refus = true;
            } else if (cles.contains(cle)) {
                ecritures.add(action + ":rejouee");
            } else {
                boolean retrait = action.equals("reserver") || action.equals("debit");
                if (retrait && stock < n) {
                    refus = true;
                } else {
                    stock += retrait ? -n : n;
                    cles.add(cle);
                    ecritures.add(action);
                }
            }
        }
        if (active == Panne.REPONSE_PERDUE) {
            dormir(900);
        }
        if (active == Panne.ERREUR_500) {
            repondre(e, 500, "{}");
        } else if (refus) {
            repondre(e, 422, "{\"code\":\"STOCK_INSUFFISANT\",\"message\":\"refus\"}");
        } else {
            repondre(e, 200, "{}");
        }
    }

    private static void repondre(HttpExchange e, int statut, String corps) throws IOException {
        byte[] octets = corps.getBytes(StandardCharsets.UTF_8);
        e.getResponseHeaders().set("Content-Type", "application/json");
        try {
            e.sendResponseHeaders(statut, octets.length);
            e.getResponseBody().write(octets);
        } catch (IOException appelantParti) {
            // normal après un timeout côté appelant
        } finally {
            e.close();
        }
    }

    private static void dormir(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
