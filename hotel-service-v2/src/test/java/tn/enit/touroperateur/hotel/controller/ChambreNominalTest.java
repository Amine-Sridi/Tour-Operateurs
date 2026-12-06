package tn.enit.touroperateur.hotel.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.hotel.entity.Chambre;
import tn.enit.touroperateur.hotel.repository.ChambreRepository;

import java.math.BigDecimal;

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
 * Nominal behaviour, one test per use case UC-H1 … UC-H8 (doc 02, section 3).
 * Seed: 1 SIMPLE (cap 1, 10 free, 120.00), 2 DOUBLE (cap 2, 15, 180.00),
 * 3 TRIPLE (cap 3, 6, 240.00), 4 SUITE (cap 4, 2, 450.00). Every test is rolled back.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ChambreNominalTest {

    private static final String URL = "/api/v1/chambres";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ChambreRepository repository;

    private ResultActions postJson(String url, String json) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions putJson(String url, String json) throws Exception {
        return mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private Chambre enBase(long id) {
        return repository.findById(id).orElseThrow();
    }

    @Test
    void ucH1_creer_repond201AvecLocation() throws Exception {
        postJson(URL, "{\"type\":\"FAMILIALE\",\"capacite\":5,\"nombreDisponible\":3,\"prix\":520.00}")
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
    void ucH2_lister_toutesPuisFiltreesParCapacite() throws Exception {
        mvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(4)));

        mvc.perform(get(URL).param("capaciteMin", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].type", containsInAnyOrder("TRIPLE", "SUITE")));
    }

    @Test
    void ucH3_lire_renvoieLaCategorie() throws Exception {
        mvc.perform(get(URL + "/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.type").value("DOUBLE"))
                .andExpect(jsonPath("$.capacite").value(2))
                .andExpect(jsonPath("$.nombreDisponible").value(15))
                .andExpect(jsonPath("$.prix").value(180.00));
    }

    @Test
    void ucH4_modifier_renvoieLaCategorieModifiee() throws Exception {
        putJson(URL + "/2", "{\"type\":\"DOUBLE\",\"capacite\":2,\"nombreDisponible\":20,\"prix\":175.00}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.nombreDisponible").value(20))
                .andExpect(jsonPath("$.prix").value(175.00));

        Chambre modifiee = enBase(2);
        assertThat(modifiee.getNombreDisponible()).isEqualTo(20);
        assertThat(modifiee.getPrix()).isEqualByComparingTo(new BigDecimal("175.00"));
    }

    @Test
    void ucH5_supprimer_repond204() throws Exception {
        mvc.perform(delete(URL + "/1"))
                .andExpect(status().isNoContent());

        assertThat(repository.findById(1L)).isEmpty();
    }

    @Test
    void ucH6_disponibilite_booleensEtPrixTotal_sansToucherAuStock() throws Exception {
        mvc.perform(get(URL + "/2/disponibilite").param("chambres", "2").param("personnes", "4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chambreId").value(2))
                .andExpect(jsonPath("$.type").value("DOUBLE"))
                .andExpect(jsonPath("$.nombreDemande").value(2))
                .andExpect(jsonPath("$.nombreDisponible").value(15))
                .andExpect(jsonPath("$.disponible").value(true))
                .andExpect(jsonPath("$.capaciteSuffisante").value(true))
                .andExpect(jsonPath("$.prixTotal").value(360.00));

        // pas assez de chambres ni de places → toujours 200, booléens à false
        mvc.perform(get(URL + "/4/disponibilite").param("chambres", "3").param("personnes", "13"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.disponible").value(false))
                .andExpect(jsonPath("$.capaciteSuffisante").value(false));

        // sans "personnes" → capaciteSuffisante vaut true
        mvc.perform(get(URL + "/1/disponibilite").param("chambres", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.capaciteSuffisante").value(true))
                .andExpect(jsonPath("$.prixTotal").value(120.00));

        assertThat(enBase(2).getNombreDisponible()).isEqualTo(15);
    }

    @Test
    void ucH7_reserver_diminueLeStock() throws Exception {
        postJson(URL + "/2/reserver", "{\"nombreChambres\":2,\"nombrePersonnes\":4}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.nombreDisponible").value(13));

        assertThat(enBase(2).getNombreDisponible()).isEqualTo(13);
    }

    @Test
    void ucH8_liberer_augmenteLeStock() throws Exception {
        postJson(URL + "/2/liberer", "{\"nombreChambres\":2}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.nombreDisponible").value(17));

        assertThat(enBase(2).getNombreDisponible()).isEqualTo(17);
    }
}
