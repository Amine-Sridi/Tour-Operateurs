# Mise en marche

## Prérequis

- JDK 17 ou plus récent (`java -version`)
- Maven 3.8 ou plus récent (`mvn -version`)
- Ports 8080 à 8083 libres
- Ou bien Docker seul, avec la [deuxième méthode](#avec-docker-compose)

```bash
git clone https://github.com/Amine-Sridi/Tour-Operateurs.git
cd Tour-Operateurs
```

## Avec Maven

Un terminal par service. L'ordre n'a pas d'importance : l'orchestrateur supporte l'absence des autres.

| Terminal | Commande | Port |
|---|---|---|
| 1 | `cd paiement-service` puis `mvn spring-boot:run` | 8081 |
| 2 | `cd hotel-service-v2` puis `mvn spring-boot:run` | 8082 |
| 3 | `cd vols-microservice` puis `mvn spring-boot:run` | 8083 |
| 4 | `cd tour-service` puis `mvn spring-boot:run` | 8080 |

Vérifier que tout est prêt : ouvrir <http://localhost:8080/health/ready>, et la même adresse sur les ports 8081, 8082 et 8083.

## Avec Docker Compose

```bash
docker compose up --build
```

Seul le port 8080 est ouvert, les trois autres services restent sur le réseau interne. Pour les ouvrir aussi, le temps d'une démonstration :

```bash
docker compose -f docker-compose.yml -f docker-compose.demo.yml up --build
```

## Première réservation

**Avec Swagger** : <http://localhost:8080/swagger-ui.html>

1. `POST /api/v1/auth/token` avec `{"utilisateur": "alice", "motDePasse": "demo-alice"}`.
2. Copier `accessToken`, cliquer sur **Authorize**, coller.
3. `POST /api/v1/reservations` avec :

```json
{ "compte": "CPT-0001", "vol": "TU712", "nombreSieges": 2, "chambreId": 2, "nombreChambres": 1, "nombrePersonnes": 2 }
```

**Avec le script** (Git Bash, Linux ou macOS) : `bash scripts/demo.sh` joue une réservation, un doublon, une annulation et des refus, et affiche les stocks avant et après.

**Montrer une panne** : arrêter le service hôtel (Ctrl+C), envoyer plusieurs réservations et observer les 503, puis `/health/ready` où le disjoncteur passe à `OUVERT`. Relancer l'hôtel : après 10 s, les réservations passent de nouveau.

## Données de départ

| Service | Données |
|---|---|
| Paiement | `CPT-0001` (1500), `CPT-0002` (300), `CPT-AGENCE` (10000) |
| Hôtel | 1 `SIMPLE` (10 chambres, 120), 2 `DOUBLE` (15, 180), 3 `TRIPLE` (6, 240), 4 `SUITE` (2, 450) |
| Vols | `TU712` (150 sièges, 320), `TU214` (80, 210), `AF1145` (5, 450) |
| Tour | Utilisateurs `alice` / `demo-alice` et `bob` / `demo-bob` |

Les bases des trois participants sont en mémoire et repartent de zéro à chaque démarrage. Celle de l'orchestrateur est dans `tour-service/data` : l'état des sagas doit survivre à un arrêt. Pour repartir de zéro partout, arrêter les services et supprimer ce dossier.

## Tests

Dans chaque dossier de service : `mvn test`. Aucun autre service n'est nécessaire : l'orchestrateur est testé avec de faux participants que les tests mettent en panne.

## Réglages

| Variable | Rôle | Défaut |
|---|---|---|
| `VOLS_URL`, `HOTEL_URL`, `PAIEMENT_URL` | Adresses des participants | `http://localhost:8083`, `8082`, `8081` |
| `TOUR_JWT_SECRET` | Clé de signature des jetons, 32 caractères au moins | Clé aléatoire à chaque démarrage |
| `TOUR_MDP_ALICE`, `TOUR_MDP_BOB` | Mots de passe de démonstration | `demo-alice`, `demo-bob` |
| `TOUR_DB_URL` | Base de l'orchestrateur | `jdbc:h2:file:./data/tourdb` |

Les délais, tentatives et seuils du disjoncteur sont dans `tour-service/src/main/resources/application.yml`.

## Problèmes courants

| Symptôme | Cause et solution |
|---|---|
| `Port 8082 was already in use` | `hotel-service` et `hotel-service-v2` utilisent le même port : ne lancer que `hotel-service-v2` |
| 401 après un redémarrage | La clé des jetons a changé : demander un nouveau jeton, ou définir `TOUR_JWT_SECRET` |
| 503 `SERVICE_INDISPONIBLE` | Le message nomme le service qui ne répond pas |
| 422 `SOLDE_INSUFFISANT` après plusieurs essais | `CPT-0001` est vide : annuler des réservations ou relancer le service paiement |
| `Database may be already in use` | Un autre orchestrateur est encore lancé |
