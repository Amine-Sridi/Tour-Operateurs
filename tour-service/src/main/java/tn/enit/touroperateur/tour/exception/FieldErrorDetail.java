package tn.enit.touroperateur.tour.exception;

/** One invalid field or parameter of a VALIDATION_ERROR. */
public record FieldErrorDetail(String field, String message) {
}
