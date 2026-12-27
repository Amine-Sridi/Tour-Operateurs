package tn.enit.touroperateur.vols.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import tn.enit.touroperateur.vols.dto.CreateVolRequest;
import tn.enit.touroperateur.vols.dto.DisponibiliteVolResponse;
import tn.enit.touroperateur.vols.dto.SiegesRequest;
import tn.enit.touroperateur.vols.dto.UpdateVolRequest;
import tn.enit.touroperateur.vols.dto.VolResponse;
import tn.enit.touroperateur.vols.service.VolService;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v1/vols")
@Validated
public class VolController {

    private final VolService service;

    public VolController(VolService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<VolResponse> create(@Valid @RequestBody CreateVolRequest req) {
        VolResponse created = service.create(req);
        return ResponseEntity.created(URI.create("/api/v1/vols/" + created.numero())).body(created);
    }

    @GetMapping
    public ResponseEntity<List<VolResponse>> getAll(@RequestParam(required = false) @PositiveOrZero Integer siegesMin) {
        return ResponseEntity.ok(service.findAll(siegesMin));
    }

    @GetMapping("/{numero}")
    public ResponseEntity<VolResponse> getOne(@PathVariable String numero) {
        return ResponseEntity.ok(service.findByNumero(numero));
    }

    @PutMapping("/{numero}")
    public ResponseEntity<VolResponse> update(@PathVariable String numero, @Valid @RequestBody UpdateVolRequest req) {
        return ResponseEntity.ok(service.update(numero, req));
    }

    @DeleteMapping("/{numero}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> delete(@PathVariable String numero) {
        service.delete(numero);
        return ResponseEntity.noContent().build();
    }

    /** Always 200 for a known flight: "not enough" is answered with {@code disponible: false}. */
    @GetMapping("/{numero}/disponibilite")
    public ResponseEntity<DisponibiliteVolResponse> disponibilite(@PathVariable String numero,
                                                                  @RequestParam @Positive int sieges) {
        return ResponseEntity.ok(service.verifierDisponibilite(numero, sieges));
    }

    @PostMapping("/{numero}/reserver")
    public ResponseEntity<VolResponse> reserver(@PathVariable String numero, @Valid @RequestBody SiegesRequest req,
                                                @RequestHeader(value = "Idempotency-Key", required = false)
                                                @Size(max = 100) String cle) {
        return ResponseEntity.ok(service.reserver(numero, req, cle));
    }

    /** Undo of reserver. */
    @PostMapping("/{numero}/liberer")
    public ResponseEntity<VolResponse> liberer(@PathVariable String numero, @Valid @RequestBody SiegesRequest req,
                                                @RequestHeader(value = "Idempotency-Key", required = false)
                                                @Size(max = 100) String cle) {
        return ResponseEntity.ok(service.liberer(numero, req, cle));
    }
}
