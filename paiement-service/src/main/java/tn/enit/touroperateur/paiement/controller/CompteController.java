package tn.enit.touroperateur.paiement.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tn.enit.touroperateur.paiement.dto.*;
import tn.enit.touroperateur.paiement.service.CompteService;

@RestController
@RequestMapping("/api/v1/comptes")
@Tag(name = "Comptes", description = "Comptes bancaires et operations de paiement")
public class CompteController {

    private final CompteService service;

    public CompteController(CompteService service) {
        this.service = service;
    }

    @Operation(summary = "P1 - Creer un compte")
    @PostMapping
    public ResponseEntity<CompteResponse> create(@RequestBody CreateCompteRequest req) {
        CompteResponse created = service.createCompte(req);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{numero}").buildAndExpand(created.numero()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @Operation(summary = "P2 - Lister les comptes")
    @GetMapping
    public ResponseEntity<List<CompteResponse>> getAll() {
        return ResponseEntity.ok(service.getAllComptes());
    }

    @Operation(summary = "P3 - Lire un compte")
    @GetMapping("/{numero}")
    public ResponseEntity<CompteResponse> getOne(@PathVariable String numero) {
        return ResponseEntity.ok(service.getCompte(numero));
    }

    @Operation(summary = "P4 - Corriger le solde")
    @PutMapping("/{numero}")
    public ResponseEntity<CompteResponse> updateSolde(@PathVariable String numero,
                                                      @RequestBody UpdateSoldeRequest req) {
        return ResponseEntity.ok(service.updateSolde(numero, req));
    }

    @Operation(summary = "P5 - Supprimer un compte")
    @DeleteMapping("/{numero}")
    public ResponseEntity<Void> delete(@PathVariable String numero) {
        service.deleteCompte(numero);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "P6 - Debiter un compte")
    @PostMapping("/{numero}/debit")
    public ResponseEntity<CompteResponse> debit(@PathVariable String numero, @RequestBody MontantRequest req) {
        return ResponseEntity.ok(service.debiter(numero, req));
    }

    @Operation(summary = "P7 - Crediter un compte")
    @PostMapping("/{numero}/credit")
    public ResponseEntity<CompteResponse> credit(@PathVariable String numero, @RequestBody MontantRequest req) {
        return ResponseEntity.ok(service.crediter(numero, req));
    }

    @Operation(summary = "P8 - Virement entre deux comptes")
    @PostMapping("/virement")
    public ResponseEntity<VirementResponse> virement(@RequestBody VirementRequest req) {
        return ResponseEntity.ok(service.virement(req));
    }

    @Operation(summary = "P9 - Verifier si le solde est suffisant")
    @GetMapping("/{numero}/solde-suffisant")
    public ResponseEntity<SoldeCheckResponse> soldeSuffisant(@PathVariable String numero,
                                                             @RequestParam BigDecimal montant) {
        return ResponseEntity.ok(service.soldeSuffisant(numero, montant));
    }

    @Operation(summary = "P10 - Historique des operations (plus recentes d'abord)")
    @GetMapping("/{numero}/operations")
    public ResponseEntity<List<OperationResponse>> operations(@PathVariable String numero) {
        return ResponseEntity.ok(service.getOperations(numero));
    }
}
