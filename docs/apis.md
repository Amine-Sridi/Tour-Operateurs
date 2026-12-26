# APIs des microservices

Chaque service publie sa description OpenAPI. Une copie est versionnée ici, et les services démarrés donnent la version à jour.

| Service | Fichier OpenAPI | Swagger UI |
|---|---|---|
| Réservation de tour | [tour-service.yaml](openapi/tour-service.yaml) | <http://localhost:8080/swagger-ui.html> |
| Paiement | [paiement-service.yaml](openapi/paiement-service.yaml) | <http://localhost:8081/swagger-ui.html> |
| Hôtel | [hotel-service.yaml](openapi/hotel-service.yaml) | <http://localhost:8082/swagger-ui.html> |
| Vols | [vols-service.yaml](openapi/vols-service.yaml) | <http://localhost:8083/swagger-ui.html> |

Tous les chemins commencent par `/api/v1`. Les codes d'erreur sont expliqués dans [Bonnes pratiques](bonnes-pratiques.md#codes-http).

**En-têtes communs**

| En-tête | Sens | Rôle |
|---|---|---|
| `X-Correlation-Id` | requête et réponse | Suivre une demande dans les logs des quatre services |
| `Idempotency-Key` | requête | Renvoyer une écriture sans risque de l'appliquer deux fois |

## Réservation de tour (8080)

Tous les endpoints sauf T1 demandent `Authorization: Bearer <jeton>`.

| N° | Méthode et chemin | Rôle | Succès | Erreurs |
|---|---|---|---|---|
| T1 | `POST /auth/token` | Obtenir un jeton JWT | 200 | 400, 401, 429 |
| T2 | `GET /devis?vol=&sieges=&chambreId=&chambres=&personnes=` | Disponibilité et prix du vol et de l'hôtel | 200, même si un service est en panne (réponse partielle) | 400, 401, 404 |
| T3 | `POST /reservations` | Réserver un tour | 201 confirmée, 200 déjà faite avec cette clé, 202 issue pas encore connue | 400, 401, 409, 422, 429, 503 |
| T4 | `GET /reservations?page=&taille=` | Mes réservations | 200 | 400, 401 |
| T5 | `GET /reservations/{id}` | État d'une réservation | 200 | 401, 404 |
| T6 | `GET /reservations/{id}/journal` | Historique de la saga | 200 | 401, 404 |
| T7 | `POST /reservations/{id}/annuler` | Annuler et rembourser | 200 annulée, 202 en cours | 401, 404, 409 |

```http
POST /api/v1/reservations
Authorization: Bearer eyJhbGciOi...
Idempotency-Key: 7f1c2d34-tour-ete

{ "compte": "CPT-0001", "vol": "TU712", "nombreSieges": 2,
  "chambreId": 2, "nombreChambres": 1, "nombrePersonnes": 2 }
```

```http
HTTP 201
Location: /api/v1/reservations/47ea8500-7ff6-4cb0-bcc3-82f5d3ee604f

{ "id": "47ea8500-7ff6-4cb0-bcc3-82f5d3ee604f", "statut": "CONFIRMEE", "montantTotal": 820.00,
  "etapes": [ { "type": "VOL", "statut": "FAITE" }, { "type": "HOTEL", "statut": "FAITE" },
              { "type": "PAIEMENT", "statut": "FAITE" } ], ... }
```

Le client n'envoie jamais de prix : l'orchestrateur le calcule à partir des réponses des services vols et hôtel.

## Paiement (8081)

| N° | Méthode et chemin | Corps ou paramètre | Succès | Erreurs |
|---|---|---|---|---|
| P1 | `POST /comptes` | `{numero, soldeInitial}` | 201 | 400, 409 |
| P2 | `GET /comptes` | | 200 | |
| P3 | `GET /comptes/{numero}` | | 200 | 404 |
| P4 | `PUT /comptes/{numero}` | `{solde}` | 200 | 400, 404, 409 |
| P5 | `DELETE /comptes/{numero}` | | 204 | 404 |
| **P6** | `POST /comptes/{numero}/debit` | `{montant, reference}` | 200 | 400, 404, 409, 422 `SOLDE_INSUFFISANT` |
| **P7** | `POST /comptes/{numero}/credit` | `{montant, reference}` | 200 | 400, 404, 409 |
| P8 | `POST /comptes/virement` | `{compteSource, compteDestination, montant, reference}` | 200 | 400, 404, 409, 422 |
| **P9** | `GET /comptes/{numero}/solde-suffisant` | `?montant=` | 200 | 400, 404 |
| P10 | `GET /comptes/{numero}/operations` | | 200 | 404 |

## Hôtel (8082)

| N° | Méthode et chemin | Corps ou paramètre | Succès | Erreurs |
|---|---|---|---|---|
| H1 | `POST /chambres` | `{type, capacite, nombreDisponible, prix}` | 201 | 400, 409 |
| H2 | `GET /chambres` | `?capaciteMin=` facultatif | 200 | 400 |
| H3 | `GET /chambres/{id}` | | 200 | 400, 404 |
| H4 | `PUT /chambres/{id}` | comme H1 | 200 | 400, 404, 409 |
| H5 | `DELETE /chambres/{id}` | | 204 | 400, 404 |
| **H6** | `GET /chambres/{id}/disponibilite` | `?chambres=&personnes=` | 200 | 400, 404 |
| **H7** | `POST /chambres/{id}/reserver` | `{nombreChambres, nombrePersonnes}` | 200 | 400, 404, 409, 422 `CHAMBRES_INDISPONIBLES`, `CAPACITE_INSUFFISANTE` |
| **H8** | `POST /chambres/{id}/liberer` | `{nombreChambres}` | 200 | 400, 404, 409 |

## Vols (8083)

| N° | Méthode et chemin | Corps ou paramètre | Succès | Erreurs |
|---|---|---|---|---|
| V1 | `POST /vols` | `{numero, nombreSiegesDisponibles, prix}` | 201 | 400, 409 |
| V2 | `GET /vols` | `?siegesMin=` facultatif | 200 | 400 |
| V3 | `GET /vols/{numero}` | | 200 | 404 |
| V4 | `PUT /vols/{numero}` | `{nombreSiegesDisponibles, prix}` | 200 | 400, 404, 409 |
| V5 | `DELETE /vols/{numero}` | | 204 | 404 |
| **V6** | `GET /vols/{numero}/disponibilite` | `?sieges=` | 200 | 400, 404 |
| **V7** | `POST /vols/{numero}/reserver` | `{nombreSieges}` | 200 | 400, 404, 409, 422 `SIEGES_INSUFFISANTS` |
| **V8** | `POST /vols/{numero}/liberer` | `{nombreSieges}` | 200 | 400, 404, 409 |

En gras : les endpoints appelés par l'orchestrateur.

## Santé et métriques

Les quatre services ont `GET /health/live` (le processus répond) et `GET /health/ready` (la base répond aussi). L'orchestrateur ajoute `GET /metrics`, au format texte de Prometheus.
