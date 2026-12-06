package tn.enit.touroperateur.vols.dto;

import java.math.BigDecimal;

public record CreateVolRequest(String numero, Integer nombreSiegesDisponibles, BigDecimal prix) {}
