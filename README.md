# Generieke janitor (Spring Boot 4, PostgreSQL)

Een kleine REST-service waarmee applicatietesten testdata kunnen opvragen, invoegen, wijzigen en
verwijderen, zonder eigen datasource.

| Module | Inhoud |
|---|---|
| `janitor-service` | de janitor zelf (draait naast de database) |
| `janitor-client` | de Java-interface `Janitor` en de REST-implementatie, voor in je tests |

1. [Janitor starten](#starten)
2. [Gebruiken in applicatietesten](#gebruiken-in-applicatietesten)
3. [REST API](#aanroepen)

## Starten
Vereist: Java 21, Maven en een PostgreSQL-database.

1. Geef de databasegebruiker rechten op de schema's en tabellen die de janitor mag gebruiken.
2. Zet de databasegegevens en start met het profiel `janitor`:

       export DB_URL=jdbc:postgresql://localhost:5432/mijndb
       export DB_USERNAME=janitor
       export DB_PASSWORD=...
       mvn -pl janitor-service spring-boot:run -Dspring-boot.run.profiles=janitor

   Of bouw een jar:

       mvn package
       java -jar janitor-service/target/generic-janitor-0.1.0-SNAPSHOT.jar --spring.profiles.active=janitor

Zonder het profiel `janitor` start de applicatie wel, maar zonder janitor-endpoints.
Activeer het alleen op testomgevingen.

Authenticatie zit niet in dit project. Voeg die toe voordat anderen de applicatie kunnen bereiken.
Geef de databasegebruiker alleen de benodigde rechten.

## Gebruiken in applicatietesten

### 1. Client beschikbaar maken
Lokaal: voer in de hoofdmap `mvn install` uit. Voor CI en collega's publiceer je de artifacts naar
jullie eigen Maven-repository (`mvn deploy`; daarvoor moet `distributionManagement` nog worden
ingesteld). `janitor-client` verwijst naar de parent-pom, dus die moet ook gepubliceerd worden.

Voeg in je applicatie toe:

```xml
<dependency>
    <groupId>nl.jkmv</groupId>
    <artifactId>janitor-client</artifactId>
    <version>0.1.0-SNAPSHOT</version>
    <scope>test</scope>
</dependency>
```

De client is gebouwd voor Java 21 en gebruikt `RestClient` en Jackson 3.

### 2. Configureren
In `src/test/resources/application.yml`:

```yaml
test:
  janitor:
    url: http://localhost:8080
    schema: app
```

Maak in je testcode een bean. Tests hangen alleen af van de interface `Janitor`.

```java
@TestConfiguration
public class JanitorTestConfig {

    @Bean
    Janitor janitor(@Value("${test.janitor.url}") URI url,
                    @Value("${test.janitor.schema}") String schema) {
        // Voeg hier jullie authenticatie toe, bijvoorbeeld met defaultHeader(...).
        return new RestJanitor(RestClient.create(), url, schema);
    }
}
```

Heb je meerdere schema's nodig, maak dan per schema een `RestJanitor` met een eigen beannaam.

### 3. Voorbeeldtest
Het voorbeeld gaat uit van tabellen `customer(id, name)` en `orders(id, customer_id, status)`,
waarbij de database de id's genereert.

```java
@SpringBootTest
@Import(JanitorTestConfig.class)
class CancelOrderTest {

    @Autowired
    Janitor janitor;

    Object customerId;

    @BeforeEach
    void createTestData() {
        customerId = janitor.insert("customer", Map.of("name", "Test " + UUID.randomUUID())).get("id");
        janitor.insert("orders", Map.of("customer_id", customerId, "status", "NEW"));
    }

    @AfterEach
    void cleanUp() {
        if (customerId == null) {
            return;
        }
        // Eerst de verwijzende rijen, dan de klant.
        janitor.deleteAll("orders", Filter.where("customer_id", customerId));
        janitor.deleteAll("customer", Filter.where("id", customerId));
    }

    @Test
    void cancelsOrder() {
        // Roep hier de functionaliteit van je applicatie aan die de order annuleert.

        var orders = janitor.find("orders", Filter.where("customer_id", customerId));

        assertThat(orders).singleElement()
                .satisfies(order -> assertThat(order.get("status")).isEqualTo("CANCELLED"));
    }
}
```

### Methodes
| Methode | Gedrag |
|---|---|
| `find(table, filter)` | lijst met rijen, mogelijk leeg |
| `insert(table, values)` | de nieuwe rij, inclusief gegenereerde waarden |
| `update(table, filter, values, expectedRows)` | wijzigt alleen bij precies dit aantal rijen |
| `delete(table, filter, expectedRows)` | verwijdert alleen bij precies dit aantal rijen |
| `deleteAll(table, filter)` | verwijdert wat voldoet, ook als dat niets is; `max-rows` geldt |

### Goed om te weten
- **Filters:** `Filter.where("a", 1).and("b", "x").andIsNull("c")` of `Filter.whereNull("c")`.
- **NULL als waarde:** `Map.of` staat geen `null` toe. Gebruik dan een `HashMap`.
- **Types in resultaten:** datums en UUID's zijn een `String`. Getallen zijn een `Integer`, `Long`,
  `BigInteger` of `BigDecimal`, afhankelijk van de waarde. Vergelijk een id uit een resultaat
  daarom niet zomaar met een `long`.
- **Transacties:** elke aanroep wordt direct gecommit. `@Transactional` op de test draait niets terug,
  dus ruim zelf op. Gebruik unieke testdata, zodat tests elkaar niet raken.
- **Fouten:** een foutstatus geeft een `JanitorException`; `status()` bevat de HTTP-status.

| Status | Waarschijnlijke oorzaak |
|---|---|
| 400 | onbekende kolom, ongeldig filter of een databasefout (constraint, type, rechten) |
| 403 | systeemschema |
| 404 | tabel niet gevonden of geen rechten; controleer ook de URL |
| 409 | ander aantal rijen dan verwacht, of meer dan `max-rows` |

## Aanroepen
De header `X-Schema` is verplicht. De tabelnaam staat in de URL, het filter in de queryparameters.

| Methode | URL | Body | Status bij succes |
|---|---|---|---|
| GET | `/janitor/tables/{table}?id=1` | - | 200 |
| POST | `/janitor/tables/{table}` | `{"name": "Jan"}` | 201 |
| PATCH | `/janitor/tables/{table}?id=1` | `{"name": "Piet"}` | 200 |
| DELETE | `/janitor/tables/{table}?id=1` | - | 200 |

    curl -X PATCH 'http://localhost:8080/janitor/tables/orders?customer_id=123&status=NEW' \
         -H 'X-Schema: app' -H 'X-Expected-Rows: 1' -H 'Content-Type: application/json' \
         -d '{"status": "CANCELLED"}'

- Meerdere parameters worden met AND gecombineerd. Dezelfde kolom twee keer wordt geweigerd.
- Filteren op NULL: `?_isNull=note` (mag herhaald worden). `?note=null` zoekt naar de tekst "null".
- GET, PATCH en DELETE vereisen minimaal een filter.
- URL-encodeer waarden. Een `+` (bijvoorbeeld in `+01:00`) moet `%2B` zijn, anders wordt het een spatie.
- Filterwaarden kunnen in toegangslogs terechtkomen.
- De header `X-Expected-Rows` is optioneel en geldt voor GET, PATCH en DELETE.

Elk succesvol antwoord is een JSON-array met de geraakte of gevonden rijen.

## Toegang
Er is geen lijst met toegestane schema's of tabellen: de databaserechten bepalen wat kan.
Gebruik daarom nooit een superuser of de eigenaar van de database, maar een aparte rol. Voorbeeld:

    GRANT USAGE ON SCHEMA app TO janitor;
    GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA app TO janitor;

Dit geldt voor bestaande tabellen. Let ook op rechten die via `PUBLIC` of andere rollen gelden.
Systeemschema's (`information_schema` en `pg_*`) worden geweigerd.

## Beperkingen
- Filters: alleen gelijkheid en `_isNull`, gecombineerd met AND.
- Een rij per insert; geen batch over meerdere aanroepen.
- Gebruik tabel- en kolomnamen exact zoals PostgreSQL ze opslaat (meestal kleine letters).
- `max-rows` wordt na uitvoering gecontroleerd, daarna volgt een rollback. Triggers en cascades
  worden niet meegeteld.
- Filteren op waarde van een `json`- of `jsonb`-kolom wordt niet ondersteund (`_isNull` wel).
- Arrays in een filter gebruiken de PostgreSQL-notatie, bijvoorbeeld `{x,y}` (URL-geencodeerd).
- Domaintypes met NOT NULL kunnen fouten geven met `jsonb_populate_record`.
