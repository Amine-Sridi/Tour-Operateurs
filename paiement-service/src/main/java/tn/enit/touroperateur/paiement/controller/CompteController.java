package tn.enit.touroperateur.paiement.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tn.enit.touroperateur.paiement.dto.*;
import tn.enit.touroperateur.paiement.exception.ErrorResponse;
import tn.enit.touroperateur.paiement.service.CompteService;

@RestController
@RequestMapping("/api/v1/comptes")
@Validated
@Tag(name = "Comptes", description = "Comptes bancaires et operations de paiement")
public class CompteController {

    private final CompteService service;

    public CompteController(CompteService service) {
        this.service = service;
    }

    @Operation(summary = "P1 - Creer un compte")
    @ApiResponse(responseCode = "201", description = "Compte cree")
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR ou MALFORMED_REQUEST",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "COMPTE_ALREADY_EXISTS ou DATA_INTEGRITY_VIOLATION",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping
    public ResponseEntity<CompteResponse> create(@Valid @RequestBody CreateCompteRequest req) {
        CompteResponse created = service.createCompte(req);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{numero}").buildAndExpand(created.numero()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @Operation(summary = "P2 - Lister les comptes")
    @ApiResponse(responseCode = "200", description = "Liste des comptes")
    @GetMapping
    public ResponseEntity<List<CompteResponse>> getAll() {
        return ResponseEntity.ok(service.getAllComptes());
    }

    @Operation(summary = "P3 - Lire un compte")
    @ApiResponse(responseCode = "200", description = "Compte")
    @ApiResponse(responseCode = "404", description = "COMPTE_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @GetMapping("/{numero}")
    public ResponseEntity<CompteResponse> getOne(@PathVariable String numero) {
        return ResponseEntity.ok(service.getCompte(numero));
    }

    @Operation(summary = "P4 - Corriger le solde")
    @ApiResponse(responseCode = "200", description = "Solde corrige")
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR ou MALFORMED_REQUEST",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "COMPTE_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "CONCURRENT_MODIFICATION ou DATA_INTEGRITY_VIOLATION",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PutMapping("/{numero}")
    public ResponseEntity<CompteResponse> updateSolde(@PathVariable String numero,
                                                      @Valid @RequestBody UpdateSoldeRequest req) {
        return ResponseEntity.ok(service.updateSolde(numero, req));
    }

    @Operation(summary = "P5 - Supprimer un compte")
    @ApiResponse(responseCode = "204", description = "Compte supprime")
    @ApiResponse(responseCode = "404", description = "COMPTE_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "CONCURRENT_MODIFICATION ou DATA_INTEGRITY_VIOLATION",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @DeleteMapping("/{numero}")
    public ResponseEntity<Void> delete(@PathVariable String numero) {
        service.deleteCompte(numero);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "P6 - Debiter un compte")
    @ApiResponse(responseCode = "200", description = "Compte debite, ou debit deja fait avec cette cle")
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR ou MALFORMED_REQUEST",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "COMPTE_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "CONCURRENT_MODIFICATION, DATA_INTEGRITY_VIOLATION ou IDEMPOTENCY_KEY_REUSED",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "422", description = "SOLDE_INSUFFISANT",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping("/{numero}/debit")
    public ResponseEntity<CompteResponse> debit(@PathVariable String numero, @Valid @RequestBody MontantRequest req,
            @RequestHeader(value = "Idempotency-Key", required = false) @Size(min = 1, max = 100) String cle) {
        return ResponseEntity.ok(service.debiter(numero, req, cle));
    }

    @Operation(summary = "P7 - Crediter un compte")
    @ApiResponse(responseCode = "200", description = "Compte credite, ou credit deja fait avec cette cle")
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR ou MALFORMED_REQUEST",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "COMPTE_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "CONCURRENT_MODIFICATION, DATA_INTEGRITY_VIOLATION ou IDEMPOTENCY_KEY_REUSED",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping("/{numero}/credit")
    public ResponseEntity<CompteResponse> credit(@PathVariable String numero, @Valid @RequestBody MontantRequest req,
            @RequestHeader(value = "Idempotency-Key", required = false) @Size(min = 1, max = 100) String cle) {
        return ResponseEntity.ok(service.crediter(numero, req, cle));
    }

    @Operation(summary = "P8 - Virement entre deux comptes")
    @ApiResponse(responseCode = "200", description = "Virement effectue")
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR ou MALFORMED_REQUEST",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "COMPTE_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "CONCURRENT_MODIFICATION ou DATA_INTEGRITY_VIOLATION",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "422", description = "SOLDE_INSUFFISANT ou VIREMENT_MEME_COMPTE",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping("/virement")
    public ResponseEntity<VirementResponse> virement(@Valid @RequestBody VirementRequest req) {
        return ResponseEntity.ok(service.virement(req));
    }

    @Operation(summary = "P9 - Verifier si le solde est suffisant")
    @ApiResponse(responseCode = "200", description = "Reponse, suffisant ou non")
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR, INVALID_PARAMETER ou MISSING_PARAMETER",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "COMPTE_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @GetMapping("/{numero}/solde-suffisant")
    public ResponseEntity<SoldeCheckResponse> soldeSuffisant(@PathVariable String numero,
                                                             @RequestParam @Positive @Digits(integer = 13, fraction = 2) BigDecimal montant) {
        return ResponseEntity.ok(service.soldeSuffisant(numero, montant));
    }

    @Operation(summary = "P10 - Historique des operations (plus recentes d'abord)")
    @ApiResponse(responseCode = "200", description = "Operations du compte")
    @ApiResponse(responseCode = "404", description = "COMPTE_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @GetMapping("/{numero}/operations")
    public ResponseEntity<List<OperationResponse>> operations(@PathVariable String numero) {
        return ResponseEntity.ok(service.getOperations(numero));
    }
}
