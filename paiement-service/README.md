# paiement-service

Microservice Paiement (Spring Boot 3.4, Java 17), port **8081**. Spec : `01-microservice-paiement.md`.

## Importer dans Eclipse
1. `File > Import... > Maven > Existing Maven Projects`, choisir ce dossier, `Finish`.
2. Attendre le telechargement des dependances Maven.
3. Clic droit sur `PaiementServiceApplication.java` > `Run As > Java Application`.

Pas besoin de Lombok : getters, setters et constructeurs sont ecrits a la main.

## Tester
- Swagger UI : http://localhost:8081/swagger-ui.html
- OpenAPI JSON : http://localhost:8081/v3/api-docs
- Console H2 : http://localhost:8081/h2-console (JDBC URL `jdbc:h2:mem:paiementdb`, user `sa`, mot de passe vide)
- Tests JUnit (UC-P1 a UC-P10) : clic droit sur le projet > `Run As > Maven test`, ou `mvn test`.

Comptes de depart (`data.sql`) : `CPT-0001` (1500.00), `CPT-0002` (300.00), `CPT-AGENCE` (10000.00).
La base H2 est en memoire : elle repart de zero a chaque redemarrage.
