package tn.enit.touroperateur.tour.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tn.enit.touroperateur.tour.entity.Reservation;
import tn.enit.touroperateur.tour.entity.StatutReservation;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ReservationRepository extends JpaRepository<Reservation, String> {

    Optional<Reservation> findByProprietaireAndCleIdempotence(String proprietaire, String cleIdempotence);

    Optional<Reservation> findByIdAndProprietaire(String id, String proprietaire);

    List<Reservation> findByProprietaireOrderByCreeLeDesc(String proprietaire, Pageable page);

    long countByStatut(StatutReservation statut);

    /** Sagas inachevées que personne ne fait avancer. */
    @Query("""
            select r.id from Reservation r
            where r.statut in :statuts
              and (r.verrouJusqua is null or r.verrouJusqua < :maintenant)
              and (r.prochaineReprise is null or r.prochaineReprise <= :maintenant)
            order by r.majLe""")
    List<String> aReprendre(@Param("statuts") Collection<StatutReservation> statuts,
                            @Param("maintenant") Instant maintenant, Pageable page);
}
