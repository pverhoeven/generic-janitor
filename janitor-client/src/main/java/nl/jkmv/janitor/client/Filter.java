package nl.jkmv.janitor.client;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.temporal.Temporal;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.UUID;

/**
 * Filter met voorwaarden die met AND gecombineerd worden. Onveranderlijk.
 *
 * <pre>Filter.where("customer_id", 123).and("status", "NEW").andIsNull("note")</pre>
 */
public final class Filter {

    private final Map<String, String> equalTo;
    private final Set<String> isNull;

    private Filter(Map<String, String> equalTo, Set<String> isNull) {
        this.equalTo = equalTo;
        this.isNull = isNull;
    }

    public static Filter where(String column, Object value) {
        return empty().and(column, value);
    }

    public static Filter whereNull(String column) {
        return empty().andIsNull(column);
    }

    public Filter and(String column, Object value) {
        requireUnused(column);
        var copy = new LinkedHashMap<>(equalTo);
        copy.put(column, asText(column, value));
        return new Filter(copy, isNull);
    }

    public Filter andIsNull(String column) {
        requireUnused(column);
        var copy = new LinkedHashSet<>(isNull);
        copy.add(column);
        return new Filter(equalTo, copy);
    }

    String toQueryString() {
        var query = new StringJoiner("&");
        equalTo.forEach((column, value) -> query.add(encode(column) + "=" + encode(value)));
        isNull.forEach(column -> query.add("_isNull=" + encode(column)));
        return query.toString();
    }

    @Override
    public String toString() {
        return toQueryString();
    }

    private static Filter empty() {
        return new Filter(new LinkedHashMap<>(), new LinkedHashSet<>());
    }

    private void requireUnused(String column) {
        Objects.requireNonNull(column, "column");
        if (column.equals("_isNull")) {
            throw new IllegalArgumentException("_isNull is een gereserveerde naam");
        }
        if (equalTo.containsKey(column) || isNull.contains(column)) {
            throw new IllegalArgumentException("Kolom staat al in het filter: " + column);
        }
    }

    private static String asText(String column, Object value) {
        return switch (value) {
            case null -> throw new IllegalArgumentException("Gebruik andIsNull voor kolom " + column);
            case String s -> s;
            case Enum<?> e -> e.name();
            case BigDecimal d -> d.toPlainString();
            case Number n -> n.toString();
            case Boolean b -> b.toString();
            case UUID u -> u.toString();
            case Temporal t -> t.toString();
            default -> throw new IllegalArgumentException(
                    "Niet ondersteund type voor kolom " + column + ": " + value.getClass().getName());
        };
    }

    static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
