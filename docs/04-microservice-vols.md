# Microservice **Vols** — Specification (basics: CRUD + web services)

> **Owner:** Colleague 3 · **Branch:** `feature/vols` · **Port:** `8083`
> **Scope:** Flights (`vols`: number, available seats) with CRUD + reserve/release seats, **without dates**. **Nominal behaviour only. No exception handling in this phase.**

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

> `prix` is **not** in the original subject (numéro, nombre de sièges dispo). It is added so the orchestrator can compute the amount to debit. Remove it only if the whole team agrees.

### Table

```sql
CREATE TABLE vols (
  id                         BIGINT AUTO_INCREMENT PRIMARY KEY,
  numero                     VARCHAR(10)    NOT NULL UNIQUE,   -- e.g. TU712, AF1145
  nombre_sieges_disponibles  INT            NOT NULL,
  prix                       DECIMAL(10,2)  NOT NULL           -- price per seat
);
```
The business key is **`numero`** (used in every URL); `id` stays internal.

### Class diagram

```mermaid
classDiagram
    direction LR

    class Vol {
        <<Entity>>
        -Long id
        -String numero
        -int nombreSiegesDisponibles
        -BigDecimal prix
    }
    class VolRepository {
        <<interface>>
        +findByNumero(String numero) Optional~Vol~
        +findByNombreSiegesDisponiblesGreaterThanEqual(int sieges) List~Vol~
    }
    class VolService {
        <<interface>>
        +create(CreateVolRequest req) VolResponse
        +findAll(Integer siegesMin) List~VolResponse~
        +findByNumero(String numero) VolResponse
        +update(String numero, UpdateVolRequest req) VolResponse
        +delete(String numero) void
        +verifierDisponibilite(String numero, int nombreSieges) DisponibiliteVolResponse
        +reserver(String numero, SiegesRequest req) VolResponse
        +liberer(String numero, SiegesRequest req) VolResponse
    }
    class VolServiceImpl {
        -VolRepository repository
        -VolMapper mapper
        -findVol(String numero) Vol
    }
    class VolController {
        <<RestController>>
        -VolService service
        +create(CreateVolRequest) ResponseEntity~VolResponse~
        +getAll(Integer siegesMin) ResponseEntity~List~
        +getOne(String numero) ResponseEntity~VolResponse~
        +update(String numero, UpdateVolRequest) ResponseEntity~VolResponse~
        +delete(String numero) ResponseEntity~Void~
        +disponibilite(String numero, int sieges) ResponseEntity~DisponibiliteVolResponse~
        +reserver(String numero, SiegesRequest) ResponseEntity~VolResponse~
        +liberer(String numero, SiegesRequest) ResponseEntity~VolResponse~
    }
    class VolMapper {
        +toEntity(CreateVolRequest r) Vol
        +updateEntity(Vol v, UpdateVolRequest r) void
        +toResponse(Vol v) VolResponse
    }

    VolController --> VolService
    VolServiceImpl ..|> VolService
    VolServiceImpl --> VolRepository
    VolServiceImpl --> VolMapper
    VolRepository ..> Vol
```

### DTOs (Java records)

```java
public record CreateVolRequest(String numero, Integer nombreSiegesDisponibles, BigDecimal prix) {}
public record UpdateVolRequest(Integer nombreSiegesDisponibles, BigDecimal prix) {}   // numero is immutable
public record SiegesRequest(Integer nombreSieges) {}                                  // reserver & liberer

public record VolResponse(Long id, String numero, int nombreSiegesDisponibles, BigDecimal prix) {}
public record DisponibiliteVolResponse(String numero, int nombreDemande, int nombreDisponible,
                                       boolean disponible, BigDecimal prixTotal) {}
```

---

## 2. Web service endpoints (contract)

Base URL: `http://localhost:8083/api/v1`

| # | Method | Path | Request body / query | Response |
|---|---|---|---|---|
| V1 | `POST` | `/vols` | `CreateVolRequest` | `201` `VolResponse` + `Location` |
| V2 | `GET` | `/vols` | `?siegesMin=` (optional) | `200` `VolResponse[]` |
| V3 | `GET` | `/vols/{numero}` | — | `200` `VolResponse` |
| V4 | `PUT` | `/vols/{numero}` | `UpdateVolRequest` | `200` `VolResponse` |
| V5 | `DELETE` | `/vols/{numero}` | — | `204` |
| V6 | `GET` | `/vols/{numero}/disponibilite` | `?sieges=n` | `200` `DisponibiliteVolResponse` |
| V7 | `POST` | `/vols/{numero}/reserver` | `SiegesRequest` | `200` `VolResponse` |
| V8 | `POST` | `/vols/{numero}/liberer` | `SiegesRequest` | `200` `VolResponse` |

> **Used by the orchestrator:** V6 (check, gives `prixTotal`), V7 (book), V8 (undo), V2/V3 (catalogue).

### Examples

**V1 — create**
```http
POST /api/v1/vols
Content-Type: application/json

{ "numero": "TU712", "nombreSiegesDisponibles": 150, "prix": 320.00 }
```
```http
201 Created
Location: /api/v1/vols/TU712

{ "id": 1, "numero": "TU712", "nombreSiegesDisponibles": 150, "prix": 320.00 }
```

**V2 — list with filter**
```http
GET /api/v1/vols?siegesMin=100
→ 200 [ { "id": 1, "numero": "TU712", "nombreSiegesDisponibles": 150, "prix": 320.00 } ]
```

**V4 — update**
```http
PUT /api/v1/vols/TU712
{ "nombreSiegesDisponibles": 140, "prix": 299.00 }
→ 200 { "id": 1, "numero": "TU712", "nombreSiegesDisponibles": 140, "prix": 299.00 }
```

**V6 — availability**
```http
GET /api/v1/vols/TU712/disponibilite?sieges=3
→ 200 { "numero": "TU712", "nombreDemande": 3, "nombreDisponible": 140, "disponible": true, "prixTotal": 897.00 }
```

**V7 — reserve**
```http
POST /api/v1/vols/TU712/reserver
{ "nombreSieges": 3 }
→ 200 { "id": 1, "numero": "TU712", "nombreSiegesDisponibles": 137, "prix": 299.00 }
```

**V8 — release**
```http
POST /api/v1/vols/TU712/liberer
{ "nombreSieges": 3 }
→ 200 { "id": 1, "numero": "TU712", "nombreSiegesDisponibles": 140, "prix": 299.00 }
```

---

## 3. Nominal cases

| UC | Operation | Steps | Result |
|---|---|---|---|
| UC-V1 | Create flight | map → save → map | 201, flight created |
| UC-V2 | List flights | `siegesMin == null ? findAll() : findByNombreSiegesDisponiblesGreaterThanEqual(siegesMin)` → map | 200, list |
| UC-V3 | Read flight | `findVol(numero)` → map | 200, flight |
| UC-V4 | Update seats / price | `findVol` → `mapper.updateEntity` → save → map | 200, updated |
| UC-V5 | Delete flight | `findVol` → delete | 204 |
| UC-V6 | Check seats | `findVol` → `disponible = dispo >= n`, `prixTotal = prix × n` (no change) | 200, boolean + price |
| UC-V7 | Reserve seats | `findVol` → `dispo -= n` → save → map | 200, seats decreased |
| UC-V8 | Release seats | `findVol` → `dispo += n` → save → map | 200, seats increased |

---

## 4. Method signatures

```java
@Entity @Table(name = "vols")
public class Vol {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, unique = true, length = 10)        private String numero;
    @Column(name = "nombre_sieges_disponibles", nullable = false) private int nombreSiegesDisponibles;
    @Column(nullable = false, precision = 10, scale = 2)          private BigDecimal prix;
}

public interface VolRepository extends JpaRepository<Vol, Long> {
    Optional<Vol> findByNumero(String numero);
    List<Vol> findByNombreSiegesDisponiblesGreaterThanEqual(int sieges);
}

@Component
public class VolMapper {
    public Vol toEntity(CreateVolRequest r);
    public void updateEntity(Vol target, UpdateVolRequest r);
    public VolResponse toResponse(Vol v);
}

@Service @RequiredArgsConstructor
public class VolServiceImpl implements VolService {
    @Transactional public VolResponse create(CreateVolRequest req);
    @Transactional(readOnly = true) public List<VolResponse> findAll(Integer siegesMin);
    @Transactional(readOnly = true) public VolResponse findByNumero(String numero);
    @Transactional public VolResponse update(String numero, UpdateVolRequest req);
    @Transactional public void delete(String numero);
    @Transactional(readOnly = true) public DisponibiliteVolResponse verifierDisponibilite(String numero, int nombreSieges);
    @Transactional public VolResponse reserver(String numero, SiegesRequest req);
    @Transactional public VolResponse liberer(String numero, SiegesRequest req);

    private Vol findVol(String numero) { return repository.findByNumero(numero).orElseThrow(); }
}

@RestController @RequestMapping("/api/v1/vols") @RequiredArgsConstructor
public class VolController {
    @PostMapping                           ResponseEntity<VolResponse> create(@RequestBody CreateVolRequest req);          // 201 + Location
    @GetMapping                            ResponseEntity<List<VolResponse>> getAll(@RequestParam(required = false) Integer siegesMin);
    @GetMapping("/{numero}")               ResponseEntity<VolResponse> getOne(@PathVariable String numero);
    @PutMapping("/{numero}")               ResponseEntity<VolResponse> update(@PathVariable String numero, @RequestBody UpdateVolRequest req);
    @DeleteMapping("/{numero}")            ResponseEntity<Void> delete(@PathVariable String numero);                       // 204
    @GetMapping("/{numero}/disponibilite") ResponseEntity<DisponibiliteVolResponse> disponibilite(@PathVariable String numero, @RequestParam int sieges);
    @PostMapping("/{numero}/reserver")     ResponseEntity<VolResponse> reserver(@PathVariable String numero, @RequestBody SiegesRequest req);
    @PostMapping("/{numero}/liberer")      ResponseEntity<VolResponse> liberer(@PathVariable String numero, @RequestBody SiegesRequest req);
}
```

---

## 5. Config, seed & checklist

```yaml
# application.yml
server:
  port: 8083
spring:
  application.name: vols-service
  datasource.url: jdbc:h2:mem:volsdb
  jpa.hibernate.ddl-auto: update
  jpa.defer-datasource-initialization: true
  h2.console.enabled: true
```
```sql
-- data.sql
INSERT INTO vols (numero, nombre_sieges_disponibles, prix) VALUES
 ('TU712',  150, 320.00),
 ('TU214',   80, 210.00),
 ('AF1145',   5, 450.00);
```

- [ ] `pom.xml`: web, data-jpa, h2, mysql-connector-j, springdoc-openapi-starter-webmvc-ui, lombok (optional)
- [ ] Entity, repository, DTO records, mapper
- [ ] `VolService` + `VolServiceImpl`
- [ ] `VolController` (201 + `Location` on create, 204 on delete)
- [ ] `application.yml` + `data.sql`
- [ ] Tests: one per nominal case UC-V1 … UC-V8
- [ ] Swagger UI at `http://localhost:8083/swagger-ui.html` matches section 2
