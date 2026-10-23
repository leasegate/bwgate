package leasegate.bwgate;

import java.time.Instant;

/// The vault timeout after an unlock: the vault was last used an hour ago and locked; it is opened
/// again, and the next polls must leave it open (they used to lock it at once, since the idle clock
/// still said an hour). Then an hour of idle again must lock it. No server; takes about 10 s.
/// java -cp <classes> leasegate.bwgate.LockerTrial
public class LockerTrial {

    static int failed;

    public static void main(String[] args) throws Exception {
        var vault = FakeVault.vault();
        var account = vault.account;
        var key = account.userKey;
        var original = vault.items;
        var copy = key.bytes().clone();
        var folderNames = vault.folders;
        var settings = new Settings();
        settings.setLockOnSystemLock(false);
        account.userKey = null;
        var locker = new Locker(settings, account, vault, () -> {}, () -> false);
        locker.lastUse = Instant.now().minusSeconds(3600);
        locker.start();
        Thread.sleep(Locker.POLL.toMillis() + 500);
        account.userKey = key;
        Thread.sleep(Locker.POLL.toMillis() * 2 + 500);
        check("opened after an hour idle, it stays open", account.open());
        locker.lastUse = Instant.now().minusSeconds(3600);
        Thread.sleep(Locker.POLL.toMillis() + 500);
        check("an hour idle while open locks it", !account.open());
        var fresh = SymKey.of(copy);
        account.userKey = fresh;
        var body = J.M.createObjectNode();
        body.putObject("profile").putArray("organizations");
        var folders = body.putArray("folders");
        folderNames.forEach((id, name) -> folders.addObject().put("id", id).put("name", EncString.encrypt(name, fresh)));
        var ciphers = body.putArray("ciphers");
        original.stream().filter(i -> i.orgId() == null).forEach(i -> ciphers.add(i.raw()));
        var personal = ciphers.size();
        vault.encrypted = body;
        vault.forget();
        check("a lock forgets the items", vault.items().isEmpty());

        check("reload decrypts the kept answer with no server", vault.reload() && vault.items().size() == personal);
        check("...with names and folders", vault.items().stream().anyMatch(i -> i.name().equals("GitHub") && "Work".equals(i.folder())));
        check("...and still counts as stale, so the next use asks the server", vault.syncedAt.equals(Instant.EPOCH));
        vault.forgetAll();
        check("a log-out drops the kept answer too", !vault.reload());
        System.out.println(failed == 0 ? "ALL CHECKS PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    static void check(String label, boolean ok) {
        if (!ok) failed++;
        System.out.println((ok ? "ok - " : "FAILED - ") + label);
    }
}
