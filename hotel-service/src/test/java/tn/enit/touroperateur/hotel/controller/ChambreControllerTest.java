package tn.enit.touroperateur.hotel.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.hotel.repository.ChambreRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * One test per nominal case UC-H1 … UC-H8 (doc 02, section 3).
 * Seed (data.sql): 1 SIMPLE (cap 1, 10, 120.00), 2 DOUBLE (cap 2, 15, 180.00),
 * 3 TRIPLE (cap 3, 6, 240.00), 4 SUITE (cap 4, 2, 450.00).
 * Each test is rolled back, so the seed is intact for the next one.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ChambreControllerTest {

    private static final String BASE = "/api/v1/chambres";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ChambreRepository repository;

    @Test
    void ucH1_create_returns201WithLocation() throws Exception {
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"type\": \"FAMILIALE\", \"capacite\": 5, \"nombreDisponible\": 3, \"prix\": 520.00 }"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", matchesPattern("/api/v1/chambres/\\d+")))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.type").value("FAMILIALE"))
                .andExpect(jsonPath("$.capacite").value(5))
                .andExpect(jsonPath("$.nombreDisponible").value(3))
                .andExpect(jsonPath("$.prix").value(520.00));

        assertThat(repository.findByType("FAMILIALE")).isPresent();
    }

    @Test
    void ucH2_list_allAndFilteredByCapaciteMin() throws Exception {
        mvc.perform(get(BASE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(4)));

        mvc.perform(get(BASE).param("capaciteMin", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].type", containsInAnyOrder("TRIPLE", "SUITE")));
    }

    @Test
    void ucH3_read_returnsRoomCategory() throws Exception {
        mvc.perform(get(BASE + "/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.type").value("DOUBLE"))
                .andExpect(jsonPath("$.capacite").value(2))
                .andExpect(jsonPath("$.nombreDisponible").value(15))
                .andExpect(jsonPath("$.prix").value(180.00));
    }

    @Test
    void ucH4_update_returnsUpdated() throws Exception {
        mvc.perform(put(BASE + "/2").contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"type\": \"DOUBLE\", \"capacite\": 2, \"nombreDisponible\": 20, \"prix\": 175.00 }"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.nombreDisponible").value(20))
                .andExpect(jsonPath("$.prix").value(175.00));

        assertThat(repository.findById(2L).orElseThrow().getNombreDisponible()).isEqualTo(20);
    }

    @Test
    void ucH5_delete_returns204() throws Exception {
        mvc.perform(delete(BASE + "/1"))
                .andExpect(status().isNoContent());

        assertThat(repository.findById(1L)).isEmpty();
    }

    @Test
    void ucH6_disponibilite_returnsBooleansAndPrixTotal_withoutChangingStock() throws Exception {
        mvc.perform(get(BASE + "/2/disponibilite").param("chambres", "2").param("personnes", "4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chambreId").value(2))
                .andExpect(jsonPath("$.type").value("DOUBLE"))
                .andExpect(jsonPath("$.nombreDemande").value(2))
                .andExpect(jsonPath("$.nombreDisponible").value(15))
                .andExpect(jsonPath("$.disponible").value(true))
                .andExpect(jsonPath("$.capaciteSuffisante").value(true))
                .andExpect(jsonPath("$.prixTotal").value(360.00));

        // not enough rooms / not enough capacity → still 200, booleans false
        mvc.perform(get(BASE + "/4/disponibilite").param("chambres", "3").param("personnes", "13"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.disponible").value(false))
                .andExpect(jsonPath("$.capaciteSuffisante").value(false));

        // personnes omitted → capaciteSuffisante true
        mvc.perform(get(BASE + "/1/disponibilite").param("chambres", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.capaciteSuffisante").value(true))
                .andExpect(jsonPath("$.prixTotal").value(120.00));

        assertThat(repository.findById(2L).orElseThrow().getNombreDisponible()).isEqualTo(15);
    }

    @Test
    void ucH7_reserver_decreasesStock() throws Exception {
        mvc.perform(post(BASE + "/2/reserver").contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"nombreChambres\": 2, \"nombrePersonnes\": 4 }"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.nombreDisponible").value(13));

        assertThat(repository.findById(2L).orElseThrow().getNombreDisponible()).isEqualTo(13);
    }

    @Test
    void ucH8_liberer_increasesStock() throws Exception {
        mvc.perform(post(BASE + "/2/liberer").contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"nombreChambres\": 2 }"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.nombreDisponible").value(17));

        assertThat(repository.findById(2L).orElseThrow().getNombreDisponible()).isEqualTo(17);
    }
}
