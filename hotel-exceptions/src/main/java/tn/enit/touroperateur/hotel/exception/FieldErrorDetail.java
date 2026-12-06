package tn.enit.touroperateur.hotel.exception;

/** One invalid field or parameter of a VALIDATION_ERROR. */
public record FieldErrorDetail(String field, String message) {
}
