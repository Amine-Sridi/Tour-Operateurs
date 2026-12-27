package tn.enit.touroperateur.hotel.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;
import tn.enit.touroperateur.hotel.dto.ChambreRequest;
import tn.enit.touroperateur.hotel.dto.ChambreResponse;
import tn.enit.touroperateur.hotel.dto.DisponibiliteResponse;
import tn.enit.touroperateur.hotel.dto.LiberationChambreRequest;
import tn.enit.touroperateur.hotel.dto.ReservationChambreRequest;
import tn.enit.touroperateur.hotel.service.ChambreService;

import java.net.URI;
import java.util.List;

/**
 * Web service endpoints H1 … H8 (base path {@value #BASE_PATH}).
 * {@code @Validated} turns on the checks on query parameters; {@code @Valid} checks the request bodies.
 */
@RestController
@RequestMapping(ChambreController.BASE_PATH)
@Validated
public class ChambreController {

    static final String BASE_PATH = "/api/v1/chambres";

    private final ChambreService service;

    public ChambreController(ChambreService service) {
        this.service = service;
    }

    /** H1: 201 Created + Location. */
    @PostMapping
    public ResponseEntity<ChambreResponse> create(@Valid @RequestBody ChambreRequest req) {
        ChambreResponse created = service.create(req);
        URI location = UriComponentsBuilder.fromPath(BASE_PATH + "/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    /** H2: every category, or only those with {@code capacite >= capaciteMin}. */
    @GetMapping
    public ResponseEntity<List<ChambreResponse>> getAll(
            @RequestParam(value = "capaciteMin", required = false) @PositiveOrZero Integer capaciteMin) {
        return ResponseEntity.ok(service.findAll(capaciteMin));
    }

    /** H3. */
    @GetMapping("/{id}")
    public ResponseEntity<ChambreResponse> getOne(@PathVariable("id") Long id) {
        return ResponseEntity.ok(service.findById(id));
    }

    /** H4. */
    @PutMapping("/{id}")
    public ResponseEntity<ChambreResponse> update(@PathVariable("id") Long id,
                                                  @Valid @RequestBody ChambreRequest req) {
        return ResponseEntity.ok(service.update(id, req));
    }

    /** H5: 204 No Content. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }

    /** H6: always 200 for a known id; "not enough" is answered with {@code disponible: false}. */
    @GetMapping("/{id}/disponibilite")
    public ResponseEntity<DisponibiliteResponse> disponibilite(
            @PathVariable("id") Long id,
            @RequestParam("chambres") @Positive int chambres,
            @RequestParam(value = "personnes", required = false) @Positive Integer personnes) {
        return ResponseEntity.ok(service.verifierDisponibilite(id, chambres, personnes));
    }

    /** H7. */
    @PostMapping("/{id}/reserver")
    public ResponseEntity<ChambreResponse> reserver(@PathVariable("id") Long id,
                                                    @Valid @RequestBody ReservationChambreRequest req,
            @RequestHeader(value = "Idempotency-Key", required = false) String cle) {
        return ResponseEntity.ok(service.reserver(id, req, cle));
    }

    /** H8: undo of H7. */
    @PostMapping("/{id}/liberer")
    public ResponseEntity<ChambreResponse> liberer(@PathVariable("id") Long id,
                                                   @Valid @RequestBody LiberationChambreRequest req,
            @RequestHeader(value = "Idempotency-Key", required = false) String cle) {
        return ResponseEntity.ok(service.liberer(id, req, cle));
    }
}
