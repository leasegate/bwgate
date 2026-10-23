package leasegate.bwgate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static leasegate.bwgate.J.*;

/// One item as the vault window lists and searches it: what the gate already decrypts (name,
/// folder) plus the username and the websites, and flags read off the cipher without decrypting
/// anything (favourite, has an authenticator key, asks for the master password again). Never a
/// password: those are decrypted only for the item on show. Built when the window opens, dropped
/// when it closes or the vault locks.
record Entry(Item item, String username, List<String> uris, List<String> hosts, String org, boolean favorite, boolean totp, boolean reprompt) {

    static List<Entry> of(BwVault vault) {
        var out = new ArrayList<Entry>();
        for (var i : vault.items()) {
            var login = at(i.raw(), "login");
            String user = null;
            var uris = new ArrayList<String>();
            try {
                user = Reveal.dec(str(login, "username"), i);
                at(login, "uris").forEach(u -> { var v = Reveal.dec(str(u, "uri"), i); if (v != null && !v.isBlank()) uris.add(v); });
            } catch (RuntimeException ignored) {}
            out.add(new Entry(i, user, List.copyOf(uris), uris.stream().map(Entry::host).filter(h -> !h.isEmpty()).distinct().toList(),
                vault.orgName(i), at(i.raw(), "favorite").asBoolean(false), str(login, "totp") != null, at(i.raw(), "reprompt").asInt(0) == 1));
        }
        return List.copyOf(out);
    }

    /// `https://www.github.com:443/login` -> `github.com`; a bare `github.com/x` too.
    static String host(String uri) {
        var s = uri.trim().toLowerCase(Locale.ROOT);
        var scheme = s.indexOf("://");
        if (scheme >= 0) s = s.substring(scheme + 3);
        s = s.split("[/?#]", 2)[0];
        s = s.substring(s.lastIndexOf('@') + 1).split(":", 2)[0];
        return s.startsWith("www.") ? s.substring(4) : s;
    }

    String name() { return item.name(); }

    String folder() { return item.folder(); }

    /// The line under the name: the username and the first website, as far as the item has them.
    String subtitle() {
        var parts = new ArrayList<String>();
        if (username != null && !username.isBlank()) parts.add(username);
        if (!hosts.isEmpty()) parts.add(hosts.getFirst());
        if (parts.isEmpty()) parts.add(item.typeName());
        return String.join("  ·  ", parts);
    }
}
