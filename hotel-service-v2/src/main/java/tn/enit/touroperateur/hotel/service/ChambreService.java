package tn.enit.touroperateur.hotel.service;

import tn.enit.touroperateur.hotel.dto.ChambreRequest;
import tn.enit.touroperateur.hotel.dto.ChambreResponse;
import tn.enit.touroperateur.hotel.dto.DisponibiliteResponse;
import tn.enit.touroperateur.hotel.dto.LiberationChambreRequest;
import tn.enit.touroperateur.hotel.dto.ReservationChambreRequest;

import java.util.List;

/** Use cases of the hotel service (UC-H1 … UC-H8). */
public interface ChambreService {

    /** UC-H1: creates a room category. */
    ChambreResponse create(ChambreRequest req);

    /** UC-H2: every category, or only those holding at least {@code capaciteMin} people. */
    List<ChambreResponse> findAll(Integer capaciteMin);

    /** UC-H3: one category. */
    ChambreResponse findById(Long id);

    /** UC-H4: replaces every field of a category. */
    ChambreResponse update(Long id, ChambreRequest req);

    /** UC-H5: deletes a category. */
    void delete(Long id);

    /** UC-H6: can {@code nombreChambres} rooms be booked (for {@code nombrePersonnes} people)? Changes nothing. */
    DisponibiliteResponse verifierDisponibilite(Long id, int nombreChambres, Integer nombrePersonnes);

    /** UC-H7: takes rooms out of the stock. */
    ChambreResponse reserver(Long id, ReservationChambreRequest req, String cle);

    /** UC-H8: puts rooms back into the stock. */
    ChambreResponse liberer(Long id, LiberationChambreRequest req, String cle);
}
