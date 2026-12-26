package tn.enit.touroperateur.tour.securite;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tn.enit.touroperateur.tour.config.TourProperties;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;

/**
 * Jetons JWT signés en HS256. Sans état : n'importe quelle instance ayant la même clé peut les vérifier.
 * L'algorithme est fixé ici, celui annoncé par le jeton n'est jamais utilisé pour choisir la vérification.
 */
@Component
public class Jetons {

    private static final Logger log = LoggerFactory.getLogger(Jetons.class);
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final String ENTETE =
            B64.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));

    private final ObjectMapper json;
    private final byte[] secret;
    private final long dureeS;

    public Jetons(TourProperties proprietes, ObjectMapper json) {
        this.json = json;
        this.dureeS = proprietes.securite().dureeJetonS();
        String configure = proprietes.securite().secret();
        if (configure == null || configure.isBlank()) {
            this.secret = new byte[32];
            new SecureRandom().nextBytes(secret);
            log.warn("TOUR_JWT_SECRET absent : clé aléatoire, les jetons seront invalides après un redémarrage");
        } else if (configure.length() < 32) {
            throw new IllegalStateException("TOUR_JWT_SECRET doit faire au moins 32 caractères");
        } else {
            this.secret = configure.getBytes(StandardCharsets.UTF_8);
        }
    }

    public String emettre(String utilisateur) {
        long maintenant = Instant.now().getEpochSecond();
        try {
            String contenu = B64.encodeToString(json.writeValueAsBytes(
                    Map.of("sub", utilisateur, "iat", maintenant, "exp", maintenant + dureeS)));
            String aSigner = ENTETE + "." + contenu;
            return aSigner + "." + B64.encodeToString(signer(aSigner));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** L'utilisateur du jeton, ou vide si la signature est fausse ou si le jeton a expiré. */
    public Optional<String> verifier(String jeton) {
        String[] parties = jeton.split("\\.", -1);
        if (parties.length != 3) {
            return Optional.empty();
        }
        try {
            byte[] attendue = signer(parties[0] + "." + parties[1]);
            if (!MessageDigest.isEqual(attendue, Base64.getUrlDecoder().decode(parties[2]))) {
                return Optional.empty();
            }
            JsonNode contenu = json.readTree(Base64.getUrlDecoder().decode(parties[1]));
            String sujet = contenu.path("sub").asText("");
            if (sujet.isEmpty() || contenu.path("exp").asLong(0) <= Instant.now().getEpochSecond()) {
                return Optional.empty();
            }
            return Optional.of(sujet);
        } catch (IllegalArgumentException | java.io.IOException e) {
            return Optional.empty();
        }
    }

    public long dureeS() {
        return dureeS;
    }

    private byte[] signer(String texte) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(texte.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
