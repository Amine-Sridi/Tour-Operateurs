package tn.enit.touroperateur.vols.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tn.enit.touroperateur.vols.dto.CreateVolRequest;
import tn.enit.touroperateur.vols.dto.UpdateVolRequest;
import tn.enit.touroperateur.vols.dto.VolResponse;
import tn.enit.touroperateur.vols.service.VolService;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v1/vols")
public class VolController {

    private final VolService service;

    public VolController(VolService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<VolResponse> create(@RequestBody CreateVolRequest req) {
        VolResponse created = service.create(req);
        return ResponseEntity.created(URI.create("/api/v1/vols/" + created.numero())).body(created);
    }

    @GetMapping
    public ResponseEntity<List<VolResponse>> getAll(@RequestParam(required = false) Integer siegesMin) {
        return ResponseEntity.ok(service.findAll(siegesMin));
    }

    @GetMapping("/{numero}")
    public ResponseEntity<VolResponse> getOne(@PathVariable String numero) {
        return ResponseEntity.ok(service.findByNumero(numero));
    }

    @PutMapping("/{numero}")
    public ResponseEntity<VolResponse> update(@PathVariable String numero, @RequestBody UpdateVolRequest req) {
        return ResponseEntity.ok(service.update(numero, req));
    }

    @DeleteMapping("/{numero}")
    public ResponseEntity<Void> delete(@PathVariable String numero) {
        service.delete(numero);
        return ResponseEntity.noContent().build();
    }
}
