package tn.enit.touroperateur.paiement.dto;

public record VirementResponse(CompteResponse source, CompteResponse destination, String reference) {}
