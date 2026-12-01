# Microservice **Hôtel** — Part A: **Core** (basics: CRUD + web services)

> **Owner:** Colleague 2A · **Branch:** `feature/hotel-core` · **Port:** `8082`
> **Scope:** Room categories (`chambres`: type, capacity, available count) with CRUD + reserve/release, **without dates**. **Nominal behaviour only.** Colleague 2B (`feature/hotel-exceptions`, doc `03`) adds the exceptions on top of your code, so keep the method names and signatures below exactly as written.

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

> `prix` is **not** in the original subject (type, capacité, nombre dispo). It is added so the orchestrator can compute the amount to debit. Remove it only if the whole team agrees.

### Table

```sql
CREATE TABLE chambres (
  id                BIGINT AUTO_INCREMENT PRIMARY KEY,
  type              VARCHAR(30)    NOT NULL UNIQUE,   -- SIMPLE, DOUBLE, TRIPLE, SUITE ...
  capacite          INT            NOT NULL,          -- persons per room
  nombre_disponible INT            NOT NULL,          -- free rooms of this type
  prix              DECIMAL(10,2)  NOT NULL           -- price per room (no dates)
);
```
One row = one room **category**.

### Class diagram

```mermaid
classDiagram
    direction LR

    class Chambre {
        <<Entity>>
        -Long id
        -String type
        -int capacite
        -int nombreDisponible
        -BigDecimal prix
    }
    class ChambreRepository {
        <<interface>>
        +findByType(String type) Optional~Chambre~
        +findByCapaciteGreaterThanEqual(int capacite) List~Chambre~
    }
    class ChambreService {
        <<interface>>
        +create(ChambreRequest req) ChambreResponse
        +findAll(Integer capaciteMin) List~ChambreResponse~
        +findById(Long id) ChambreResponse
        +update(Long id, ChambreRequest req) ChambreResponse
        +delete(Long id) void
        +verifierDisponibilite(Long id, int nombreChambres, Integer nombrePersonnes) DisponibiliteResponse
        +reserver(Long id, ReservationChambreRequest req) ChambreResponse
        +liberer(Long id, LiberationChambreRequest req) ChambreResponse
    }
    class ChambreServiceImpl {
        -ChambreRepository repository
        -ChambreMapper mapper
        -findChambre(Long id) Chambre
    }
    class ChambreController {
        <<RestController>>
        -ChambreService service
        +create(ChambreRequest) ResponseEntity~ChambreResponse~
        +getAll(Integer capaciteMin) ResponseEntity~List~
        +getOne(Long id) ResponseEntity~ChambreResponse~
        +update(Long id, ChambreRequest) ResponseEntity~ChambreResponse~
        +delete(Long id) ResponseEntity~Void~
        +disponibilite(Long id, int chambres, Integer personnes) ResponseEntity~DisponibiliteResponse~
        +reserver(Long id, ReservationChambreRequest) ResponseEntity~ChambreResponse~
        +liberer(Long id, LiberationChambreRequest) ResponseEntity~ChambreResponse~
    }
    class ChambreMapper {
        +toEntity(ChambreRequest r) Chambre
        +updateEntity(Chambre c, ChambreRequest r) void
        +toResponse(Chambre c) ChambreResponse
    }

    ChambreController --> ChambreService
    ChambreServiceImpl ..|> ChambreService
    ChambreServiceImpl --> ChambreRepository
    ChambreServiceImpl --> ChambreMapper
    ChambreRepository ..> Chambre
```

### DTOs (Java records)

```java
public record ChambreRequest(String type, Integer capacite, Integer nombreDisponible, BigDecimal prix) {}  // POST & PUT
public record ReservationChambreRequest(Integer nombreChambres, Integer nombrePersonnes) {}             // nombrePersonnes optional
public record LiberationChambreRequest(Integer nombreChambres) {}

public record ChambreResponse(Long id, String type, int capacite, int nombreDisponible, BigDecimal prix) {}
public record DisponibiliteResponse(Long chambreId, String type, int nombreDemande, int nombreDisponible,
                                    boolean disponible, boolean capaciteSuffisante, BigDecimal prixTotal) {}
```

---

## 2. Web service endpoints (contract)

Base URL: `http://localhost:8082/api/v1`

| # | Method | Path | Request body / query | Response |
|---|---|---|---|---|
| H1 | `POST` | `/chambres` | `ChambreRequest` | `201` `ChambreResponse` + `Location` |
| H2 | `GET` | `/chambres` | `?capaciteMin=` (optional) | `200` `ChambreResponse[]` |
| H3 | `GET` | `/chambres/{id}` | — | `200` `ChambreResponse` |
| H4 | `PUT` | `/chambres/{id}` | `ChambreRequest` | `200` `ChambreResponse` |
| H5 | `DELETE` | `/chambres/{id}` | — | `204` |
| H6 | `GET` | `/chambres/{id}/disponibilite` | `?chambres=k&personnes=p` (`personnes` optional) | `200` `DisponibiliteResponse` |
| H7 | `POST` | `/chambres/{id}/reserver` | `ReservationChambreRequest` | `200` `ChambreResponse` |
| H8 | `POST` | `/chambres/{id}/liberer` | `LiberationChambreRequest` | `200` `ChambreResponse` |

> **Used by the orchestrator:** H6 (check, gives `prixTotal`), H7 (book), H8 (undo), H2/H3 (catalogue).

### Examples

**H1 — create**
```http
POST /api/v1/chambres
Content-Type: application/json

{ "type": "DOUBLE", "capacite": 2, "nombreDisponible": 15, "prix": 180.00 }
```
```http
201 Created
Location: /api/v1/chambres/2

{ "id": 2, "type": "DOUBLE", "capacite": 2, "nombreDisponible": 15, "prix": 180.00 }
```

**H2 — list with filter**
```http
GET /api/v1/chambres?capaciteMin=3
→ 200 [ { "id": 3, "type": "TRIPLE", "capacite": 3, "nombreDisponible": 6, "prix": 240.00 },
        { "id": 4, "type": "SUITE",  "capacite": 4, "nombreDisponible": 2, "prix": 450.00 } ]
```

**H4 — update**
```http
PUT /api/v1/chambres/2
{ "type": "DOUBLE", "capacite": 2, "nombreDisponible": 20, "prix": 175.00 }
→ 200 { "id": 2, "type": "DOUBLE", "capacite": 2, "nombreDisponible": 20, "prix": 175.00 }
```

**H6 — availability**
```http
GET /api/v1/chambres/2/disponibilite?chambres=2&personnes=4
→ 200 { "chambreId": 2, "type": "DOUBLE", "nombreDemande": 2, "nombreDisponible": 20,
        "disponible": true, "capaciteSuffisante": true, "prixTotal": 350.00 }
```

**H7 — reserve**
```http
POST /api/v1/chambres/2/reserver
{ "nombreChambres": 2, "nombrePersonnes": 4 }
→ 200 { "id": 2, "type": "DOUBLE", "capacite": 2, "nombreDisponible": 18, "prix": 175.00 }
```

**H8 — release**
```http
POST /api/v1/chambres/2/liberer
{ "nombreChambres": 2 }
→ 200 { "id": 2, "type": "DOUBLE", "capacite": 2, "nombreDisponible": 20, "prix": 175.00 }
```

---

## 3. Nominal cases

| UC | Operation | Steps | Result |
|---|---|---|---|
| UC-H1 | Create room category | `mapper.toEntity` → save → map | 201, created |
| UC-H2 | List | `capaciteMin == null ? findAll() : findByCapaciteGreaterThanEqual(capaciteMin)` → map | 200, list |
| UC-H3 | Read | `findChambre(id)` → map | 200, room category |
| UC-H4 | Update | `findChambre` → `mapper.updateEntity` → save → map | 200, updated |
| UC-H5 | Delete | `findChambre` → delete | 204 |
| UC-H6 | Check availability | `findChambre` → `disponible = dispo >= k`, `capaciteSuffisante = p == null \|\| capacite × k >= p`, `prixTotal = prix × k` (no change) | 200, booleans + price |
| UC-H7 | Reserve | `findChambre` → `nombreDisponible -= k` → save → map | 200, stock decreased |
| UC-H8 | Release | `findChambre` → `nombreDisponible += k` → save → map | 200, stock increased |

---

## 4. Method signatures

```java
@Entity @Table(name = "chambres")
public class Chambre {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, unique = true, length = 30)    private String type;
    @Column(nullable = false)                                private int capacite;
    @Column(name = "nombre_disponible", nullable = false)    private int nombreDisponible;
    @Column(nullable = false, precision = 10, scale = 2)     private BigDecimal prix;
}

public interface ChambreRepository extends JpaRepository<Chambre, Long> {
    Optional<Chambre> findByType(String type);
    List<Chambre> findByCapaciteGreaterThanEqual(int capacite);
}

@Component
public class ChambreMapper {
    public Chambre toEntity(ChambreRequest r);
    public void updateEntity(Chambre target, ChambreRequest r);
    public ChambreResponse toResponse(Chambre c);
}

@Service @RequiredArgsConstructor
public class ChambreServiceImpl implements ChambreService {
    private final ChambreRepository repository;
    private final ChambreMapper mapper;

    @Transactional public ChambreResponse create(ChambreRequest req);
    @Transactional(readOnly = true) public List<ChambreResponse> findAll(Integer capaciteMin);
    @Transactional(readOnly = true) public ChambreResponse findById(Long id);
    @Transactional public ChambreResponse update(Long id, ChambreRequest req);
    @Transactional public void delete(Long id);
    @Transactional(readOnly = true)
    public DisponibiliteResponse verifierDisponibilite(Long id, int nombreChambres, Integer nombrePersonnes);
    @Transactional public ChambreResponse reserver(Long id, ReservationChambreRequest req);
    @Transactional public ChambreResponse liberer(Long id, LiberationChambreRequest req);

    // single lookup point: 2B will replace orElseThrow() with orElseThrow(() -> new ChambreNotFoundException(id))
    private Chambre findChambre(Long id) { return repository.findById(id).orElseThrow(); }
}

@RestController @RequestMapping("/api/v1/chambres") @RequiredArgsConstructor
public class ChambreController {
    @PostMapping                        ResponseEntity<ChambreResponse> create(@RequestBody ChambreRequest req);          // 201 + Location
    @GetMapping                         ResponseEntity<List<ChambreResponse>> getAll(@RequestParam(required = false) Integer capaciteMin);
    @GetMapping("/{id}")                ResponseEntity<ChambreResponse> getOne(@PathVariable Long id);
    @PutMapping("/{id}")                ResponseEntity<ChambreResponse> update(@PathVariable Long id, @RequestBody ChambreRequest req);
    @DeleteMapping("/{id}")             ResponseEntity<Void> delete(@PathVariable Long id);                               // 204
    @GetMapping("/{id}/disponibilite")  ResponseEntity<DisponibiliteResponse> disponibilite(@PathVariable Long id,
                                            @RequestParam("chambres") int chambres,
                                            @RequestParam(value = "personnes", required = false) Integer personnes);
    @PostMapping("/{id}/reserver")      ResponseEntity<ChambreResponse> reserver(@PathVariable Long id, @RequestBody ReservationChambreRequest req);
    @PostMapping("/{id}/liberer")       ResponseEntity<ChambreResponse> liberer(@PathVariable Long id, @RequestBody LiberationChambreRequest req);
}
```

---

## 5. Config, seed & checklist

```yaml
# application.yml
server:
  port: 8082
spring:
  application.name: hotel-service
  datasource.url: jdbc:h2:mem:hoteldb
  jpa.hibernate.ddl-auto: update
  jpa.defer-datasource-initialization: true
  h2.console.enabled: true
```
```sql
-- data.sql
INSERT INTO chambres (type, capacite, nombre_disponible, prix) VALUES
 ('SIMPLE', 1, 10, 120.00),
 ('DOUBLE', 2, 15, 180.00),
 ('TRIPLE', 3,  6, 240.00),
 ('SUITE',  4,  2, 450.00);
```

- [ ] `pom.xml`: web, data-jpa, h2, mysql-connector-j, springdoc-openapi-starter-webmvc-ui, lombok (optional)
- [ ] Entity, repository, DTO records, mapper
- [ ] `ChambreService` + `ChambreServiceImpl` (keep `findChambre` as the **only** place that loads a `Chambre`)
- [ ] `ChambreController` (201 + `Location` on create, 204 on delete)
- [ ] `application.yml` + `data.sql`
- [ ] Tests: one per nominal case UC-H1 … UC-H8
- [ ] Swagger UI at `http://localhost:8082/swagger-ui.html` matches section 2
- [ ] PR → `develop` **early**, then tell 2B so they can plug the exceptions in
