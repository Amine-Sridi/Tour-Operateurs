package tn.enit.touroperateur.hotel.exception;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tn.enit.touroperateur.hotel.controller.ChambreController;
import tn.enit.touroperateur.hotel.service.ChambreService;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static tn.enit.touroperateur.hotel.exception.ErrorBodyMatchers.errorBody;

/** T14 … T24 (doc 03, section 10): input errors are rejected before reaching the service. */
@WebMvcTest(ChambreController.class)
class ChambreValidationErrorsTest {

    private static final String BASE = "/api/v1/chambres";

    @Autowired
    private MockMvc mvc;

    @MockBean
    private ChambreService service;

    @AfterEach
    void serviceNeverCalled() {
        verifyNoInteractions(service);
    }

    private static String chambre(String type, String capacite, String nombreDisponible, String prix) {
        return "{ \"type\": " + type + ", \"capacite\": " + capacite
                + ", \"nombreDisponible\": " + nombreDisponible + ", \"prix\": " + prix + " }";
    }

    @Test
    void t14_create_blankType_validationErrorOnType() throws Exception {
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(chambre("\"\"", "2", "5", "100.00")))
                .andExpect(errorBody(400, "VALIDATION_ERROR", BASE))
                .andExpect(jsonPath("$.details[0].field").value("type"))
                .andExpect(jsonPath("$.details[*].field", everyItem(is("type"))));
    }

    @Test
    void t15_create_capaciteZero_validationError() throws Exception {
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(chambre("\"QUAD\"", "0", "5", "100.00")))
                .andExpect(errorBody(400, "VALIDATION_ERROR", BASE))
                .andExpect(jsonPath("$.details", hasSize(1)))
                .andExpect(jsonPath("$.details[0].field").value("capacite"));
    }

    @Test
    void t16_create_nombreDisponibleNegative_validationError() throws Exception {
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(chambre("\"QUAD\"", "2", "-1", "100.00")))
                .andExpect(errorBody(400, "VALIDATION_ERROR", BASE))
                .andExpect(jsonPath("$.details[0].field").value("nombreDisponible"));
    }

    @Test
    void t17_create_prixNegative_validationError() throws Exception {
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(chambre("\"QUAD\"", "2", "5", "-5")))
                .andExpect(errorBody(400, "VALIDATION_ERROR", BASE))
                .andExpect(jsonPath("$.details[0].field").value("prix"));
    }

    @Test
    void t18_reserver_zeroChambres_validationError() throws Exception {
        mvc.perform(post(BASE + "/1/reserver").contentType(MediaType.APPLICATION_JSON).content("{\"nombreChambres\":0}"))
                .andExpect(errorBody(400, "VALIDATION_ERROR", BASE + "/1/reserver"))
                .andExpect(jsonPath("$.details[0].field").value("nombreChambres"));
    }

    @Test
    void t19_liberer_emptyBody_validationError() throws Exception {
        mvc.perform(post(BASE + "/1/liberer").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(errorBody(400, "VALIDATION_ERROR", BASE + "/1/liberer"))
                .andExpect(jsonPath("$.details[0].field").value("nombreChambres"));
    }

    @Test
    void t20_disponibilite_zeroChambres_validationError() throws Exception {
        mvc.perform(get(BASE + "/1/disponibilite").param("chambres", "0"))
                .andExpect(errorBody(400, "VALIDATION_ERROR", BASE + "/1/disponibilite"))
                .andExpect(jsonPath("$.details[0].field").value("chambres"));
    }

    @Test
    void t20b_disponibilite_zeroPersonnes_validationError() throws Exception {
        mvc.perform(get(BASE + "/1/disponibilite").param("chambres", "1").param("personnes", "0"))
                .andExpect(errorBody(400, "VALIDATION_ERROR", BASE + "/1/disponibilite"))
                .andExpect(jsonPath("$.details[0].field").value("personnes"));
    }

    @Test
    void t21_list_negativeCapaciteMin_validationError() throws Exception {
        mvc.perform(get(BASE).param("capaciteMin", "-1"))
                .andExpect(errorBody(400, "VALIDATION_ERROR", BASE))
                .andExpect(jsonPath("$.details[0].field").value("capaciteMin"));
    }

    @Test
    void t21b_list_capaciteMinNotANumber_invalidParameter() throws Exception {
        mvc.perform(get(BASE).param("capaciteMin", "abc"))
                .andExpect(errorBody(400, "INVALID_PARAMETER", BASE));
    }

    @Test
    void t22_disponibilite_missingChambres_missingParameter() throws Exception {
        mvc.perform(get(BASE + "/1/disponibilite"))
                .andExpect(errorBody(400, "MISSING_PARAMETER", BASE + "/1/disponibilite"))
                .andExpect(jsonPath("$.details", hasSize(0)));
    }

    @Test
    void t23_getOne_nonNumericId_invalidParameter() throws Exception {
        mvc.perform(get(BASE + "/abc"))
                .andExpect(errorBody(400, "INVALID_PARAMETER", BASE + "/abc"));
    }

    @Test
    void t24_create_wrongFieldType_malformedRequest() throws Exception {
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content("{\"capacite\":\"deux\"}"))
                .andExpect(errorBody(400, "MALFORMED_REQUEST", BASE));
    }

    @Test
    void t24b_create_brokenJson_malformedRequest() throws Exception {
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content("{\"type\": \"QUAD\", "))
                .andExpect(errorBody(400, "MALFORMED_REQUEST", BASE));
    }
}
