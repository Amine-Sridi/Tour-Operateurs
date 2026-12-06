package tn.enit.touroperateur.paiement;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

/** Un test par cas nominal UC-P1 ... UC-P10 (donnees de depart : data.sql). */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class CompteControllerTest {

    private static final String BASE = "/api/v1/comptes";

    @Autowired
    private MockMvc mvc;

    private org.springframework.test.web.servlet.ResultActions post(String url, String json) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void ucP1_creerCompte() throws Exception {
        post(BASE, "{\"numero\":\"CPT-0099\",\"soldeInitial\":250}")
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/v1/comptes/CPT-0099")))
                .andExpect(jsonPath("$.numero").value("CPT-0099"))
                .andExpect(jsonPath("$.solde").value(250.00));
        mvc.perform(get(BASE + "/CPT-0099/operations"))
                .andExpect(jsonPath("$[0].type").value("CREDIT"));
    }

    @Test
    void ucP2_listerComptes() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(3)));
    }

    @Test
    void ucP3_lireCompte() throws Exception {
        mvc.perform(get(BASE + "/CPT-0001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.solde").value(1500.00));
    }

    @Test
    void ucP4_corrigerSolde() throws Exception {
        mvc.perform(put(BASE + "/CPT-0001").contentType(MediaType.APPLICATION_JSON).content("{\"solde\":2000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.solde").value(2000.00));
        mvc.perform(get(BASE + "/CPT-0001/operations"))
                .andExpect(jsonPath("$[0].type").value("AJUSTEMENT"))
                .andExpect(jsonPath("$[0].montant").value(500.00));
    }

    @Test
    void ucP5_supprimerCompte() throws Exception {
        mvc.perform(delete(BASE + "/CPT-0002")).andExpect(status().isNoContent());
        mvc.perform(get(BASE)).andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void ucP6_debiter() throws Exception {
        post(BASE + "/CPT-0001/debit", "{\"montant\":450,\"reference\":\"BK-2026-0042\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.solde").value(1050.00));
    }

    @Test
    void ucP7_crediter() throws Exception {
        post(BASE + "/CPT-0001/credit", "{\"montant\":450,\"reference\":\"BK-2026-0042\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.solde").value(1950.00));
    }

    @Test
    void ucP8_virement() throws Exception {
        post(BASE + "/virement",
                "{\"compteSource\":\"CPT-0001\",\"compteDestination\":\"CPT-AGENCE\",\"montant\":200,\"reference\":\"BK-2026-0042\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source.solde").value(1300.00))
                .andExpect(jsonPath("$.destination.solde").value(10200.00))
                .andExpect(jsonPath("$.reference").value("BK-2026-0042"));
    }

    @Test
    void ucP9_soldeSuffisant() throws Exception {
        mvc.perform(get(BASE + "/CPT-0001/solde-suffisant").param("montant", "2000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suffisant").value(false));
        mvc.perform(get(BASE + "/CPT-0001/solde-suffisant").param("montant", "1500"))
                .andExpect(jsonPath("$.suffisant").value(true));
    }

    @Test
    void ucP10_historique() throws Exception {
        post(BASE + "/CPT-0001/credit", "{\"montant\":450,\"reference\":\"BK-1\"}");
        post(BASE + "/CPT-0001/debit", "{\"montant\":100,\"reference\":\"BK-2\"}");
        mvc.perform(get(BASE + "/CPT-0001/operations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].type").value("DEBIT"))
                .andExpect(jsonPath("$[0].soldeApres").value(1850.00))
                .andExpect(jsonPath("$[1].type").value("CREDIT"));
    }
}
