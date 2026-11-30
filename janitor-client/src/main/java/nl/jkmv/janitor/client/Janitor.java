package nl.jkmv.janitor.client;

import java.util.List;
import java.util.Map;

/**
 * Toegang tot de tabellen van een databaseschema via de generieke janitor.
 * Elke aanroep is een eigen transactie. Fouten van de janitor geven een {@link JanitorException}.
 * Een rij is een map van kolomnaam naar waarde; datums en UUID's komen terug als String.
 */
public interface Janitor {

    /** Zoekt rijen. Geeft een lege lijst als niets voldoet. */
    List<Map<String, Object>> find(String table, Filter filter);

    /** Voegt een rij in en geeft die terug, inclusief gegenereerde waarden zoals een id. */
    Map<String, Object> insert(String table, Map<String, ?> values);

    /** Wijzigt rijen. Bij een ander aantal dan expectedRows wordt niets gewijzigd. */
    List<Map<String, Object>> update(String table, Filter filter, Map<String, ?> values, int expectedRows);

    /** Verwijdert rijen. Bij een ander aantal dan expectedRows wordt niets verwijderd. */
    List<Map<String, Object>> delete(String table, Filter filter, int expectedRows);

    /** Verwijdert alle rijen die voldoen (ook geen), bijvoorbeeld om testdata op te ruimen. */
    List<Map<String, Object>> deleteAll(String table, Filter filter);
}
