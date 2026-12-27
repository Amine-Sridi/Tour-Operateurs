package tn.enit.touroperateur.paiement.exception;

import org.springframework.http.HttpStatus;
import java.math.BigDecimal;

public class SoldeInsuffisantException extends BusinessException {
    public SoldeInsuffisantException(String numero, BigDecimal montant) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "SOLDE_INSUFFISANT",
                "Le solde du compte " + numero + " ne couvre pas " + montant.toPlainString());
    }
}
