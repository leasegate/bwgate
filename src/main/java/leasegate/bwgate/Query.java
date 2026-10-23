package leasegate.bwgate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/// The vault window's search: words that must all match. A plain word matches the name, username,
/// website, folder or organisation; `d:` (domain), `u:` (username), `f:` (folder), `o:` (organisation),
/// `t:` (type: login, card, identity, note, ssh), `n:` (name) narrow it to one of them; `is:fav`,
/// `has:totp`, `has:uri`, `has:password`, `has:notes` test a flag; `-` in front of any word excludes.
/// `f:none` is the items in no folder, `o:none` the personal vault. Best matches first: a name that
/// starts with the word, then a word of the name, then the rest; favourites before the others.
record Query(List<QueryTerm> terms) {

    static final Map<String, String> KEYS = Map.ofEntries(Map.entry("d", "d"), Map.entry("domain", "d"), Map.entry("url", "d"),
        Map.entry("site", "d"), Map.entry("u", "u"), Map.entry("user", "u"), Map.entry("f", "f"), Map.entry("folder", "f"),
        Map.entry("o", "o"), Map.entry("org", "o"), Map.entry("t", "t"), Map.entry("type", "t"), Map.entry("n", "n"),
        Map.entry("name", "n"), Map.entry("is", "is"), Map.entry("has", "has"));

    static Query parse(String text) {
        var out = new ArrayList<QueryTerm>();
        for (var w : words(text)) {
            var not = w.startsWith("-") && w.length() > 1;
            if (not) w = w.substring(1);
            var colon = w.indexOf(':');
            var key = colon > 0 ? KEYS.get(w.substring(0, colon).toLowerCase(Locale.ROOT)) : null;
            var value = (key == null ? w : w.substring(colon + 1)).toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) out.add(new QueryTerm(key, value, not));
        }
        return new Query(List.copyOf(out));
    }

    /// Splits on spaces, keeping `"two words"` (and `f:"two words"`) together.
    static List<String> words(String text) {
        var out = new ArrayList<String>();
        var cur = new StringBuilder();
        var quoted = false;
        for (var ch : text.toCharArray()) {
            if (ch == '"') quoted = !quoted;
            else if (Character.isWhitespace(ch) && !quoted) { if (!cur.isEmpty()) out.add(cur.toString()); cur.setLength(0); }
            else cur.append(ch);
        }
        if (!cur.isEmpty()) out.add(cur.toString());
        return out;
    }

    List<Entry> apply(List<Entry> all) {
        return all.stream().filter(this::matches)
            .sorted(Comparator.comparingInt((Entry e) -> score(e)).thenComparing(e -> !e.favorite()).thenComparing(e -> e.item().path(), String.CASE_INSENSITIVE_ORDER))
            .toList();
    }

    boolean matches(Entry e) { return terms.stream().allMatch(t -> hit(t, e) != t.not()); }

    static boolean hit(QueryTerm t, Entry e) {
        var v = t.value();
        if (t.key() == null) return fields(e).anyMatch(f -> f.contains(v));
        return switch (t.key()) {
            case "d" -> e.hosts().stream().anyMatch(h -> h.contains(v)) || e.uris().stream().anyMatch(u -> low(u).contains(v));
            case "u" -> low(e.username()).contains(v);
            case "f" -> v.equals("none") ? e.folder() == null : low(e.folder()).contains(v);
            case "o" -> v.equals("none") ? e.org() == null : low(e.org()).contains(v);
            case "t" -> e.item().typeName().startsWith(v) || (v.equals("note") && e.item().type() == 2);
            case "n" -> low(e.name()).contains(v);
            case "is" -> (v.startsWith("fav") && e.favorite()) || (v.equals("reprompt") && e.reprompt());
            case "has" -> switch (v) {
                case "totp", "otp", "2fa" -> e.totp();
                case "uri", "url", "site" -> !e.uris().isEmpty();
                case "password" -> J.str(J.at(e.item().raw(), "login"), "password") != null;
                case "notes", "note" -> J.str(e.item().raw(), "notes") != null;
                default -> false;
            };
            default -> false;
        };
    }

    int score(Entry e) {
        var name = low(e.name());
        var s = 0;
        for (var t : terms) {
            if (t.not() || (t.key() != null && !t.key().equals("n") && !t.key().equals("d"))) continue;
            var v = t.value();
            s += name.startsWith(v) ? 0 : (" " + name).contains(" " + v) ? 1 : name.contains(v) ? 2
                : e.hosts().stream().anyMatch(h -> h.startsWith(v)) ? 3 : 5;
        }
        return s;
    }

    static Stream<String> fields(Entry e) {
        return Stream.concat(Stream.of(low(e.name()), low(e.username()), low(e.folder()), low(e.org())), e.hosts().stream());
    }

    static String low(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT); }

    /// The search text with `key:` set to `value` (replacing any `key:` already there), or removed
    /// when `value` is null: what clicking a filter on the left does.
    static String with(String text, String key, String value) {
        var kept = new ArrayList<String>();
        for (var w : words(text)) {
            var bare = w.startsWith("-") ? w.substring(1) : w;
            var colon = bare.indexOf(':');
            var k = colon > 0 ? KEYS.get(bare.substring(0, colon).toLowerCase(Locale.ROOT)) : null;
            if (!key.equals(k)) kept.add(w.contains(" ") ? "\"" + w + "\"" : w);
        }
        if (value != null) kept.add(key + ":" + (value.contains(" ") ? "\"" + value + "\"" : value));
        return String.join(" ", kept) + (kept.isEmpty() ? "" : " ");
    }
}
