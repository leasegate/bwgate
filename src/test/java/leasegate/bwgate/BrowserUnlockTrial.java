package leasegate.bwgate;

/// Drives one profile's Bitwarden through cdpg end to end, with credentials from the environment so the
/// vault (which lives in the running tray) is not needed. Run through bwgate exec so the password
/// never reaches a command line:
///   bwgate exec --env EM=bwp:username --env PW=bwp:password -- \
///     mvn -q exec:java -Dexec.mainClass=leasegate.bwgate.BrowserUnlockTrial -Dexec.classpathScope=test
/// The profile name is the first argument. It reads the state, and if locked/logged out it unlocks, then prints the outcome.
public class BrowserUnlockTrial {

    public static void main(String[] args) {
        if (args.length == 0) { System.out.println("usage: BrowserUnlockTrial <profile name>"); return; }
        var profile = args[0];
        var cdpg = new Cdpg(profile);
        var sw = cdpg.serviceWorker();
        System.out.println("profile=" + profile + " worker=" + sw);
        if (sw == null) { System.out.println("Bitwarden not loaded in " + profile); return; }
        var state = cdpg.eval(sw, BrowserJs.STATE, true, false);
        System.out.println("state=" + state);
        if (state.equals("unlocked")) { System.out.println("already unlocked — nothing to do"); return; }
        var pw = System.getenv("PW");
        var em = System.getenv("EM");
        if (pw == null) { System.out.println("set PW (and EM for login) in the environment"); return; }
        var drive = new BrowserDrive(cdpg);
        var r = switch (state) {
            case "locked" -> drive.unlock(pw);
            case "loggedout" -> drive.login(em, pw);
            default -> "unexpected state: " + state;
        };
        System.out.println("result=" + r);
    }
}
