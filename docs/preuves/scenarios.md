# Scénarios exécutés

Sortie de `scripts/demo.sh`, le 26/12/2026 à 15:14.

## 1. Devis : une réponse agrégée pour deux services

```http
GET /api/v1/devis?vol=TU712&sieges=2&chambreId=2&chambres=1&personnes=2

HTTP 200
{"vol":{"disponible":true,"nombreDisponible":150,"prix":640.00},"hotel":{"disponible":true,"nombreDisponible":15,"prix":180.00},"montantTotal":820.00,"reservable":true,"servicesIndisponibles":[]}
```

## 2. Réservation confirmée

Avant :

| Sièges TU712 | Chambres DOUBLE | Solde CPT-0001 |
|---|---|---|
| 150 | 15 | 1500.00 |

```http
POST /api/v1/reservations
{"compte":"CPT-0001","vol":"TU712","nombreSieges":2,"chambreId":2,"nombreChambres":1,"nombrePersonnes":2}

HTTP 201
{"id":"fdc4347f-747f-4a62-a2a7-70b33865db12","statut":"CONFIRMEE","compte":"CPT-0001","vol":"TU712","nombreSieges":2,"chambreId":2,"nombreChambres":1,"nombrePersonnes":2,"montantTotal":820.00,"codeErreur":null,"messageErreur":null,"etapes":[{"type":"VOL","statut":"FAITE"},{"type":"HOTEL","statut":"FAITE"},{"type":"PAIEMENT","statut":"FAITE"}],"creeLe":"2026-12-26T15:14:09.620118Z","majLe":"2026-12-26T15:14:09.934429819Z"}
```

Après :

| Sièges TU712 | Chambres DOUBLE | Solde CPT-0001 |
|---|---|---|
| 148 | 14 | 680.00 |

## 3. Même demande renvoyée : aucune deuxième réservation

```http
POST /api/v1/reservations
{"compte":"CPT-0001","vol":"TU712","nombreSieges":2,"chambreId":2,"nombreChambres":1,"nombrePersonnes":2}

HTTP 200
{"id":"fdc4347f-747f-4a62-a2a7-70b33865db12","statut":"CONFIRMEE","compte":"CPT-0001","vol":"TU712","nombreSieges":2,"chambreId":2,"nombreChambres":1,"nombrePersonnes":2,"montantTotal":820.00,"codeErreur":null,"messageErreur":null,"etapes":[{"type":"VOL","statut":"FAITE"},{"type":"HOTEL","statut":"FAITE"},{"type":"PAIEMENT","statut":"FAITE"}],"creeLe":"2026-12-26T15:14:09.620118Z","majLe":"2026-12-26T15:14:09.934430Z"}
```

| Sièges TU712 | Chambres DOUBLE | Solde CPT-0001 |
|---|---|---|
| 148 | 14 | 680.00 |

## 4. Journal de la saga

```http
GET /api/v1/reservations/fdc4347f-747f-4a62-a2a7-70b33865db12/journal

HTTP 200
[{"date":"2026-12-26T15:14:09.629752Z","evenement":"RESERVATION_CREEE","detail":"2 siège(s) sur TU712, 1 chambre(s) n°2"},{"date":"2026-12-26T15:14:09.787226Z","evenement":"PRIX_CALCULE","detail":"820.00"},{"date":"2026-12-26T15:14:09.814074Z","evenement":"VOL_EN_COURS","detail":null},{"date":"2026-12-26T15:14:09.842913Z","evenement":"VOL_FAITE","detail":null},{"date":"2026-12-26T15:14:09.855447Z","evenement":"HOTEL_EN_COURS","detail":null},{"date":"2026-12-26T15:14:09.893732Z","evenement":"HOTEL_FAITE","detail":null},{"date":"2026-12-26T15:14:09.903189Z","evenement":"PAIEMENT_EN_COURS","detail":null},{"date":"2026-12-26T15:14:09.934487Z","evenement":"PAIEMENT_FAITE","detail":null},{"date":"2026-12-26T15:14:09.936254Z","evenement":"CONFIRMEE","detail":null}]
```

## 5. Annulation : compensation complète

```http
POST /api/v1/reservations/fdc4347f-747f-4a62-a2a7-70b33865db12/annuler

HTTP 200
{"id":"fdc4347f-747f-4a62-a2a7-70b33865db12","statut":"ANNULEE","compte":"CPT-0001","vol":"TU712","nombreSieges":2,"chambreId":2,"nombreChambres":1,"nombrePersonnes":2,"montantTotal":820.00,"codeErreur":null,"messageErreur":null,"etapes":[{"type":"VOL","statut":"COMPENSEE"},{"type":"HOTEL","statut":"COMPENSEE"},{"type":"PAIEMENT","statut":"COMPENSEE"}],"creeLe":"2026-12-26T15:14:09.620118Z","majLe":"2026-12-26T15:14:10.286453546Z"}
```

| Sièges TU712 | Chambres DOUBLE | Solde CPT-0001 |
|---|---|---|
| 150 | 15 | 1500.00 |

## 6. Refus métier

Solde insuffisant :

```http
POST /api/v1/reservations
{"compte":"CPT-0002","vol":"TU712","nombreSieges":2,"chambreId":2,"nombreChambres":1,"nombrePersonnes":2}

HTTP 422
{"timestamp":"2026-12-26T15:14:10.443330427Z","status":422,"error":"Unprocessable Entity","code":"SOLDE_INSUFFISANT","message":"Le solde du compte CPT-0002 ne couvre pas 820.00","path":"/api/v1/reservations","details":[]}
```

Trop de personnes pour une chambre double :

```http
POST /api/v1/reservations
{"compte":"CPT-0001","vol":"TU712","nombreSieges":3,"chambreId":2,"nombreChambres":1,"nombrePersonnes":3}

HTTP 422
{"timestamp":"2026-12-26T15:14:10.545961454Z","status":422,"error":"Unprocessable Entity","code":"CAPACITE_INSUFFISANTE","message":"1 chambre(s) ne suffisent pas pour 3 personnes","path":"/api/v1/reservations","details":[]}
```

| Sièges TU712 | Chambres DOUBLE | Solde CPT-0001 |
|---|---|---|
| 150 | 15 | 1500.00 |

## 7. Accès sans jeton

```http
GET /api/v1/reservations

HTTP 401
{"timestamp":"2026-12-26T15:14:10.617307338Z","status":401,"error":"Unauthorized","code":"JETON_INVALIDE","message":"Jeton absent, invalide ou expiré","path":"/api/v1/reservations","details":[]}
```

## 8. Santé et métriques

```http
GET /health/ready

HTTP 200
{"status":"UP","database":"UP","disjoncteurs":{"hotel":"FERME","paiement":"FERME","vols":"FERME"}}
```

```
tour_appels_duree_ms_total{service="hotel"} 105
tour_appels_duree_ms_total{service="paiement"} 73
tour_appels_duree_ms_total{service="vols"} 162
tour_appels_total{service="hotel",resultat="succes"} 6
tour_appels_total{service="paiement",resultat="succes"} 4
tour_appels_total{service="vols",resultat="succes"} 6
tour_reservations_total{statut="ANNULEE"} 1
tour_reservations_total{statut="CONFIRMEE"} 1
tour_reservations_total{statut="REFUSEE"} 2
tour_disjoncteur_etat{service="hotel"} 0
tour_disjoncteur_etat{service="paiement"} 0
tour_disjoncteur_etat{service="vols"} 0
tour_sagas{statut="EN_COURS"} 0
tour_sagas{statut="COMPENSATION_EN_COURS"} 0
tour_sagas{statut="INTERVENTION_REQUISE"} 0
```
