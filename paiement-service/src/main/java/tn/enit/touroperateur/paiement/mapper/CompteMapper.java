package tn.enit.touroperateur.paiement.mapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import org.springframework.stereotype.Component;
import tn.enit.touroperateur.paiement.dto.CompteResponse;
import tn.enit.touroperateur.paiement.dto.CreateCompteRequest;
import tn.enit.touroperateur.paiement.dto.OperationResponse;
import tn.enit.touroperateur.paiement.entity.Compte;
import tn.enit.touroperateur.paiement.entity.Operation;

@Component
public class CompteMapper {

    public Compte toEntity(CreateCompteRequest r) {
        Compte c = new Compte();
        c.setNumero(r.numero());
        c.setSolde(r.soldeInitial().setScale(2, RoundingMode.HALF_UP));
        c.setDateCreation(LocalDateTime.now());
        return c;
    }

    public CompteResponse toResponse(Compte c) {
        return new CompteResponse(c.getId(), c.getNumero(), scale(c.getSolde()), c.getDateCreation());
    }

    public OperationResponse toResponse(Operation o) {
        return new OperationResponse(o.getId(), o.getType(), scale(o.getMontant()),
                scale(o.getSoldeApres()), o.getReference(), o.getDateOperation());
    }

    private static BigDecimal scale(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
