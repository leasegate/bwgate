package leasegate.bwgate;

/// Drives one profile's Bitwarden popup through cdpg: open it, wait for it to render, then type the
/// master password into the lock screen, or run the full login. The popup is opened in its own
/// window (a background tab renders black) and closed afterwards. Returns a short outcome.
final class BrowserDrive {

    final Cdpg cdpg;
    BrowserDrive(Cdpg cdpg) { this.cdpg = cdpg; }

    String unlock(String password) {
        var tab = cdpg.openPopup();
        try {
            cdpg.activate(tab);
            if (!waitVisible(tab, true)) return "unlock screen did not render";
            fill(tab, BrowserJs.FILL_PW, password);
            click(tab, "Unlock");
            return settled(tab);
        } finally { safeClose(tab); }
    }

    String login(String email, String password) {
        var tab = cdpg.openPopup();
        try {
            cdpg.activate(tab);
            if (!waitVisible(tab, false) && !waitVisible(tab, true)) return "login screen did not render";
            if (emailVisible(tab)) {
                fill(tab, BrowserJs.FILL_EMAIL, email);
                click(tab, "Continue");
                if (!waitVisible(tab, true)) return "password step did not appear (2FA or a different flow?)";
            }
            fill(tab, BrowserJs.FILL_PW, password);
            click(tab, "Log in");
            return settled(tab);
        } finally { safeClose(tab); }
    }

    void fill(String tab, String template, String value) {
        var r = cdpg.eval(tab, template.replace("__VALUE__", Cdpg.jsStr(value)), false, false);
        if (!r.equals("ok")) throw new IllegalStateException("fill: " + r);
    }

    void click(String tab, String label) {
        var r = cdpg.eval(tab, BrowserJs.CLICK.replace("__VALUE__", Cdpg.jsStr(label)), false, true);
        if (!r.equals("ok")) throw new IllegalStateException("button " + label + ": " + r);
    }

    /// Polls until the page is loaded and the password (or email) field is visible; up to ~12s.
    boolean waitVisible(String tab, boolean password) {
        for (var i = 0; i < 24; i++) {
            var p = ready(tab);
            if (p.length >= 4 && p[0].equals("complete") && p[password ? 2 : 3].equals("1")) return true;
            sleep(500);
        }
        return false;
    }

    boolean emailVisible(String tab) { var p = ready(tab); return p.length >= 4 && p[3].equals("1"); }

    /// After submit: success once the route reaches the vault; names 2FA when the route shows it.
    String settled(String tab) {
        for (var i = 0; i < 24; i++) {
            var hash = ready(tab)[1].toLowerCase();
            if (hash.startsWith("#/tabs")) return "unlocked";
            if (hash.contains("2fa") || hash.contains("two-factor")) return "needs a second factor — do this one by hand";
            sleep(500);
        }
        return "did not reach the vault (wrong password, or a second factor is set)";
    }

    String[] ready(String tab) {
        try { return cdpg.eval(tab, BrowserJs.READY, false, false).split("\\|", -1); }
        catch (RuntimeException e) { return new String[]{"", "", "0", "0"}; }
    }

    void safeClose(String tab) { try { cdpg.closeTarget(tab); } catch (RuntimeException ignored) {} }

    static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
}
