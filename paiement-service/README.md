# paiement-service

Microservice Paiement (Spring Boot 3.4, Java 17), port **8081**.
La conception, les patrons et les appels sont expliques dans [PAIEMENT-SERVICE.md](PAIEMENT-SERVICE.md).

## Importer dans Eclipse
1. `File > Import... > Maven > Existing Maven Projects`, choisir ce dossier, `Finish`.
2. Attendre le telechargement des dependances Maven.
3. Clic droit sur `PaiementServiceApplication.java` > `Run As > Java Application`.

Pas besoin de Lombok : getters, setters et constructeurs sont ecrits a la main.

## Lancer et tester
- Lancer : `mvn spring-boot:run`
- Tests : clic droit sur le projet > `Run As > Maven test`, ou `mvn test`
- Swagger UI : http://localhost:8081/swagger-ui.html
- OpenAPI JSON : http://localhost:8081/v3/api-docs
- Sante : http://localhost:8081/health/live et http://localhost:8081/health/ready
- Console H2 : http://localhost:8081/h2-console (JDBC URL `jdbc:h2:mem:paiementdb`, user `sa`, mot de passe vide)

Comptes de depart (`data.sql`) : `CPT-0001` (1500.00), `CPT-0002` (300.00), `CPT-AGENCE` (10000.00).
La base H2 est en memoire : elle repart de zero a chaque redemarrage.
