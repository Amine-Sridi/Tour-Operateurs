package tn.enit.touroperateur.paiement.exception;

/** One invalid field or parameter of a VALIDATION_ERROR. */
public record FieldErrorDetail(String field, String message) {
}
