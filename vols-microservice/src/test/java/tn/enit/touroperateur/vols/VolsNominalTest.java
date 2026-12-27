package tn.enit.touroperateur.vols;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** One test per nominal case UC-V1 to UC-V8 of docs/04, on the flights of data.sql. Each test is rolled back. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:nominal;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@Transactional
class VolsNominalTest {

    private static final String VOLS = "/api/v1/vols";

    @Autowired
    private MockMvc mvc;

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void ucV1_create() throws Exception {
        mvc.perform(json(post(VOLS), "{\"numero\":\"BJ555\",\"nombreSiegesDisponibles\":60,\"prix\":180.00}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", VOLS + "/BJ555"))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.numero").value("BJ555"))
                .andExpect(jsonPath("$.nombreSiegesDisponibles").value(60))
                .andExpect(jsonPath("$.prix").value(180.00));
    }

    @Test
    void ucV2_list() throws Exception {
        mvc.perform(get(VOLS)).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].numero", hasItem("AF1145")));
        mvc.perform(get(VOLS).param("siegesMin", "100")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].numero", hasItem("TU712")))
                .andExpect(jsonPath("$[*].nombreSiegesDisponibles", everyItem(greaterThanOrEqualTo(100))));
    }

    @Test
    void ucV3_read() throws Exception {
        mvc.perform(get(VOLS + "/TU712")).andExpect(status().isOk())
                .andExpect(jsonPath("$.nombreSiegesDisponibles").value(150))
                .andExpect(jsonPath("$.prix").value(320.00));
    }

    @Test
    void ucV4_update() throws Exception {
        mvc.perform(json(put(VOLS + "/TU712"), "{\"nombreSiegesDisponibles\":140,\"prix\":299.00}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombreSiegesDisponibles").value(140))
                .andExpect(jsonPath("$.prix").value(299.00));
    }

    @Test
    void ucV5_delete() throws Exception {
        mvc.perform(delete(VOLS + "/TU214")).andExpect(status().isNoContent())
                .andExpect(content().string(""));
    }

    @Test
    void ucV6_checkSeats() throws Exception {
        mvc.perform(get(VOLS + "/TU712/disponibilite").param("sieges", "3")).andExpect(status().isOk())
                .andExpect(jsonPath("$.numero").value("TU712"))
                .andExpect(jsonPath("$.nombreDemande").value(3))
                .andExpect(jsonPath("$.nombreDisponible").value(150))
                .andExpect(jsonPath("$.disponible").value(true))
                .andExpect(jsonPath("$.prixTotal").value(960.00));
    }

    @Test
    void ucV7_reserve() throws Exception {
        mvc.perform(json(post(VOLS + "/TU712/reserver"), "{\"nombreSieges\":3}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.nombreSiegesDisponibles").value(147));
    }

    @Test
    void ucV8_release() throws Exception {
        mvc.perform(json(post(VOLS + "/TU712/liberer"), "{\"nombreSieges\":3}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.nombreSiegesDisponibles").value(153));
    }

    /** The key is limited to 100 characters: a longer one is a client error, not a conflict to retry. */
    @Test
    void idempotencyKeyLength() throws Exception {
        for (String action : new String[]{"/reserver", "/liberer"}) {
            mvc.perform(json(post(VOLS + "/TU712" + action), "{\"nombreSieges\":1}")
                            .header("Idempotency-Key", "k".repeat(101)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        mvc.perform(json(post(VOLS + "/TU712/reserver"), "{\"nombreSieges\":1}")
                        .header("Idempotency-Key", "k".repeat(100)))
                .andExpect(status().isOk());
    }

    @Test
    void openApiShowsTheRealSuccessCodes() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/vols'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/vols/{numero}'].delete.responses['204']").exists());
    }
}
