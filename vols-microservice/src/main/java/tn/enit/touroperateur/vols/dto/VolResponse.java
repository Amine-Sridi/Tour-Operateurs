package tn.enit.touroperateur.vols.dto;

import tn.enit.touroperateur.vols.entity.Vol;

import java.math.BigDecimal;

public record VolResponse(Long id, String numero, int nombreSiegesDisponibles, BigDecimal prix) {

    public static VolResponse from(Vol v) {
        return new VolResponse(v.getId(), v.getNumero(), v.getNombreSiegesDisponibles(), v.getPrix());
    }
}
