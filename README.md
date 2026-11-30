# Generieke janitor (Spring Boot 4, PostgreSQL)

## Starten
Vereist: Java 21, Maven en een PostgreSQL-database.

1. Geef de databasegebruiker rechten op de schema's en tabellen die de janitor mag gebruiken.
2. Zet de databasegegevens en start met het profiel `janitor`:

       export DB_URL=jdbc:postgresql://localhost:5432/mijndb
       export DB_USERNAME=janitor
       export DB_PASSWORD=...
       mvn spring-boot:run -Dspring-boot.run.profiles=janitor

   Of bouw een jar:

       mvn package
       java -jar target/generic-janitor-0.1.0-SNAPSHOT.jar --spring.profiles.active=janitor

Zonder het profiel `janitor` start de applicatie wel, maar zonder janitor-endpoints.
Activeer het alleen op testomgevingen.

Authenticatie zit niet in dit project. Voeg die toe voordat anderen de applicatie kunnen bereiken.
Geef de databasegebruiker alleen de benodigde rechten.

## Aanroepen
De header `X-Schema` is verplicht. De tabelnaam staat in de URL.

    curl -X PATCH http://localhost:8080/janitor/tables/customer \
         -H 'X-Schema: app' -H 'Content-Type: application/json' \
         -d '{"filter": {"id": 1}, "values": {"name": "Piet"}, "expectedRows": 1}'

    POST  /janitor/tables/{table}         {"values": {"name": "Jan"}}
    POST  /janitor/tables/{table}/search  {"filter": {"id": 1}}
    PATCH /janitor/tables/{table}         {"filter": {"id": 1}, "values": {"name": "Piet"}}
    POST  /janitor/tables/{table}/delete  {"filter": {"id": 1}}

Elk antwoord is een JSON-array met de geraakte of gevonden rijen. `expectedRows` is optioneel.

## Toegang
Er is geen lijst met toegestane schema's of tabellen: de databaserechten bepalen wat kan.
Gebruik daarom nooit een superuser of de eigenaar van de database, maar een aparte rol. Voorbeeld:

    GRANT USAGE ON SCHEMA app TO janitor;
    GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA app TO janitor;

Dit geldt voor bestaande tabellen. Let ook op rechten die via `PUBLIC` of andere rollen gelden.
Systeemschema's (`information_schema` en `pg_*`) worden geweigerd.

## Beperkingen
- Filters: alleen gelijkheid en `null`, gecombineerd met AND.
- Een rij per insert; geen batch over meerdere aanroepen.
- Gebruik tabel- en kolomnamen exact zoals PostgreSQL ze opslaat (meestal kleine letters).
- `max-rows` wordt na uitvoering gecontroleerd, daarna volgt een rollback. Triggers en cascades
  worden niet meegeteld.
- Filteren op een `json`-kolom werkt niet (`jsonb` wel).
- Domaintypes met NOT NULL kunnen fouten geven met `jsonb_populate_record`.
