package tn.enit.touroperateur.paiement.service;

import java.math.BigDecimal;
import java.util.List;
import tn.enit.touroperateur.paiement.dto.*;

public interface CompteService {

    CompteResponse createCompte(CreateCompteRequest req);

    List<CompteResponse> getAllComptes();

    CompteResponse getCompte(String numero);

    CompteResponse updateSolde(String numero, UpdateSoldeRequest req);

    void deleteCompte(String numero);

    CompteResponse debiter(String numero, MontantRequest req);

    CompteResponse crediter(String numero, MontantRequest req);

    VirementResponse virement(VirementRequest req);

    SoldeCheckResponse soldeSuffisant(String numero, BigDecimal montant);

    List<OperationResponse> getOperations(String numero);
}
