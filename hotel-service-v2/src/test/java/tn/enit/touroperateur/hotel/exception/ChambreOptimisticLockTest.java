package tn.enit.touroperateur.hotel.exception;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tn.enit.touroperateur.hotel.entity.Chambre;
import tn.enit.touroperateur.hotel.repository.ChambreRepository;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static tn.enit.touroperateur.hotel.exception.ErrorBodyMatchers.errorBody;

/**
 * T25 (doc 03, section 10): saving a {@link Chambre} with a stale {@code version} → 409 CONCURRENT_MODIFICATION.
 * Uses its own in-memory database because the spy gives this test its own Spring context.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:hoteldb-optimistic-lock")
@AutoConfigureMockMvc
class ChambreOptimisticLockTest {

    @Autowired
    private MockMvc mvc;

    @SpyBean
    private ChambreRepository repository;

    @Test
    void t25_update_withStaleVersion_409_concurrentModification() throws Exception {
        // A request reads row 1 (version 0) ...
        Chambre stale = repository.findById(1L).orElseThrow();
        assertThat(stale.getVersion()).isZero();

        // ... meanwhile someone else updates the same row (version 0 → 1).
        Chambre other = repository.findById(1L).orElseThrow();
        other.setNombreDisponible(11);
        repository.save(other);

        // The first request now saves its stale copy.
        doReturn(Optional.of(stale)).when(repository).findById(1L);
        mvc.perform(put("/api/v1/chambres/1").contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"type\": \"SIMPLE\", \"capacite\": 1, \"nombreDisponible\": 50, \"prix\": 120.00 }"))
                .andExpect(errorBody(409, "CONCURRENT_MODIFICATION", "/api/v1/chambres/1"));

        // The concurrent update is kept, the stale one is rejected.
        reset(repository);
        Chambre current = repository.findById(1L).orElseThrow();
        assertThat(current.getNombreDisponible()).isEqualTo(11);
        assertThat(current.getVersion()).isEqualTo(1L);
        assertThat(current.getPrix()).isEqualByComparingTo(new BigDecimal("120.00"));
    }
}
