package tn.enit.touroperateur.tour.observabilite;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tn.enit.touroperateur.tour.entity.StatutReservation;
import tn.enit.touroperateur.tour.repository.ReservationRepository;

import java.util.LinkedHashMap;
import java.util.Map;

/** Health check (liveness et readiness) et métriques. */
@RestController
@Tag(name = "Santé et métriques")
@SecurityRequirements
public class SanteController {

    private final JdbcTemplate jdbc;
    private final Metriques metriques;
    private final ReservationRepository reservations;

    public SanteController(JdbcTemplate jdbc, Metriques metriques, ReservationRepository reservations) {
        this.jdbc = jdbc;
        this.metriques = metriques;
        this.reservations = reservations;
    }

    /** Liveness : le processus répond. */
    @GetMapping("/health/live")
    public Map<String, String> live() {
        return Map.of("status", "UP");
    }

    /**
     * Readiness : la base répond. L'état des participants est donné à titre d'information et ne rend pas
     * l'orchestrateur indisponible, sinon une panne d'un service se propagerait à tous.
     */
    @GetMapping("/health/ready")
    public ResponseEntity<Map<String, Object>> ready() {
        Map<String, Object> corps = new LinkedHashMap<>();
        boolean base;
        try {
            jdbc.queryForObject("select 1", Integer.class);
            base = true;
        } catch (RuntimeException e) {
            base = false;
        }
        corps.put("status", base ? "UP" : "DOWN");
        corps.put("database", base ? "UP" : "DOWN");
        Map<String, String> etats = new LinkedHashMap<>();
        metriques.disjoncteurs().forEach((service, d) -> etats.put(service, d.etat().name()));
        corps.put("disjoncteurs", etats);
        return ResponseEntity.status(base ? 200 : 503).body(corps);
    }

    @GetMapping(value = "/metrics", produces = MediaType.TEXT_PLAIN_VALUE)
    public String metrics() {
        StringBuilder s = new StringBuilder(metriques.texte());
        for (StatutReservation statut : StatutReservation.values()) {
            if (statut.estTransitoire() || statut == StatutReservation.INTERVENTION_REQUISE) {
                s.append("tour_sagas{statut=\"").append(statut).append("\"} ")
                        .append(reservations.countByStatut(statut)).append('\n');
            }
        }
        return s.toString();
    }
}
