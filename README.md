# Tour-Opérateurs — Réservation de tours en microservices

Projet du module SOA / Services Web, ENIT. Une réservation de tour réunit un vol, une chambre d'hôtel et un paiement, gérés par trois microservices indépendants. Un quatrième, l'orchestrateur, les coordonne : soit tout est réservé et payé, soit tout est annulé.

## Groupe

| Membre | Partie |
|---|---|
| Amine Sridi | Orchestrateur `tour-service`, erreurs et validation de l'hôtel (`hotel-service-v2`) |
| Chaima El Akremi | Service hôtel |
| Yahya Houimdi | Service vols |
| Ahmed Ben Chaaben | Service paiement |

Dépôt : <https://github.com/Amine-Sridi/Tour-Operateurs>

## Architecture

```mermaid
flowchart LR
    C[Client] -->|JWT| T["tour-service :8080<br/>orchestrateur"]
    T -->|1. réserver les sièges| V["vols-microservice :8083"]
    T -->|2. réserver les chambres| H["hotel-service-v2 :8082"]
    T -->|3. débiter le compte| P["paiement-service :8081"]
    T --- DT[(réservations, état des sagas)]
    V --- DV[(vols)]
    H --- DH[(chambres)]
    P --- DP[(comptes, opérations)]
```

Java 17, Spring Boot 3, REST et JSON. Chaque service a sa propre base H2.

## Démarrage rapide

Il faut un JDK 17 et Maven. Un terminal par service :

```bash
cd paiement-service  && mvn spring-boot:run
cd hotel-service-v2  && mvn spring-boot:run
cd vols-microservice && mvn spring-boot:run
cd tour-service      && mvn spring-boot:run
```

Puis, dans Git Bash, Linux ou macOS : `bash scripts/demo.sh`. Le détail est dans la [procédure de mise en marche](docs/demarrage.md).

## Documentation

| Document | Contenu |
|---|---|
| [APIs](docs/apis.md) | Endpoints des quatre services, exemples, fichiers [OpenAPI](docs/openapi) |
| [Bonnes pratiques et codes HTTP](docs/bonnes-pratiques.md) | Services de paiement, d'hôtel et de vols |
| [Patrons par service](docs/patrons.md) | Scalabilité, disponibilité, observabilité, sécurité |
| [Réservation de tour](docs/reservation-tour.md) | Saga, compensation, pannes, garanties, convergence et cohérence |
| [Mise en marche](docs/demarrage.md) | Maven, Docker, réglages, problèmes courants |
| [Preuves](docs/preuves/README.md) | Tests, scénarios exécutés, mesures, captures |

Documents de conception : [paiement](docs/01-microservice-paiement.md), [hôtel](docs/02-microservice-hotel-core.md), [erreurs de l'hôtel](docs/03-microservice-hotel-exceptions.md), [vols](docs/04-microservice-vols.md), puis l'intégration à l'orchestrateur : [vols](docs/05-vols-integration.md), [paiement](docs/06-paiement-integration.md), [hôtel](docs/07-hotel-integration.md).

> `hotel-service` est la première version du service hôtel, gardée comme historique. L'application utilise `hotel-service-v2`. Les deux occupent le port 8082 : ne pas les lancer ensemble.

<!-- ETAT-INTEGRATION : supprimer ce bloc quand les trois branches integration/* sont fusionnées -->
> **Intégration en cours.** Cette documentation décrit les services une fois les documents 05, 06 et 07 appliqués. Avant cela, le service vols n'a pas les endpoints `disponibilite`, `reserver` et `liberer`, et une réservation de tour ne peut pas aboutir.
