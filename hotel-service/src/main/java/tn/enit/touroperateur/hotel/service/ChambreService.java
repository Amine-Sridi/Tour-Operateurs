package tn.enit.touroperateur.hotel.service;

import tn.enit.touroperateur.hotel.dto.ChambreRequest;
import tn.enit.touroperateur.hotel.dto.ChambreResponse;
import tn.enit.touroperateur.hotel.dto.DisponibiliteResponse;
import tn.enit.touroperateur.hotel.dto.LiberationChambreRequest;
import tn.enit.touroperateur.hotel.dto.ReservationChambreRequest;

import java.util.List;

public interface ChambreService {

    ChambreResponse create(ChambreRequest req);

    List<ChambreResponse> findAll(Integer capaciteMin);

    ChambreResponse findById(Long id);

    ChambreResponse update(Long id, ChambreRequest req);

    void delete(Long id);

    DisponibiliteResponse verifierDisponibilite(Long id, int nombreChambres, Integer nombrePersonnes);

    ChambreResponse reserver(Long id, ReservationChambreRequest req);

    ChambreResponse liberer(Long id, LiberationChambreRequest req);
}
