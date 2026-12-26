# Preuves

Résultats du 26/12/2026, obtenus avec les quatre services lancés ensemble sur une même machine.

<!-- ETAT-INTEGRATION : supprimer ce paragraphe après la fusion et une nouvelle exécution -->
> **Version testée.** `tour-service` tel qu'il est dans ce dépôt. Les services vols, paiement et hôtel sont ceux de `main` (commit `afc68d5`) avec les fichiers des documents [05](../05-vols-integration.md), [06](../06-paiement-integration.md) et [07](../07-hotel-integration.md). Après la fusion, relancer `bash scripts/demo.sh > docs/preuves/scenarios.md`. Les tests automatisés ont été exécutés avec un lanceur minimal, sans Maven : les confirmer avec `mvn test` dans chaque service.

## Scénarios

[Réservation, doublon, annulation, refus, accès sans jeton](scenarios.md) : requêtes, réponses, et stocks avant et après.

## Panne d'un service : effet du disjoncteur

Le service hôtel est gelé (le processus existe mais ne répond plus), puis rétabli. Une réservation est envoyée en continu.

![Durée des réservations pendant la panne](disjoncteur.png)

| Moment | Durée de la réponse |
|---|---|
| Première réservation après la panne | 6809 ms : trois tentatives de 2 s |
| Deuxième | 4772 ms : deux tentatives, puis ouverture du disjoncteur |
| 13 suivantes, disjoncteur ouvert | 29 à 60 ms |

Après la panne, sièges, chambres et solde sont revenus à leur valeur de départ : 150, 15 et 1500.00.

## Arrêt brutal pendant une compensation

Le client annule une réservation confirmée pendant que le service vols est gelé. L'orchestrateur est ensuite tué (`kill -9`), puis relancé.

| Étape | Statut | Sièges | Chambres | Solde | Étapes de la saga |
|---|---|---|---|---|---|
| Réservation | CONFIRMEE | 149 | 14 | 1000.00 |  |
| Annulation, vols gelé | COMPENSATION_EN_COURS | ? | 15 | 1500.00 | VOL FAITE, HOTEL COMPENSEE, PAIEMENT COMPENSEE |
| Orchestrateur tué, vols rétabli |  | 150 | 15 | 1500.00 |  |
| Orchestrateur relancé, 5,3 s plus tard | ANNULEE | 150 | 15 | 1500.00 | VOL COMPENSEE, HOTEL COMPENSEE, PAIEMENT COMPENSEE |

La troisième ligne montre l'intérêt de l'idempotence. Le service vols avait bien reçu la demande de libération et l'a exécutée en se réveillant, alors que l'orchestrateur, lui, n'avait eu qu'un timeout. À la reprise, la même demande est repartie avec la même clé : les sièges sont restés à 150, pas 151.

Journal de cette saga (`GET /api/v1/reservations/{id}/journal`) :

| Heure (UTC) | Événement | Détail |
|---|---|---|
| 15:14:38.408 | `RESERVATION_CREEE` | 1 siège(s) sur TU712, 1 chambre(s) n°2 |
| 15:14:38.444 | `PRIX_CALCULE` | 500.00 |
| 15:14:38.447 | `VOL_EN_COURS` |  |
| 15:14:38.467 | `VOL_FAITE` |  |
| 15:14:38.470 | `HOTEL_EN_COURS` |  |
| 15:14:38.487 | `HOTEL_FAITE` |  |
| 15:14:38.493 | `PAIEMENT_EN_COURS` |  |
| 15:14:38.515 | `PAIEMENT_FAITE` |  |
| 15:14:38.515 | `CONFIRMEE` |  |
| 15:14:38.627 | `ANNULATION_DEMANDEE` |  |
| 15:14:38.646 | `PAIEMENT_COMPENSEE` |  |
| 15:14:38.660 | `HOTEL_COMPENSEE` |  |
| 15:14:45.421 | `REPRISE_PLANIFIEE` | dans 5000 ms |
| 15:14:56.031 | `REPRISE` | tentative 2 |
| 15:14:56.143 | `VOL_COMPENSEE` |  |
| 15:14:56.152 | `ANNULEE` |  |

## Suivi d'une réservation entre services

Le même identifiant de corrélation se retrouve dans les logs des trois participants :

```
15:14:38.421  vols-service      [panne-demo-0001] GET /api/v1/vols/TU712/disponibilite -> 200 en 5 ms
15:14:38.434  hotel-service     [panne-demo-0001] GET /api/v1/chambres/2/disponibilite -> 200 en 8 ms
15:14:38.442  paiement-service  [panne-demo-0001] GET /api/v1/comptes/CPT-0001/solde-suffisant -> 200 en 5 ms
15:14:38.464  vols-service      [panne-demo-0001] POST /api/v1/vols/TU712/reserver -> 200 en 12 ms
15:14:38.482  hotel-service     [panne-demo-0001] POST /api/v1/chambres/2/reserver -> 200 en 8 ms
15:14:38.512  paiement-service  [panne-demo-0001] POST /api/v1/comptes/CPT-0001/debit -> 200 en 15 ms
```

## Tests automatisés

| Service | Tests | Ce qu'ils vérifient |
|---|---|---|
| `tour-service` | 24 | Compensation, réponse perdue, débit incertain, reprise après arrêt, doublons simultanés, disjoncteur, jetons, limite de débit |
| `paiement-service` | 10 de contrat | Pas de solde négatif, débits simultanés, clé rejouée |
| `vols-microservice` | 9 de contrat | Pas de survente, réservations simultanées, clé rejouée |
| `hotel-service-v2` | 6 de contrat | Clé rejouée, réservations simultanées, comportement existant conservé |

Tous réussissent. S'y ajoutent les tests propres à chaque service, à lancer avec `mvn test`.

## Captures Swagger UI

| Tour | Paiement |
|---|---|
| ![](swagger-tour.png) | ![](swagger-paiement.png) |

| Hôtel | Vols |
|---|---|
| ![](swagger-hotel.png) | ![](swagger-vols.png) |
