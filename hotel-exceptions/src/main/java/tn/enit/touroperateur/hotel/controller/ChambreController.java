package tn.enit.touroperateur.hotel.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tn.enit.touroperateur.hotel.dto.ChambreRequest;
import tn.enit.touroperateur.hotel.dto.ChambreResponse;
import tn.enit.touroperateur.hotel.dto.DisponibiliteResponse;
import tn.enit.touroperateur.hotel.dto.LiberationChambreRequest;
import tn.enit.touroperateur.hotel.dto.ReservationChambreRequest;
import tn.enit.touroperateur.hotel.service.ChambreService;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v1/chambres")
@RequiredArgsConstructor
@Validated
public class ChambreController {

    private final ChambreService service;

    // H1 — 201 + Location
    @PostMapping
    public ResponseEntity<ChambreResponse> create(@Valid @RequestBody ChambreRequest req) {
        ChambreResponse created = service.create(req);
        URI location = URI.create("/api/v1/chambres/" + created.id());
        return ResponseEntity.created(location).body(created);
    }

    // H2
    @GetMapping
    public ResponseEntity<List<ChambreResponse>> getAll(@RequestParam(required = false) @PositiveOrZero Integer capaciteMin) {
        return ResponseEntity.ok(service.findAll(capaciteMin));
    }

    // H3
    @GetMapping("/{id}")
    public ResponseEntity<ChambreResponse> getOne(@PathVariable Long id) {
        return ResponseEntity.ok(service.findById(id));
    }

    // H4
    @PutMapping("/{id}")
    public ResponseEntity<ChambreResponse> update(@PathVariable Long id, @Valid @RequestBody ChambreRequest req) {
        return ResponseEntity.ok(service.update(id, req));
    }

    // H5 — 204
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }

    // H6
    @GetMapping("/{id}/disponibilite")
    public ResponseEntity<DisponibiliteResponse> disponibilite(@PathVariable Long id,
                                                               @RequestParam("chambres") @Positive int chambres,
                                                               @RequestParam(value = "personnes", required = false) @Positive Integer personnes) {
        return ResponseEntity.ok(service.verifierDisponibilite(id, chambres, personnes));
    }

    // H7
    @PostMapping("/{id}/reserver")
    public ResponseEntity<ChambreResponse> reserver(@PathVariable Long id, @Valid @RequestBody ReservationChambreRequest req) {
        return ResponseEntity.ok(service.reserver(id, req));
    }

    // H8
    @PostMapping("/{id}/liberer")
    public ResponseEntity<ChambreResponse> liberer(@PathVariable Long id, @Valid @RequestBody LiberationChambreRequest req) {
        return ResponseEntity.ok(service.liberer(id, req));
    }
}
