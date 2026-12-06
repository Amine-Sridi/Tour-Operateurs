package tn.enit.touroperateur.hotel.validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tn.enit.touroperateur.hotel.entity.Chambre;
import tn.enit.touroperateur.hotel.exception.BusinessException;
import tn.enit.touroperateur.hotel.exception.CapaciteInsuffisanteException;
import tn.enit.touroperateur.hotel.exception.ChambreTypeAlreadyExistsException;
import tn.enit.touroperateur.hotel.exception.ChambresIndisponiblesException;
import tn.enit.touroperateur.hotel.repository.ChambreRepository;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/** Unit tests of the business rules (doc 03, section 7.2). */
@ExtendWith(MockitoExtension.class)
class ChambreValidatorTest {

    @Mock
    private ChambreRepository repository;

    @InjectMocks
    private ChambreValidator validator;

    /** SUITE: capacity 4, 2 available. */
    private static Chambre suite() {
        Chambre suite = new Chambre("SUITE", 4, 2, new BigDecimal("450.00"));
        suite.setId(4L);
        return suite;
    }

    @Test
    void assertTypeUnique_newType_ok() {
        when(repository.existsByType("QUAD")).thenReturn(false);
        assertThatCode(() -> validator.assertTypeUnique("QUAD")).doesNotThrowAnyException();
    }

    @Test
    void assertTypeUnique_existingType_throws409() {
        when(repository.existsByType("DOUBLE")).thenReturn(true);
        assertThatThrownBy(() -> validator.assertTypeUnique("DOUBLE"))
                .isInstanceOf(ChambreTypeAlreadyExistsException.class)
                .hasMessage("Le type de chambre 'DOUBLE' existe déjà")
                .satisfies(ex -> {
                    assertThat(((BusinessException) ex).getStatus().value()).isEqualTo(409);
                    assertThat(((BusinessException) ex).getCode()).isEqualTo("CHAMBRE_TYPE_ALREADY_EXISTS");
                });
    }

    @Test
    void assertTypeUniqueForUpdate_ownType_ok() {
        when(repository.existsByTypeAndIdNot("SIMPLE", 1L)).thenReturn(false);
        assertThatCode(() -> validator.assertTypeUniqueForUpdate(1L, "SIMPLE")).doesNotThrowAnyException();
    }

    @Test
    void assertTypeUniqueForUpdate_typeOfAnotherRow_throws() {
        when(repository.existsByTypeAndIdNot("DOUBLE", 1L)).thenReturn(true);
        assertThatThrownBy(() -> validator.assertTypeUniqueForUpdate(1L, "DOUBLE"))
                .isInstanceOf(ChambreTypeAlreadyExistsException.class);
    }

    @Test
    void assertDisponibilite_enoughOrExactStock_ok() {
        assertThatCode(() -> validator.assertDisponibilite(suite(), 1)).doesNotThrowAnyException();
        assertThatCode(() -> validator.assertDisponibilite(suite(), 2)).doesNotThrowAnyException();
    }

    @Test
    void assertDisponibilite_notEnoughStock_throws422() {
        assertThatThrownBy(() -> validator.assertDisponibilite(suite(), 3))
                .isInstanceOf(ChambresIndisponiblesException.class)
                .hasMessage("Chambre 4 (SUITE): 3 demandées, 2 disponibles")
                .satisfies(ex -> {
                    assertThat(((BusinessException) ex).getStatus().value()).isEqualTo(422);
                    assertThat(((BusinessException) ex).getCode()).isEqualTo("CHAMBRES_INDISPONIBLES");
                });
    }

    @Test
    void assertCapacite_noNombrePersonnes_ok() {
        assertThatCode(() -> validator.assertCapacite(suite(), 1, null)).doesNotThrowAnyException();
    }

    @Test
    void assertCapacite_enoughOrExactCapacity_ok() {
        assertThatCode(() -> validator.assertCapacite(suite(), 2, 7)).doesNotThrowAnyException();
        assertThatCode(() -> validator.assertCapacite(suite(), 2, 8)).doesNotThrowAnyException();
    }

    @Test
    void assertCapacite_tooManyPersons_throws422() {
        assertThatThrownBy(() -> validator.assertCapacite(suite(), 2, 9))
                .isInstanceOf(CapaciteInsuffisanteException.class)
                .hasMessage("2 chambre(s) de capacité 4 pour 9 personnes")
                .satisfies(ex -> {
                    assertThat(((BusinessException) ex).getStatus().value()).isEqualTo(422);
                    assertThat(((BusinessException) ex).getCode()).isEqualTo("CAPACITE_INSUFFISANTE");
                });
    }
}
