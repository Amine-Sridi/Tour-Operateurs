package tn.enit.touroperateur.tour.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import tn.enit.touroperateur.tour.dto.*;
import tn.enit.touroperateur.tour.entity.Reservation;
import tn.enit.touroperateur.tour.entity.StatutReservation;
import tn.enit.touroperateur.tour.exception.ErrorResponse;
import tn.enit.touroperateur.tour.exception.GlobalExceptionHandler;
import tn.enit.touroperateur.tour.securite.FiltreAcces;
import tn.enit.touroperateur.tour.service.DevisService;
import tn.enit.touroperateur.tour.service.ReservationService;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
@Validated
@Tag(name = "Réservations de tour")
public class ReservationController {

    private static final String BASE = "/api/v1/reservations/";

    private final ReservationService service;
    private final DevisService devis;

    public ReservationController(ReservationService service, DevisService devis) {
        this.service = service;
        this.devis = devis;
    }

    @Operation(summary = "T2 - Disponibilité et prix d'un tour (vol + hôtel)")
    @GetMapping("/devis")
    public DevisResponse devis(@RequestParam @Pattern(regexp = "^[A-Z0-9]{3,10}$") String vol,
                               @RequestParam @Min(1) @Max(50) int sieges,
                               @RequestParam @Positive long chambreId,
                               @RequestParam @Min(1) @Max(50) int chambres,
                               @RequestParam @Min(1) @Max(100) int personnes) {
        return devis.calculer(vol, sieges, chambreId, chambres, personnes);
    }

    @Operation(summary = "T3 - Réserver un tour (saga vol, hôtel, paiement)")
    @ApiResponse(responseCode = "201", description = "Réservation confirmée",
            content = @Content(schema = @Schema(implementation = ReservationResponse.class)))
    @ApiResponse(responseCode = "200", description = "Clé d'idempotence déjà utilisée : réservation existante",
            content = @Content(schema = @Schema(implementation = ReservationResponse.class)))
    @ApiResponse(responseCode = "202", description = "Issue pas encore connue, à suivre avec l'en-tête Location",
            content = @Content(schema = @Schema(implementation = ReservationResponse.class)))
    @ApiResponse(responseCode = "409", description = "Clé d'idempotence réutilisée pour une autre demande",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "422", description = "Refus métier, tout est annulé",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "503", description = "Service en panne, tout est annulé",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping("/reservations")
    public ResponseEntity<Object> reserver(
            @Parameter(description = "Identifiant unique de la demande, à renvoyer tel quel en cas de nouvel essai")
            @RequestHeader(value = "Idempotency-Key", required = false)
            @Pattern(regexp = "^[A-Za-z0-9_-]{8,80}$") String cle,
            @Valid @RequestBody ReservationRequest req,
            @Parameter(hidden = true) @RequestAttribute(FiltreAcces.UTILISATEUR) String utilisateur,
            HttpServletRequest http) {
        ReservationService.Resultat resultat = service.reserver(utilisateur, cle, req);
        return repondre(resultat.reservation(), resultat.rejouee(), http);
    }

    @Operation(summary = "T4 - Mes réservations, de la plus récente à la plus ancienne")
    @GetMapping("/reservations")
    public List<ReservationResponse> lister(
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int taille,
            @Parameter(hidden = true) @RequestAttribute(FiltreAcces.UTILISATEUR) String utilisateur) {
        return service.lister(utilisateur, page, taille).stream().map(ReservationResponse::de).toList();
    }

    @Operation(summary = "T5 - État d'une réservation")
    @GetMapping("/reservations/{id}")
    public ReservationResponse lire(@PathVariable String id,
                                    @Parameter(hidden = true) @RequestAttribute(FiltreAcces.UTILISATEUR) String utilisateur) {
        return ReservationResponse.de(service.lire(utilisateur, id));
    }

    @Operation(summary = "T6 - Journal de la saga")
    @GetMapping("/reservations/{id}/journal")
    public List<EvenementResponse> journal(@PathVariable String id,
                                           @Parameter(hidden = true) @RequestAttribute(FiltreAcces.UTILISATEUR) String utilisateur) {
        return service.journal(utilisateur, id);
    }

    @Operation(summary = "T7 - Annuler une réservation confirmée (sièges, chambres et argent rendus)")
    @ApiResponse(responseCode = "200", description = "Réservation annulée")
    @ApiResponse(responseCode = "202", description = "Annulation en cours, un service est en panne")
    @PostMapping("/reservations/{id}/annuler")
    public ResponseEntity<ReservationResponse> annuler(
            @PathVariable String id,
            @Parameter(hidden = true) @RequestAttribute(FiltreAcces.UTILISATEUR) String utilisateur) {
        Reservation r = service.annuler(utilisateur, id);
        HttpStatus statut = r.getStatut().estTransitoire() ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(statut).location(URI.create(BASE + id)).body(ReservationResponse.de(r));
    }

    private static ResponseEntity<Object> repondre(Reservation r, boolean rejouee, HttpServletRequest http) {
        URI location = URI.create(BASE + r.getId());
        return switch (r.getStatut()) {
            case CONFIRMEE -> ResponseEntity.status(rejouee ? HttpStatus.OK : HttpStatus.CREATED)
                    .location(location).body(ReservationResponse.de(r));
            case ANNULEE -> ResponseEntity.ok().location(location).body(ReservationResponse.de(r));
            case EN_COURS, COMPENSATION_EN_COURS -> ResponseEntity.accepted()
                    .location(location).header("Retry-After", "5").body(ReservationResponse.de(r));
            case REFUSEE -> erreur(HttpStatus.UNPROCESSABLE_ENTITY, r, location, http);
            case ECHOUEE -> erreur(HttpStatus.SERVICE_UNAVAILABLE, r, location, http);
            case INTERVENTION_REQUISE -> erreur(HttpStatus.INTERNAL_SERVER_ERROR, r, location, http);
        };
    }

    private static ResponseEntity<Object> erreur(HttpStatus statut, Reservation r, URI location, HttpServletRequest http) {
        ResponseEntity.BodyBuilder b = ResponseEntity.status(statut).location(location);
        if (statut == HttpStatus.SERVICE_UNAVAILABLE) {
            b.header("Retry-After", "10");
        }
        return b.body(GlobalExceptionHandler.corps(statut, r.getCodeErreur(), r.getMessageErreur(), http, List.of()));
    }
}
