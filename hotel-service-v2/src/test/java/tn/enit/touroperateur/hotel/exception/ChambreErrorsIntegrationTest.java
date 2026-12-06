package tn.enit.touroperateur.hotel.exception;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.hotel.entity.Chambre;
import tn.enit.touroperateur.hotel.repository.ChambreRepository;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static tn.enit.touroperateur.hotel.exception.ErrorBodyMatchers.errorBody;

/**
 * T1 … T13 (doc 03, section 10) against the real service and the seed:
 * 1 SIMPLE (cap 1, 10 dispo), 2 DOUBLE (cap 2, 15), 3 TRIPLE (cap 3, 6), 4 SUITE (cap 4, 2).
 * Each test is rolled back.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ChambreErrorsIntegrationTest {

    private static final String BASE = "/api/v1/chambres";
    private static final String VALID_BODY =
            "{ \"type\": \"QUAD\", \"capacite\": 4, \"nombreDisponible\": 3, \"prix\": 300.00 }";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ChambreRepository repository;

    private int stock(long id) {
        return repository.findById(id).orElseThrow().getNombreDisponible();
    }

    // ---------- 404 CHAMBRE_NOT_FOUND ----------

    @Test
    void t1_getOne_unknownId_404() throws Exception {
        mvc.perform(get(BASE + "/999"))
                .andExpect(errorBody(404, "CHAMBRE_NOT_FOUND", BASE + "/999"));
    }

    @Test
    void t2_update_unknownId_404() throws Exception {
        mvc.perform(put(BASE + "/999").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(errorBody(404, "CHAMBRE_NOT_FOUND", BASE + "/999"));

        assertThat(repository.existsByType("QUAD")).isFalse();
    }

    @Test
    void t3_delete_unknownId_404() throws Exception {
        mvc.perform(delete(BASE + "/999"))
                .andExpect(errorBody(404, "CHAMBRE_NOT_FOUND", BASE + "/999"));
    }

    @Test
    void t4_disponibilite_unknownId_404() throws Exception {
        mvc.perform(get(BASE + "/999/disponibilite").param("chambres", "1"))
                .andExpect(errorBody(404, "CHAMBRE_NOT_FOUND", BASE + "/999/disponibilite"));
    }

    @Test
    void t5_reserver_unknownId_404() throws Exception {
        mvc.perform(post(BASE + "/999/reserver").contentType(MediaType.APPLICATION_JSON).content("{\"nombreChambres\":1}"))
                .andExpect(errorBody(404, "CHAMBRE_NOT_FOUND", BASE + "/999/reserver"));
    }

    @Test
    void t6_liberer_unknownId_404() throws Exception {
        mvc.perform(post(BASE + "/999/liberer").contentType(MediaType.APPLICATION_JSON).content("{\"nombreChambres\":1}"))
                .andExpect(errorBody(404, "CHAMBRE_NOT_FOUND", BASE + "/999/liberer"));
    }

    // ---------- 409 CHAMBRE_TYPE_ALREADY_EXISTS ----------

    @Test
    void t7_create_duplicateType_409_nothingSaved() throws Exception {
        long before = repository.count();

        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"type\": \"DOUBLE\", \"capacite\": 2, \"nombreDisponible\": 1, \"prix\": 99.00 }"))
                .andExpect(errorBody(409, "CHAMBRE_TYPE_ALREADY_EXISTS", BASE));

        assertThat(repository.count()).isEqualTo(before);
    }

    @Test
    void t8_update_typeOfAnotherRow_409_nothingChanged() throws Exception {
        mvc.perform(put(BASE + "/1").contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"type\": \"DOUBLE\", \"capacite\": 1, \"nombreDisponible\": 99, \"prix\": 120.00 }"))
                .andExpect(errorBody(409, "CHAMBRE_TYPE_ALREADY_EXISTS", BASE + "/1"));

        Chambre c = repository.findById(1L).orElseThrow();
        assertThat(c.getType()).isEqualTo("SIMPLE");
        assertThat(c.getNombreDisponible()).isEqualTo(10);
    }

    @Test
    void t9_update_keepingOwnType_200() throws Exception {
        mvc.perform(put(BASE + "/1").contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"type\": \"SIMPLE\", \"capacite\": 1, \"nombreDisponible\": 12, \"prix\": 125.00 }"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("SIMPLE"))
                .andExpect(jsonPath("$.nombreDisponible").value(12));
    }

    // ---------- 422 business rules on reserver ----------

    @Test
    void t10_reserver_moreThanStock_422_stockUnchanged() throws Exception {
        mvc.perform(post(BASE + "/4/reserver").contentType(MediaType.APPLICATION_JSON).content("{\"nombreChambres\":3}"))
                .andExpect(errorBody(422, "CHAMBRES_INDISPONIBLES", BASE + "/4/reserver"))
                .andExpect(jsonPath("$.message").value("Chambre 4 (SUITE): 3 demandées, 2 disponibles"));

        assertThat(stock(4)).isEqualTo(2);
    }

    @Test
    void t11_reserver_capaciteInsuffisante_422_stockUnchanged() throws Exception {
        mvc.perform(post(BASE + "/2/reserver").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombreChambres\":1,\"nombrePersonnes\":3}"))
                .andExpect(errorBody(422, "CAPACITE_INSUFFISANTE", BASE + "/2/reserver"));

        assertThat(stock(2)).isEqualTo(15);
    }

    @Test
    void t12_reserver_withoutNombrePersonnes_200() throws Exception {
        mvc.perform(post(BASE + "/2/reserver").contentType(MediaType.APPLICATION_JSON).content("{\"nombreChambres\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombreDisponible").value(13));
    }

    @Test
    void t13_disponibilite_notEnough_200_disponibleFalse_never422() throws Exception {
        mvc.perform(get(BASE + "/4/disponibilite").param("chambres", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.disponible").value(false));

        assertThat(stock(4)).isEqualTo(2);
    }

    // Check order in reserver: stock (422 CHAMBRES_INDISPONIBLES) is checked before capacity.
    @Test
    void reserver_stockAndCapacityBothFail_stockErrorWins() throws Exception {
        mvc.perform(post(BASE + "/4/reserver").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombreChambres\":3,\"nombrePersonnes\":50}"))
                .andExpect(errorBody(422, "CHAMBRES_INDISPONIBLES", BASE + "/4/reserver"));

        assertThat(repository.findById(4L).orElseThrow().getPrix()).isEqualByComparingTo(new BigDecimal("450.00"));
    }
}
