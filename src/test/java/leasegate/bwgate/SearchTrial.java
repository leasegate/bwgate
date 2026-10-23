package leasegate.bwgate;

import java.util.List;

/// The vault window's search, its authenticator codes and its site names, with no server and no
/// window: a few made-up items, the query language over them, and RFC 6238's own test vectors.
/// java -cp <classes> leasegate.bwgate.SearchTrial
public class SearchTrial {

    static int failed;

    public static void main(String[] args) {
        check("host of a full URL", Entry.host("https://www.GitHub.com:443/login?x=1").equals("github.com"));
        check("host of a bare name", Entry.host("example.org/path").equals("example.org"));
        check("host with user info", Entry.host("ftp://me@files.example.net:21").equals("files.example.net"));

        var key = "12345678901234567890".getBytes();
        check("RFC 6238 SHA1 at 59", new Totp(key, 8, 30, "HmacSHA1", false).code(59).equals("94287082"));
        check("RFC 6238 SHA1 at 1111111109", new Totp(key, 8, 30, "HmacSHA1", false).code(1111111109L).equals("07081804"));
        check("RFC 6238 SHA256 at 59", new Totp("12345678901234567890123456789012".getBytes(), 8, 30, "HmacSHA256", false).code(59).equals("46119246"));
        var uri = Totp.parse("otpauth://totp/Ex:me?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&digits=8&issuer=Ex");
        check("otpauth URI: secret and digits", uri.digits() == 8 && uri.code(59).equals("94287082"));
        check("a bare base32 secret, six digits", Totp.parse("GEZD GNBV GY3T QOJQ GEZD GNBV GY3T QOJQ").code(59).equals("287082"));
        check("steam: five characters", Totp.parse("steam://GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ").code(59).length() == 5);
        check("seconds left", Totp.parse("GEZDGNBVGY3TQOJQ").secondsLeft(59) == 1);

        var all = FakeVault.entries();
        check("free word matches name", names("git", all).getFirst().equals("GitHub"));
        check("name that starts with the word comes first", names("bank", all).getFirst().equals("Bank of Example"));
        check("free word matches a username", names("ops-bot", all).contains("Deploy server"));
        check("d: matches the site", names("d:gitlab", all).equals(List.of("GitLab")));
        check("u: matches the username", names("u:alice", all).containsAll(List.of("GitHub", "Mail")));
        check("f: matches the folder", names("f:work", all).stream().allMatch(n -> List.of("GitHub", "GitLab", "Deploy server", "Jira", "Build key").contains(n)));
        check("f:none is the items in no folder", names("f:none", all).contains("Old forum"));
        check("o: matches the organisation", names("o:team", all).equals(List.of("Shared wifi")));
        check("o:none is my own vault", !names("o:none", all).contains("Shared wifi"));
        check("t:card", names("t:card", all).equals(List.of("Visa card")));
        check("t:note", names("t:note", all).equals(List.of("Recovery codes")));
        check("is:fav", names("is:fav", all).containsAll(List.of("GitHub", "Mail")) && names("is:fav", all).size() == 2);
        check("has:totp", names("has:totp", all).equals(List.of("GitHub")));
        check("two words must both match", names("f:work u:alice", all).equals(List.of("GitHub", "GitLab")));
        check("- excludes", !names("f:work -git", all).contains("GitHub") && !names("f:work -git", all).contains("GitLab"));
        check("quoted folder", names("f:\"home stuff\"", all).contains("Mail"));
        check("empty search lists everything, favourites first", names("", all).subList(0, 2).containsAll(List.of("GitHub", "Mail")));
        check("with: sets a filter", Query.with("git ", "f", "Work").equals("git f:Work "));
        check("with: replaces the same key", Query.with("git f:Home", "f", "Work").equals("git f:Work "));
        check("with: quotes a space", Query.with("", "f", "home stuff").equals("f:\"home stuff\" "));
        check("with null: removes it", Query.with("git f:Work", "f", null).equals("git "));

        System.out.println(failed == 0 ? "ALL CHECKS PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    static List<String> names(String q, List<Entry> all) { return Query.parse(q).apply(all).stream().map(Entry::name).toList(); }

    static void check(String label, boolean ok) {
        if (!ok) failed++;
        System.out.println((ok ? "ok - " : "FAILED - ") + label);
    }
}
