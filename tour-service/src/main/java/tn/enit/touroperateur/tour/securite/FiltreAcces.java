package tn.enit.touroperateur.tour.securite;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tn.enit.touroperateur.tour.config.TourProperties;
import tn.enit.touroperateur.tour.exception.GlobalExceptionHandler;
import tn.enit.touroperateur.tour.resilience.LimiteurDebit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

/** Porte d'entrée de l'API : jeton obligatoire, et débit limité sur les écritures. */
@Component
@Order(1)
public class FiltreAcces extends OncePerRequestFilter {

    public static final String UTILISATEUR = "utilisateur";
    private static final String CHEMIN_JETON = "/api/v1/auth/token";
    private static final String PREFIXE = "Bearer ";

    private final Jetons jetons;
    private final ObjectMapper json;
    private final LimiteurDebit limiteReservations;
    private final LimiteurDebit limiteJetons;

    public FiltreAcces(Jetons jetons, ObjectMapper json, TourProperties proprietes) {
        this.jetons = jetons;
        this.json = json;
        this.limiteReservations = new LimiteurDebit(proprietes.limite().reservationsParSeconde(), System::nanoTime);
        this.limiteJetons = new LimiteurDebit(proprietes.limite().jetonsParSeconde(), System::nanoTime);
    }

    /** Hors {@code /api} : santé, métriques et documentation OpenAPI, sans données de réservation. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return !req.getServletPath().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        boolean demandeDeJeton = req.getServletPath().equals(CHEMIN_JETON);
        if (!demandeDeJeton) {
            String entete = req.getHeader("Authorization");
            Optional<String> utilisateur = entete != null && entete.startsWith(PREFIXE)
                    ? jetons.verifier(entete.substring(PREFIXE.length()))
                    : Optional.empty();
            if (utilisateur.isEmpty()) {
                res.setHeader("WWW-Authenticate", "Bearer");
                refuser(req, res, HttpStatus.UNAUTHORIZED, "JETON_INVALIDE", "Jeton absent, invalide ou expiré");
                return;
            }
            req.setAttribute(UTILISATEUR, utilisateur.get());
        }
        if (req.getMethod().equals("POST") && !(demandeDeJeton ? limiteJetons : limiteReservations).accepter()) {
            res.setHeader("Retry-After", "1");
            refuser(req, res, HttpStatus.TOO_MANY_REQUESTS, "TROP_DE_REQUETES", "Trop de requêtes, réessayez dans un instant");
            return;
        }
        chain.doFilter(req, res);
    }

    private void refuser(HttpServletRequest req, HttpServletResponse res, HttpStatus statut, String code, String message)
            throws IOException {
        res.setStatus(statut.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding(StandardCharsets.UTF_8.name());
        json.writeValue(res.getWriter(), GlobalExceptionHandler.corps(statut, code, message, req, List.of()));
    }
}
