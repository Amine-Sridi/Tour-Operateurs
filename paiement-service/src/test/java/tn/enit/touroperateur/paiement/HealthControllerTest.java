package tn.enit.touroperateur.paiement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import tn.enit.touroperateur.paiement.observabilite.HealthController;

/** Base en panne : le processus reste vivant, mais il n'est plus pret. */
class HealthControllerTest {

    @Test
    void base_en_panne_ready_repond_503_et_live_reste_up() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Integer.class)))
                .thenThrow(new DataAccessResourceFailureException("base arretee"));
        HealthController sante = new HealthController(jdbc);

        assertEquals(503, sante.ready().getStatusCode().value());
        assertEquals("DOWN", sante.ready().getBody().get("database"));
        assertEquals("UP", sante.live().get("status"));
    }
}
