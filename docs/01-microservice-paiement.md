# Microservice **Paiement** — Specification (basics: CRUD + web services)

> **Owner:** Colleague 1 · **Branch:** `feature/paiement` · **Port:** `8081`
> **Scope:** Accounts (`comptes`: number and balance) with CRUD, plus the money operations on them (debit, credit, transfer, history). **Nominal behaviour only. No exception handling in this phase.**

---

## 0. Shared conventions (identical in the 4 docs)

| Item | Convention |
|---|---|
| Stack | Java 17, Spring Boot 3.x, Spring Web, Spring Data JPA, H2 (dev) / MySQL, `springdoc-openapi` |
| Style | REST + JSON, base path **`/api/v1`** |
| Ports | `tour-operateur` (orchestrator, later) **8080** · `paiement` **8081** · `hotel` **8082** · `vols` **8083** |
| Root package | `tn.enit.touroperateur.<service>` → `.entity`, `.repository`, `.dto`, `.mapper`, `.service`, `.service.impl`, `.controller` |
| Live contract | OpenAPI at `/v3/api-docs`, Swagger UI at `/swagger-ui.html`. **This file is the contract until the code exists**; any change to a path, field name or type must be agreed by the team. |
| Money | `BigDecimal`, scale 2, sent as JSON number (`250.00`) |
| Write methods | `@Transactional` on every method that modifies data |
| Branches | `feature/paiement`, `feature/hotel-core`, `feature/hotel-exceptions`, `feature/vols` → PR into `develop` → `main` |

### Scope of this phase

| Member | Builds |
|---|---|
| Paiement | CRUD + web service endpoints (basics only) |
| Vols | CRUD + web service endpoints (basics only) |
| Hôtel — core | CRUD + web service endpoints (basics only) |
| Hôtel — exceptions | Exceptions, input validation and error responses **of the hotel service**, on top of hôtel-core |

Error handling for Paiement and Vols is **out of scope** for now. They only implement the nominal (happy-path) behaviour. Once the hotel exceptions are done, the other services can reuse the same pattern.

### HTTP status codes used in this phase

| Code | When |
|---|---|
| `200 OK` | Read, update or business operation done |
| `201 Created` | Resource created (+ `Location` header) |
| `204 No Content` | Delete done |

### How the orchestrator will chain the services (later)

```
1. GET  vols:8083     /api/v1/vols/{numero}/disponibilite?sieges=n          → disponible, prixTotal
2. GET  hotel:8082    /api/v1/chambres/{id}/disponibilite?chambres=k        → disponible, prixTotal
3. GET  paiement:8081 /api/v1/comptes/{numero}/solde-suffisant?montant=m    → suffisant
4. POST paiement:8081 /api/v1/comptes/{numero}/debit    {montant = m, reference = bookingRef}
5. POST vols:8083     /api/v1/vols/{numero}/reserver    {nombreSieges = n}
6. POST hotel:8082    /api/v1/chambres/{id}/reserver    {nombreChambres = k}
Undo (compensation) endpoints, already part of the basics:
 - POST paiement .../credit   (refund, same reference)
 - POST vols     .../liberer
 - POST hotel    .../liberer
```
The **check** endpoints (1–3) always answer `200` with a boolean, so the orchestrator can decide before changing anything, even without exception handling.

---

## 1. Data model

### Tables

```sql
CREATE TABLE comptes (
  id             BIGINT AUTO_INCREMENT PRIMARY KEY,
  numero         VARCHAR(20)    NOT NULL UNIQUE,
  solde          DECIMAL(15,2)  NOT NULL,
  date_creation  TIMESTAMP      NOT NULL
);

CREATE TABLE operations (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  compte_id       BIGINT         NOT NULL REFERENCES comptes(id) ON DELETE CASCADE,
  type            VARCHAR(20)    NOT NULL,   -- CREDIT | DEBIT | VIREMENT_EMIS | VIREMENT_RECU | AJUSTEMENT
  montant         DECIMAL(15,2)  NOT NULL,
  solde_apres     DECIMAL(15,2)  NOT NULL,
  reference       VARCHAR(50),               -- booking reference sent by the orchestrator
  date_operation  TIMESTAMP      NOT NULL
);
```

### Class diagram

```mermaid
classDiagram
    direction LR

    class Compte {
        <<Entity>>
        -Long id
        -String numero
        -BigDecimal solde
        -LocalDateTime dateCreation
        -List~Operation~ operations
    }
    class Operation {
        <<Entity>>
        -Long id
        -TypeOperation type
        -BigDecimal montant
        -BigDecimal soldeApres
        -String reference
        -LocalDateTime dateOperation
        -Compte compte
    }
    class TypeOperation {
        <<enumeration>>
        CREDIT
        DEBIT
        VIREMENT_EMIS
        VIREMENT_RECU
        AJUSTEMENT
    }
    Compte "1" --> "*" Operation : operations
    Operation --> TypeOperation

    class CompteRepository {
        <<interface>>
        +findByNumero(String numero) Optional~Compte~
    }
    class OperationRepository {
        <<interface>>
        +findByCompteNumeroOrderByDateOperationDesc(String numero) List~Operation~
    }

    class CompteService {
        <<interface>>
        +createCompte(CreateCompteRequest req) CompteResponse
        +getAllComptes() List~CompteResponse~
        +getCompte(String numero) CompteResponse
        +updateSolde(String numero, UpdateSoldeRequest req) CompteResponse
        +deleteCompte(String numero) void
        +debiter(String numero, MontantRequest req) CompteResponse
        +crediter(String numero, MontantRequest req) CompteResponse
        +virement(VirementRequest req) VirementResponse
        +soldeSuffisant(String numero, BigDecimal montant) SoldeCheckResponse
        +getOperations(String numero) List~OperationResponse~
    }
    class CompteServiceImpl {
        -CompteRepository compteRepository
        -OperationRepository operationRepository
        -CompteMapper mapper
        -findCompte(String numero) Compte
        -enregistrerOperation(Compte c, TypeOperation t, BigDecimal m, String ref) void
    }
    class CompteController {
        <<RestController>>
        -CompteService service
        +create(CreateCompteRequest) ResponseEntity~CompteResponse~
        +getAll() ResponseEntity~List~
        +getOne(String numero) ResponseEntity~CompteResponse~
        +updateSolde(String numero, UpdateSoldeRequest) ResponseEntity~CompteResponse~
        +delete(String numero) ResponseEntity~Void~
        +debit(String numero, MontantRequest) ResponseEntity~CompteResponse~
        +credit(String numero, MontantRequest) ResponseEntity~CompteResponse~
        +virement(VirementRequest) ResponseEntity~VirementResponse~
        +soldeSuffisant(String numero, BigDecimal montant) ResponseEntity~SoldeCheckResponse~
        +operations(String numero) ResponseEntity~List~
    }
    class CompteMapper {
        +toEntity(CreateCompteRequest r) Compte
        +toResponse(Compte c) CompteResponse
        +toResponse(Operation o) OperationResponse
    }

    CompteController --> CompteService
    CompteServiceImpl ..|> CompteService
    CompteServiceImpl --> CompteRepository
    CompteServiceImpl --> OperationRepository
    CompteServiceImpl --> CompteMapper
    CompteRepository ..> Compte
    OperationRepository ..> Operation
```

### DTOs (Java records)

```java
// Requests
public record CreateCompteRequest(String numero, BigDecimal soldeInitial) {}
public record UpdateSoldeRequest(BigDecimal solde) {}                       // admin correction
public record MontantRequest(BigDecimal montant, String reference) {}       // reference optional
public record VirementRequest(String compteSource, String compteDestination,
                              BigDecimal montant, String reference) {}

// Responses
public record CompteResponse(Long id, String numero, BigDecimal solde, LocalDateTime dateCreation) {}
public record OperationResponse(Long id, TypeOperation type, BigDecimal montant,
                                BigDecimal soldeApres, String reference, LocalDateTime dateOperation) {}
public record VirementResponse(CompteResponse source, CompteResponse destination, String reference) {}
public record SoldeCheckResponse(String numero, BigDecimal solde, BigDecimal montantDemande, boolean suffisant) {}
```

---

## 2. Web service endpoints (contract)

Base URL: `http://localhost:8081/api/v1`

| # | Method | Path | Request body / query | Response |
|---|---|---|---|---|
| P1 | `POST` | `/comptes` | `CreateCompteRequest` | `201` `CompteResponse` + `Location` |
| P2 | `GET` | `/comptes` | — | `200` `CompteResponse[]` |
| P3 | `GET` | `/comptes/{numero}` | — | `200` `CompteResponse` |
| P4 | `PUT` | `/comptes/{numero}` | `UpdateSoldeRequest` | `200` `CompteResponse` |
| P5 | `DELETE` | `/comptes/{numero}` | — | `204` |
| P6 | `POST` | `/comptes/{numero}/debit` | `MontantRequest` | `200` `CompteResponse` |
| P7 | `POST` | `/comptes/{numero}/credit` | `MontantRequest` | `200` `CompteResponse` |
| P8 | `POST` | `/comptes/virement` | `VirementRequest` | `200` `VirementResponse` |
| P9 | `GET` | `/comptes/{numero}/solde-suffisant` | `?montant=` | `200` `SoldeCheckResponse` |
| P10 | `GET` | `/comptes/{numero}/operations` | — | `200` `OperationResponse[]` (newest first) |

> **Used by the orchestrator:** P9 (check), P6 (pay), P7 (refund), P3.

### Examples

**P1 — create**
```http
POST /api/v1/comptes
Content-Type: application/json

{ "numero": "CPT-0001", "soldeInitial": 1500.00 }
```
```http
201 Created
Location: /api/v1/comptes/CPT-0001

{ "id": 1, "numero": "CPT-0001", "solde": 1500.00, "dateCreation": "2026-12-01T10:00:00" }
```

**P4 — update balance**
```http
PUT /api/v1/comptes/CPT-0001
{ "solde": 2000.00 }
→ 200 { "id": 1, "numero": "CPT-0001", "solde": 2000.00, "dateCreation": "2026-12-01T10:00:00" }
```

**P6 — debit**
```http
POST /api/v1/comptes/CPT-0001/debit
{ "montant": 450.00, "reference": "BK-2026-0042" }
→ 200 { "id": 1, "numero": "CPT-0001", "solde": 1550.00, "dateCreation": "2026-12-01T10:00:00" }
```

**P7 — credit**
```http
POST /api/v1/comptes/CPT-0001/credit
{ "montant": 450.00, "reference": "BK-2026-0042" }
→ 200 { "id": 1, "numero": "CPT-0001", "solde": 2000.00, "dateCreation": "2026-12-01T10:00:00" }
```

**P8 — transfer**
```http
POST /api/v1/comptes/virement
{ "compteSource": "CPT-0001", "compteDestination": "CPT-AGENCE", "montant": 200.00, "reference": "BK-2026-0042" }
→ 200 { "source":      { "id": 1, "numero": "CPT-0001",   "solde": 1800.00,  "dateCreation": "..." },
        "destination": { "id": 3, "numero": "CPT-AGENCE", "solde": 10200.00, "dateCreation": "..." },
        "reference": "BK-2026-0042" }
```

**P9 — balance check**
```http
GET /api/v1/comptes/CPT-0001/solde-suffisant?montant=2000
→ 200 { "numero": "CPT-0001", "solde": 1800.00, "montantDemande": 2000.00, "suffisant": false }
```

**P10 — history**
```http
GET /api/v1/comptes/CPT-0001/operations
→ 200 [ { "id": 4, "type": "VIREMENT_EMIS", "montant": 200.00, "soldeApres": 1800.00, "reference": "BK-2026-0042", "dateOperation": "..." },
        { "id": 3, "type": "CREDIT",        "montant": 450.00, "soldeApres": 2000.00, "reference": "BK-2026-0042", "dateOperation": "..." } ]
```

---

## 3. Nominal cases

| UC | Operation | Steps | Result |
|---|---|---|---|
| UC-P1 | Create account | map request → `solde = soldeInitial`, `dateCreation = now()` → save → if `soldeInitial > 0` log `CREDIT` | 201, account created |
| UC-P2 | List accounts | `findAll()` → map | 200, list |
| UC-P3 | Read account | `findCompte(numero)` → map | 200, account |
| UC-P4 | Update balance | `findCompte` → log `AJUSTEMENT` (`montant = new − old`) → set solde → save | 200, new balance |
| UC-P5 | Delete account | `findCompte` → delete (operations deleted by cascade) | 204 |
| UC-P6 | Debit | `findCompte` → `solde -= montant` → save → log `DEBIT` | 200, new balance |
| UC-P7 | Credit | `findCompte` → `solde += montant` → save → log `CREDIT` | 200, new balance |
| UC-P8 | Transfer | **one transaction**: debit source (log `VIREMENT_EMIS`) + credit destination (log `VIREMENT_RECU`) | 200, both balances |
| UC-P9 | Balance check | `findCompte` → `suffisant = solde >= montant` (no change) | 200, boolean |
| UC-P10 | History | `findByCompteNumeroOrderByDateOperationDesc` → map | 200, list |

---

## 4. Method signatures

```java
@Entity @Table(name = "comptes")
public class Compte {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, unique = true, length = 20)    private String numero;
    @Column(nullable = false, precision = 15, scale = 2)     private BigDecimal solde;
    @Column(name = "date_creation", nullable = false)        private LocalDateTime dateCreation;
    @OneToMany(mappedBy = "compte", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Operation> operations = new ArrayList<>();
}

@Entity @Table(name = "operations")
public class Operation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Enumerated(EnumType.STRING) @Column(nullable = false)  private TypeOperation type;
    @Column(nullable = false, precision = 15, scale = 2)     private BigDecimal montant;
    @Column(name = "solde_apres", nullable = false, precision = 15, scale = 2) private BigDecimal soldeApres;
    @Column(length = 50)                                     private String reference;
    @Column(name = "date_operation", nullable = false)       private LocalDateTime dateOperation;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "compte_id", nullable = false) private Compte compte;
}

public enum TypeOperation { CREDIT, DEBIT, VIREMENT_EMIS, VIREMENT_RECU, AJUSTEMENT }

public interface CompteRepository extends JpaRepository<Compte, Long> {
    Optional<Compte> findByNumero(String numero);
}
public interface OperationRepository extends JpaRepository<Operation, Long> {
    List<Operation> findByCompteNumeroOrderByDateOperationDesc(String numero);
}

@Service @RequiredArgsConstructor
public class CompteServiceImpl implements CompteService {
    @Transactional public CompteResponse createCompte(CreateCompteRequest req);
    @Transactional(readOnly = true) public List<CompteResponse> getAllComptes();
    @Transactional(readOnly = true) public CompteResponse getCompte(String numero);
    @Transactional public CompteResponse updateSolde(String numero, UpdateSoldeRequest req);
    @Transactional public void deleteCompte(String numero);
    @Transactional public CompteResponse debiter(String numero, MontantRequest req);
    @Transactional public CompteResponse crediter(String numero, MontantRequest req);
    @Transactional public VirementResponse virement(VirementRequest req);
    @Transactional(readOnly = true) public SoldeCheckResponse soldeSuffisant(String numero, BigDecimal montant);
    @Transactional(readOnly = true) public List<OperationResponse> getOperations(String numero);

    private Compte findCompte(String numero) { return compteRepository.findByNumero(numero).orElseThrow(); }
    private void enregistrerOperation(Compte c, TypeOperation type, BigDecimal montant, String reference);
}

@RestController @RequestMapping("/api/v1/comptes") @RequiredArgsConstructor
public class CompteController {
    @PostMapping                              ResponseEntity<CompteResponse> create(@RequestBody CreateCompteRequest req);   // 201 + Location
    @GetMapping                               ResponseEntity<List<CompteResponse>> getAll();
    @GetMapping("/{numero}")                  ResponseEntity<CompteResponse> getOne(@PathVariable String numero);
    @PutMapping("/{numero}")                  ResponseEntity<CompteResponse> updateSolde(@PathVariable String numero, @RequestBody UpdateSoldeRequest req);
    @DeleteMapping("/{numero}")               ResponseEntity<Void> delete(@PathVariable String numero);                    // 204
    @PostMapping("/{numero}/debit")           ResponseEntity<CompteResponse> debit(@PathVariable String numero, @RequestBody MontantRequest req);
    @PostMapping("/{numero}/credit")          ResponseEntity<CompteResponse> credit(@PathVariable String numero, @RequestBody MontantRequest req);
    @PostMapping("/virement")                 ResponseEntity<VirementResponse> virement(@RequestBody VirementRequest req);
    @GetMapping("/{numero}/solde-suffisant")  ResponseEntity<SoldeCheckResponse> soldeSuffisant(@PathVariable String numero, @RequestParam BigDecimal montant);
    @GetMapping("/{numero}/operations")       ResponseEntity<List<OperationResponse>> operations(@PathVariable String numero);
}
```

---

## 5. Config, seed & checklist

```yaml
# application.yml
server:
  port: 8081
spring:
  application.name: paiement-service
  datasource.url: jdbc:h2:mem:paiementdb
  jpa.hibernate.ddl-auto: update
  jpa.defer-datasource-initialization: true
  h2.console.enabled: true
```
```sql
-- data.sql
INSERT INTO comptes (numero, solde, date_creation) VALUES
 ('CPT-0001',    1500.00, CURRENT_TIMESTAMP),
 ('CPT-0002',     300.00, CURRENT_TIMESTAMP),
 ('CPT-AGENCE', 10000.00, CURRENT_TIMESTAMP);
```

- [ ] `pom.xml`: web, data-jpa, h2, mysql-connector-j, springdoc-openapi-starter-webmvc-ui, lombok (optional)
- [ ] Entities `Compte`, `Operation`, enum `TypeOperation`
- [ ] Repositories
- [ ] DTO records + `CompteMapper`
- [ ] `CompteService` + `CompteServiceImpl` (`virement` in a single transaction)
- [ ] `CompteController` (201 + `Location` on create, 204 on delete)
- [ ] `application.yml` + `data.sql`
- [ ] Tests: one per nominal case UC-P1 … UC-P10
- [ ] Swagger UI at `http://localhost:8081/swagger-ui.html` matches section 2
