package tn.enit.touroperateur.tour.observabilite;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Identifiant de corrélation : repris de la requête ou créé ici, écrit dans chaque ligne de log
 * et transmis aux participants. Une réservation se suit ainsi d'un service à l'autre.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class FiltreCorrelation extends OncePerRequestFilter {

    public static final String ENTETE = "X-Correlation-Id";
    public static final String CLE_MDC = "correlationId";

    /** Format imposé : une valeur libre permettrait d'injecter de fausses lignes dans les logs. */
    private static final Pattern FORMAT = Pattern.compile("[A-Za-z0-9-]{8,64}");

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String recu = req.getHeader(ENTETE);
        String id = recu != null && FORMAT.matcher(recu).matches() ? recu : UUID.randomUUID().toString();
        MDC.put(CLE_MDC, id);
        res.setHeader(ENTETE, id);
        try {
            chain.doFilter(req, res);
        } finally {
            MDC.remove(CLE_MDC);
        }
    }
}
