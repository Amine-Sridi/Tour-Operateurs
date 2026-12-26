# Patrons utilisés par service

Les patrons vus dans le module, classés en quatre catégories. La colonne « Cours » renvoie au chapitre et à la rubrique.

La tolérance aux pannes et la saga sont rangées dans la disponibilité : elles permettent au système de continuer à répondre, ou de revenir à un état correct, quand un service tombe.

## Vue d'ensemble

| Patron | Tour | Paiement | Hôtel | Vols |
|---|:-:|:-:|:-:|:-:|
| **Scalabilité** | | | | |
| Service sans état | ✔ | ✔ | ✔ | ✔ |
| Base de données par service | ✔ | ✔ | ✔ | ✔ |
| Verrou optimiste | ✔ | ✔ | ✔ | ✔ |
| Pagination | ✔ | | | |
| **Disponibilité** | | | | |
| Saga orchestrée et compensation | ✔ coordonne | ✔ participe | ✔ participe | ✔ participe |
| Idempotence (inbox) | ✔ | ✔ | ✔ | ✔ |
| Timeout, retry, circuit breaker, bulkhead | ✔ | | | |
| Fallback | ✔ | | | |
| Reprise automatique | ✔ | | | |
| Health check | ✔ | ✔ | ✔ | ✔ |
| **Observabilité** | | | | |
| Identifiant de corrélation | ✔ | ✔ | ✔ | ✔ |
| Métriques | ✔ | | | |
| Journal d'audit | ✔ | ✔ | | |
| **Sécurité** | | | | |
| Authentification par jeton | ✔ | | | |
| Point d'entrée unique | ✔ | ✔ protégé | ✔ protégé | ✔ protégé |
| Rate limiting | ✔ | | | |
| Validation des entrées | ✔ | ✔ | ✔ | ✔ |

Les trois participants n'appellent aucun autre service. Ils n'ont donc besoin ni de timeout, ni de retry, ni de disjoncteur.

## Service de réservation de tour

### Scalabilité

| Patron | Mise en œuvre | Cours |
|---|---|---|
| Sans état | Aucune session en mémoire. Le jeton JWT porte l'utilisateur, la base porte l'état des sagas : n'importe quelle instance peut répondre | Ch. 1, concepts |
| Base par service | Réservations, étapes et journal dans la base de l'orchestrateur | Ch. 5, données |
| Verrou sur la saga | Deux instances ne font pas avancer la même saga : verrou avec expiration, protégé par `@Version` (`JournalSaga.reprendre`) | Ch. 5, scalabilité |
| Pagination | `GET /reservations?page=&taille=`, 100 au maximum | |

### Disponibilité

| Patron | Mise en œuvre | Cours |
|---|---|---|
| Saga orchestrée | `Orchestrateur` : vol, hôtel, paiement, puis compensation en ordre inverse | Ch. 4 et ch. 5, transactions |
| Timeout | 1 s pour la connexion, 2 s pour la réponse. Un timeout n'est pas compté comme un échec certain | Ch. 5, pannes |
| Retry | 3 tentatives, attente de 200 puis 400 ms avec une part aléatoire. Sûr grâce à l'idempotence | Ch. 5, pannes |
| Circuit breaker | Ouvert à partir de 50 % d'échecs sur les 10 derniers appels (5 au minimum), 10 s d'ouverture, 2 essais en semi-ouvert (`Disjoncteur`) | Ch. 5, pannes |
| Bulkhead | 10 appels simultanés au plus par service : un hôtel lent ne bloque pas les appels au paiement | Ch. 5, pannes |
| Fallback | Le devis renvoie la partie connue si un service est en panne (`DevisService`) | Ch. 5, pannes |
| Aggregator | Un seul appel client pour le vol et l'hôtel | Ch. 5, intégration |
| Reprise automatique | Toutes les 5 s, les sagas inachevées sont reprises, même après un arrêt brutal (`RepriseSagas`) | Ch. 4, consistance à terme |
| Health check | `/health/live` et `/health/ready`. La panne d'un participant ne rend pas l'orchestrateur indisponible | Ch. 5, pannes |

### Observabilité

| Patron | Mise en œuvre | Cours |
|---|---|---|
| Corrélation (distributed tracing simplifié) | `X-Correlation-Id` créé à l'entrée, transmis aux trois services, présent dans chaque ligne de log | Ch. 5, observabilité |
| Métriques | `/metrics` : appels par service et résultat, durées, état des disjoncteurs, sagas en cours | Ch. 5, observabilité |
| Audit | Table `evenements_saga`, une ligne par changement d'état, consultable avec `GET /reservations/{id}/journal` | Ch. 5, observabilité |

### Sécurité

| Patron | Mise en œuvre | Cours |
|---|---|---|
| Token authentication | JWT signé en HS256, valable 1 h. Signature, algorithme et expiration vérifiés à chaque requête (`Jetons`) | Ch. 5, sécurité |
| Gateway authentication | Le jeton est vérifié à l'entrée. Avec Docker Compose, les participants ne sont pas publiés à l'extérieur | Ch. 5, sécurité |
| Contrôle d'accès | Une réservation n'est visible que par son propriétaire, les autres reçoivent 404 | Ch. 5, sécurité |
| Rate limiting | 10 écritures et 5 demandes de jeton par seconde, puis 429 | Ch. 5, sécurité et pannes |
| Prix calculé par le serveur | Le client ne peut pas choisir le montant débité | |

## Service de paiement

| Catégorie | Patrons |
|---|---|
| Scalabilité | Sans état, base propre, verrou optimiste sur le compte |
| Disponibilité | Débit et crédit idempotents, crédit comme compensation, transaction locale pour le virement, health check |
| Observabilité | Corrélation dans les logs, historique des opérations (type, montant, solde après, référence de la réservation), qui sert d'audit |
| Sécurité | Montants strictement positifs, solde jamais négatif, erreurs sans détail technique, service non publié avec Docker Compose |

## Service hôtel

| Catégorie | Patrons |
|---|---|
| Scalabilité | Sans état, base propre, verrou optimiste sur la catégorie de chambre |
| Disponibilité | `reserver` et `liberer` idempotents, `liberer` comme compensation, health check |
| Observabilité | Corrélation dans les logs, une ligne par requête avec sa durée |
| Sécurité | Validation des corps et des paramètres, erreurs sans détail technique, service non publié avec Docker Compose |

## Service vols

| Catégorie | Patrons |
|---|---|
| Scalabilité | Sans état, base propre, verrou optimiste sur le vol |
| Disponibilité | `reserver` et `liberer` idempotents, `liberer` comme compensation, health check |
| Observabilité | Corrélation dans les logs, une ligne par requête avec sa durée |
| Sécurité | Validation des corps et des paramètres, erreurs sans détail technique, service non publié avec Docker Compose |
