package tn.enit.touroperateur.vols.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Body of reserver and liberer. */
public record SiegesRequest(@NotNull @Positive Integer nombreSieges) {}
