package tn.enit.touroperateur.tour.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

/** Réglages de l'orchestrateur (préfixe {@code tour} dans application.yml). */
@ConfigurationProperties("tour")
public record TourProperties(Services services, Resilience resilience, Limite limite,
                             Reprise reprise, Securite securite) {

    public record Services(Cible vols, Cible hotel, Cible paiement) {}

    public record Cible(String url) {}

    public record Resilience(int delaiConnexionMs, int delaiReponseMs, int tentatives, int attenteInitialeMs,
                             int appelsSimultanesMax, int disjoncteurFenetre, int disjoncteurMinimum,
                             int disjoncteurSeuilEchec, int disjoncteurOuvertureMs, int disjoncteurEssais) {}

    public record Limite(int reservationsParSeconde, int jetonsParSeconde) {}

    public record Reprise(long intervalleMs, long verrouMs, long attenteInitialeMs, long attenteMaxMs) {}

    public record Securite(String secret, long dureeJetonS, Map<String, String> utilisateurs) {}
}
