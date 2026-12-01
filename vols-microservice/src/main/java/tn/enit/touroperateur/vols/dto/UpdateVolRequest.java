package tn.enit.touroperateur.vols.dto;

import java.math.BigDecimal;

// numero is immutable
public record UpdateVolRequest(Integer nombreSiegesDisponibles, BigDecimal prix) {}
