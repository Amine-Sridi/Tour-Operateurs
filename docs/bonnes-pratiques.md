# Bonnes pratiques, patrons et codes HTTP

Ce document concerne les services de paiement, de réservation d'hôtel et de réservation de vol. L'orchestrateur a [son propre document](reservation-tour.md).

## Conception des APIs REST

| Pratique | Application dans le projet |
|---|---|
| Ressources nommées au pluriel | `/comptes`, `/chambres`, `/vols` |
| Méthode HTTP selon l'effet | `GET` lit sans rien modifier, `POST` crée ou exécute, `PUT` met à jour, `DELETE` supprime |
| Actions métier explicites | `POST /vols/{numero}/reserver` plutôt qu'un `PUT` du stock : le serveur fait le calcul, pas le client |
| Version dans le chemin | `/api/v1` : une version 2 pourra coexister |
| `Location` après une création | `201 Created` avec l'adresse de la ressource |
| DTO séparés des entités | Les objets JPA et le champ `version` ne sortent jamais du service |
| Vérification séparée de l'action | `disponibilite` et `solde-suffisant` répondent toujours 200 avec un booléen, la réservation et le débit revérifient |
| Contrat documenté | OpenAPI généré à partir du code |
| Même format d'erreur partout | Un seul lecteur d'erreurs côté client |

## Codes HTTP

| Code | Quand | Exemple |
|---|---|---|
| 200 OK | Lecture, mise à jour ou action réussie | `POST /vols/TU712/reserver` |
| 201 Created | Ressource créée | `POST /comptes` |
| 204 No Content | Suppression réussie, rien à renvoyer | `DELETE /vols/TU712` |
| 400 Bad Request | Requête mal formée ou valeur interdite | montant négatif, JSON coupé |
| 404 Not Found | Ressource ou URL inconnue | compte inexistant |
| 405 Method Not Allowed | Méthode non prévue sur cette URL | `DELETE /vols` |
| 409 Conflict | Conflit avec l'état actuel | numéro déjà pris, deux écritures simultanées, clé d'idempotence réutilisée |
| 422 Unprocessable Entity | Requête correcte, refusée par une règle métier | solde ou places insuffisants |
| 500 Internal Server Error | Erreur imprévue, journalisée, sans détail technique dans la réponse | |

L'orchestrateur ajoute 202 (issue pas encore connue), 401 (jeton absent ou faux), 429 (trop de requêtes) et 503 (service en panne).

**Pourquoi 422 et pas 400 pour un solde insuffisant ?** La requête est bien écrite : la renvoyer plus tard peut réussir. Un 400 dit au client que sa requête elle-même est à corriger.

**La frontière entre 4xx et 5xx compte pour la saga.** Un 4xx veut dire « refusé, rien n'a changé ». Un 5xx veut dire « on ne sait pas ». L'orchestrateur ne traite pas les deux cas de la même façon.

### Format d'erreur

```json
{
  "timestamp": "2026-12-26T15:03:05.831Z",
  "status": 422,
  "error": "Unprocessable Entity",
  "code": "CHAMBRES_INDISPONIBLES",
  "message": "Chambre 4 (SUITE): 3 demandées, 2 disponibles",
  "path": "/api/v1/chambres/4/reserver",
  "details": []
}
```

`code` est stable et lu par les programmes, `message` est lu par les personnes. `details` liste les champs invalides après une erreur de validation.

| Service | Codes métier |
|---|---|
| Paiement | `COMPTE_NOT_FOUND`, `COMPTE_ALREADY_EXISTS`, `SOLDE_INSUFFISANT`, `VIREMENT_MEME_COMPTE` |
| Hôtel | `CHAMBRE_NOT_FOUND`, `CHAMBRE_TYPE_ALREADY_EXISTS`, `CHAMBRES_INDISPONIBLES`, `CAPACITE_INSUFFISANTE` |
| Vols | `VOL_NOT_FOUND`, `VOL_ALREADY_EXISTS`, `SIEGES_INSUFFISANTS` |
| Les trois | `VALIDATION_ERROR`, `MALFORMED_REQUEST`, `INVALID_PARAMETER`, `MISSING_PARAMETER`, `CONCURRENT_MODIFICATION`, `DATA_INTEGRITY_VIOLATION`, `IDEMPOTENCY_KEY_REUSED`, `INTERNAL_ERROR` |

## Patrons communs aux trois services

**Architecture en couches.** `controller` (HTTP), `service` (règles et transactions), `repository` (base). Une règle métier se teste sans serveur web.

**Base de données par service.** Aucun service ne lit la base d'un autre. C'est la gestion décentralisée des données du chapitre 2 : l'échange passe par l'API, jamais par une table partagée.

**Transaction locale.** Chaque écriture est atomique dans son service (`@Transactional`). Un virement débite et crédite dans la même transaction, car les deux comptes sont dans la même base.

**Verrou optimiste.** Le champ `@Version` détecte deux écritures simultanées. La seconde reçoit un 409 au lieu d'écraser la première. Deux clients ne peuvent pas obtenir le même dernier siège.

**Idempotence (patron inbox).** Le client joint une `Idempotency-Key`. Le service enregistre cette clé dans la table `requetes_traitees`, dans la même transaction que l'écriture. Si la réponse se perd et que la requête revient, la clé est déjà là : rien n'est modifié une deuxième fois.

```mermaid
sequenceDiagram
    participant O as Orchestrateur
    participant P as Paiement
    O->>P: débit 820, clé K
    P->>P: solde - 820 et clé K, même transaction
    P--xO: réponse perdue
    O->>P: débit 820, clé K (nouvel essai)
    P->>P: K déjà traitée
    P-->>O: 200, solde inchangé
```

**Opération et opération inverse.** `reserver` et `liberer`, `debit` et `credit` : chaque action utilisée par la saga a sa compensation.

## Particularités de chaque service

| | Paiement | Hôtel | Vols |
|---|---|---|---|
| Clé dans l'URL | `numero` du compte | `id` | `numero` du vol |
| Règle principale | Le solde ne devient jamais négatif | Assez de chambres, et assez de places pour les personnes | Assez de sièges |
| Règle vérifiée par | `CompteServiceImpl`, au moment du débit | `ChambreValidator` | `VolService`, au moment de la réservation |
| En plus | Historique de chaque opération, avec la référence de la réservation | Capacité par chambre | |
