# bwgate

**A Bitwarden or Vaultwarden vault that no program can open by itself, and a human who sees every request.**

The official Bitwarden CLI unlocks to a session key (`BW_SESSION`) that opens the whole vault, and that key ends up in an environment variable, a shell history, an agent's transcript. Any program running as you can then read every password you have.

bwgate is a [leasegate](https://github.com/leasegate/leasegate) gate in front of your vault:

- It is its own client, in plain Java (no `bw` executable, no child process). The tray logs in with your master password and holds the decrypted vault key in its own memory. Nothing is written to disk.
- A program asks the tray for one thing: the names in a folder, one item's secrets, a change to one item, or moving one item to the trash. The leasegate approval window shows which process is asking, its whole chain up to the agent or terminal that started it, and exactly what it wants. You choose how far up the chain the approval reaches and for how long.
- Approvals are scoped by tier (`list`, `read`, `write`, `trash`), by folder and by item. Reaching the whole vault, or trashing anything, needs the master password typed again.
- Items are never deleted outright, only moved to the trash, so the trash is your undo.
- The vault locks itself the way Bitwarden's apps do (see Vault timeout below).

## Setup

1. Start `bwgate.exe`. On a fresh machine it first asks which server (your Vaultwarden, or Bitwarden's cloud: F3 US, F4 EU) and which email, checks them with the server, and saves them to `~/leasegate/bwgate/settings.toml`. "Account and settings…" in the tray changes them later.
2. Log in with your master password, plus the code if your account has a second factor.

## The vault window

Press **Win+'** anywhere (or "Search the vault…" in the tray). If the vault is locked, the unlock window comes first. Type to search, move with the arrows, and press Enter to copy the password and close the window. F3 copies the username, F4 the password, F5 the authenticator code, F6 opens the site. Hold F9 to see secrets. F7 syncs, F8 locks, and Esc clears the search, then closes. A click on any row copies its value. Copies are kept out of Windows' clipboard history and cloud clipboard, and are cleared after 30 s.

A plain word matches the name, username, site, folder or organisation. Narrow the search with `d:` (domain), `u:` (username), `f:` (folder), `o:` (organisation), `t:` (`login`, `card`, `identity`, `note`, `ssh`) and `n:` (name). `is:fav`, `has:totp`, `has:uri`, `has:password` and `has:notes` test a flag. `f:none` finds items in no folder, `o:none` your own vault, `-word` excludes, and `"two words"` keeps a phrase together. The column on the left writes these filters for you.

Items set to "master password re-prompt" ask for it again before their secrets show. The window holds what it decrypted only while it is open. It is rebuilt each time it opens, and a lock closes it. The key is `hotkey` in the settings.

## Use

```
bwgate list [folder]                      item names, no secrets
bwgate get <item> [field] [--show]        an item; secrets stay hidden unless --show
bwgate clip <item> [field]                a value on the clipboard for 30 s (default: password)
bwgate exec --env TOKEN=<item>[:field] -- <command> [args]
bwgate create <folder|-> <name> [name=value ...] [--file name=<path>] [--generate[=N]] [--collection <org/collection>]
bwgate collections                        the organisations' collections (names only)
bwgate edit <item> name=value ...
bwgate trash <item>
bwgate generate [N]
```

Items in a shared organisation are read and edited like your own; `bwgate status` shows how many come from each organisation and anything a sync could not open. `--collection` creates a new item in an organisation's collection instead of your personal vault.

`<item>` is an id, `folder/name`, or a name. A name that matches more than one item is refused with their ids, never guessed. Values are `username`, `password`, `totp`, `uri`, `notes`, `name`, or a custom field's name. `name=-` reads that value from stdin, so no secret has to sit on a command line.

Secrets go only where you send them: into one command's environment (`exec`), onto the clipboard for a while (`clip`), or to stdout with `--show`. Whatever reaches stdout also reaches every log and transcript that captures it.

## Vault timeout

Bitwarden's apps lock after a period without use and, optionally, when the computer locks; the action is Lock (the default) or Log out. bwgate does the same, set in `settings.toml`:

```toml
lockAfterMinutes = 15        # lock after this long with no request; 0 = never (not advised)
lockOnSystemLock = true      # lock the moment Windows locks
timeoutAction    = "lock"    # or "logout"
```

- **lock**: the vault key, the private key and every decrypted name are wiped from memory and every approval is revoked. The encrypted vault key and the session stay, so unlocking takes the master password alone, with no second factor.
- **logout**: the session goes as well, so the next unlock is a full login.

A request that arrives while bwgate is locked brings up the unlock window and waits for it. The tray menu has **Lock now**. Quitting the tray always forgets everything.

## Building

JDK 25, Maven, [leasegate](https://github.com/leasegate/leasegate) installed first. `mvn package`, or `mvn -Djrexe -Djr.installDir=<folder on PATH> package` for the exe. Windows only for now. Bitwarden's KDF must be PBKDF2 (the default); Argon2id is not supported yet.

`VaultTrial` (under `src/test/java`) runs create, read, edit and trash end to end against a throwaway account named in `~/leasegate/bwgate/trial-account.json`.

Bitwarden is a trademark of Bitwarden Inc. bwgate is an independent project, not affiliated with or endorsed by Bitwarden.

## License

Apache License 2.0.
