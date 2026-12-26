package tn.enit.touroperateur.tour.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tn.enit.touroperateur.tour.config.TourProperties;
import tn.enit.touroperateur.tour.exception.IdentifiantsInvalidesException;
import tn.enit.touroperateur.tour.securite.Jetons;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentification")
public class AuthController {

    public record Identifiants(@NotBlank String utilisateur, @NotBlank String motDePasse) {}
    public record Jeton(String accessToken, String tokenType, long expiresIn) {}

    private final Map<String, String> utilisateurs;
    private final Jetons jetons;

    public AuthController(TourProperties proprietes, Jetons jetons) {
        this.utilisateurs = proprietes.securite().utilisateurs();
        this.jetons = jetons;
    }

    @Operation(summary = "T1 - Obtenir un jeton JWT")
    @SecurityRequirements
    @PostMapping("/token")
    public ResponseEntity<Jeton> jeton(@Valid @RequestBody Identifiants req) {
        String attendu = utilisateurs.get(req.utilisateur());
        if (attendu == null || !MessageDigest.isEqual(attendu.getBytes(StandardCharsets.UTF_8),
                req.motDePasse().getBytes(StandardCharsets.UTF_8))) {
            throw new IdentifiantsInvalidesException();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Jeton(jetons.emettre(req.utilisateur()), "Bearer", jetons.dureeS()));
    }
}
