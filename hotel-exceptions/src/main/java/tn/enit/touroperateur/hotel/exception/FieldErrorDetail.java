package tn.enit.touroperateur.hotel.exception;

/** One invalid field, only used for {@code VALIDATION_ERROR}. */
public record FieldErrorDetail(String field, String message) {}
