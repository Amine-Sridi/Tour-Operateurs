package tn.enit.touroperateur.hotel.exception;

import java.time.Instant;
import java.util.List;

/** Body of every error returned by the hotel service (doc 03, section 3). */
public record ErrorResponse(Instant timestamp, int status, String error, String code,
                            String message, String path, List<FieldErrorDetail> details) {}
