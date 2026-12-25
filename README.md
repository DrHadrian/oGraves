# oGraves

Graves for a vanilla-feeling Paper server: when a player dies, their items and experience go into a tombstone where they fell, instead of scattering on the ground.

The tombstone is a carved, mossy headstone with the player's name on it and their own head on top (or, if you prefer, a simple wall post or slab). Right-click it to get everything back into the slots it came from, or sneak + right-click to pick single items. Owners can share a grave with friends; after a while it expires and the items are kept safe for the staff.

**Contents:** [Overview](#overview) · [Installation](#installation) · [How it works](#how-it-works) · [Commands](#commands) · [Permissions](#permissions) · [Configuration](#configuration) · [Storage](#storage) · [Logging](#logging) · [Messages & languages](#messages--languages) · [Status & troubleshooting](#status--troubleshooting) · [Upgrading](#upgrading) · [For developers](#for-developers)

## Overview

- **A tombstone where you died**: a carved headstone with your name and your head on top (or a stone brick wall or slab), and a floating text with your name and the time left. No resource pack needed.
- **Everything back in its place**: one right-click puts every item back into the slot it came from, armor and off hand included, and gives back your experience. What doesn't fit stays in the grave.
- **Pick single items**: sneak + right-click opens a chest menu with the grave's items.
- **Share a grave**: `/grave trust` lets a friend loot one of your graves (with a player picker dialog).
- **Safe**: graves can't be broken, blown up, pushed, flooded or burnt. Only the owner and trusted players can loot them. The items are stored in the database the moment you die.
- **The world stays intact**: the blocks a tombstone replaces are remembered and put back when the grave goes away. Containers, shops, other graves, beds, doors and blocks like bedrock or portals are never replaced.
- **Expiry**: a grave lasts 3 hours (configurable). The owner is warned shortly before; afterwards the tombstone disappears and the items are kept for the staff.
- **Notifications**: when someone takes items from your grave, when it is about to expire, when it expired and when staff gave the items back. They wait for owners who are offline.
- **Staff tools**: inspect, lists (per player, nearby, expired), teleport, open any grave, restore items to a player, extend, remove, purge, clean up, a loot log of who took what from whose grave, and a grave history per player that also keeps emptied, restored and removed graves with what they held at death (restorable).
- **Logging**: every grave action is logged with who did it: in CoreProtect (optional; rollbacks then know the tombstones), in a daily log file, and in the grave history. Each can be turned off; old entries can be deleted after a number of days.
- **Three storage types**: YAML, SQLite (default) or MySQL/MariaDB, with a verified migration between any two of them.
- **Languages**: English and German bundled; every message can be edited and more languages added.
- **Diagnostics**: startup checks and `/grave status`.

## Installation

**Requirements**
- Paper or Folia **26.3** (the same jar runs on both; tested on Paper 26.3, not yet on a real Folia server; other versions show a warning in `/grave status`)
- Java **25**
- No other plugins needed. A permission plugin such as LuckPerms is strongly recommended, because every permission defaults to `false`.
- Optional: **CoreProtect** 24.0 or newer (API 12+) to log graves there (see [Logging](#logging)).
- Internet access on the first start: Paper downloads the connection pool HikariCP 7.0.2 from Maven Central (listed in `plugin.yml` `libraries`). On a server without internet access, see [Storage](#storage).

**Steps**
1. Put `oGraves-1.3.0.jar` into `plugins/`.
2. Start the server. oGraves creates `plugins/oGraves/config.yml`, `plugins/oGraves/lang/en.yml`, `lang/de.yml` and the SQLite database `graves.db`.
3. Grant permissions (see [Permissions](#permissions)). **Being OP is not enough.** Players only get graves with `ograves.command.loot`; without it their items drop like in vanilla.
4. Check `/grave status` (or the `Startup checks: …` line in the console).

On every start the console shows `oGraves 1.3.0 enabled.` and a one-line summary of the startup checks, plus one line per problem.

## How it works

### Dying

When a player with `ograves.command.loot` dies, everything that would drop goes into a grave instead: their items (with the slot each one was in) and the experience vanilla would drop (7 per level, at most 100). Items with Curse of Vanishing are destroyed as in vanilla; items other plugins add to the drops go into the grave too.

The tombstone appears exactly where the player died. There are three styles (`tombstone.style`):

- **`headstone`** (default): a mossy stone on a plinth with a rounded top and the head resting on it. The owner's name is engraved on the front; names longer than 10 characters would be too small to read, so those stones say *RIP* (lang key `ograves.tombstone.engraving`). The stone is made of display entities around an invisible barrier block, so it is solid and clickable like a real block, and it turns with the head.
- **`wall`**: a wall post with the head on top.
- **`slab`**: an upper slab with the head resting flush on it.

Each grave keeps the style it was created with, so changing the setting only affects new graves. The head shows the player's skin and faces the way they were looking. A floating text above it shows the owner's name and the time left.

The player gets a message on the death screen: `Graves » Your items are in a grave at 120, 64, -30 in Overworld. It lasts 3h.`

**No grave** is made (and everything drops like in vanilla) when:
- the `keepInventory` game rule is on, or another plugin keeps the inventory,
- nothing would drop, or only experience would (it drops as orbs),
- the player fell into the void (the items are lost, as in vanilla),
- the player doesn't have `ograves.command.loot`,
- the storage is unavailable (the player is told).

**Where exactly?** The tombstone takes the block at the player's feet and the one above. Those blocks are remembered and put back when the grave goes away (water, lava, grass, stone, … all come back). It never replaces blocks with extra data (chests, barrels, shops, other graves, signs, spawners, beds, banners, heads), doors, two-block plants, extended pistons, bedrock, barriers, portals or reinforced deepslate. If the death spot can't be used, the nearest free spot within `tombstone.search-radius` blocks is used (same height preferred, then going up). If there is none, the items drop like in vanilla and the player is told.

### Getting the items back

- **Right-click** the tombstone (head or base): every item goes back into the slot it came from, armor and off hand included, as long as that slot is free. Everything else goes onto matching stacks and into free slots. The experience comes back too. What doesn't fit stays in the grave; right-click again after making room.
- **Sneak + right-click**: a chest menu shows the grave's items (paged). Click an item to take it. The experience comes with the first item taken.
- A grave that is empty disappears and the original blocks come back, with a small puff of soul particles.
- Staff with `ograves.admin.open` can take items through `/grave open` from anywhere, and `/grave restore` gives a grave to a player anywhere. On Folia, when that player is in another region, the items leave the grave first and arrive a tick later; if the player logs off before that, they go back into the grave and the staff member is told.
- Everyone else who clicks it reads `This is Steve's grave.`

### Sharing a grave

- `/grave trust` opens a dialog to pick an online player for the grave you are looking at (or, if you don't look at one, your newest grave).
- `/grave trust <player>` does the same without the dialog; `/grave trust <player> <grave>` picks the grave by its id (tab completion shows your graves).
- `/grave untrust <player>` takes it back on all your graves; `/grave untrust <player> <grave>` on one.
- Trusted players loot like the owner, except that armor is not put on them. The owner is told what they took. Trusted players need `ograves.command.loot` too.

### Expiry

- A grave lasts `expiry.minutes` (default 180, 3 hours) of **real time**, also while the server or the owner is offline.
- `expiry.warning-minutes` (default 15) before, the owner is warned (when they are online, or when they join while the grave is about to expire).
- When the time is up, the tombstone disappears and the original blocks come back. The grave is now **expired**: its items are kept for the staff (`/grave list expired`, `/grave restore`). Expired graves can't be looted by players. The owner is told.

### Protection

Tombstones can't be broken by anyone (staff use `/grave remove`), and they are safe from explosions, pistons, flowing water and lava, fire, mobs (withers, endermen, …), falling blocks and growing trees. Right-clicking a tombstone never places blocks or empties buckets. The head carries a hidden `ograves:grave` tag, so tombstones stay protected even while the storage is unavailable.

## Commands

The root command is `/grave` (no alias). `/grave` without arguments is the same as `/grave help`, which lists only the commands you may use; each line can be clicked to insert the command. Brigadier shows syntax errors and suggestions as you type.

- **`[grave]` / `<grave>`**: a grave id or its first 4 or more characters; tab completion suggests short ids. Where `[grave]` is optional, the grave you look at (at most 8 blocks away) is used.
- **`<player>`**: online players, players the server knows, and grave owners (also offline).
- **Lists** are paged; ids in staff lists are clickable (teleport or details, depending on your permissions).
- **Destructive commands** (`remove`, `purge`, `cleanup`) ask for confirmation in a dialog. From the console, repeat the command with `confirm` at the end.
- The console may run every command except the ones that need a player in the world (`trust`, `untrust`, `tp`, `open`, `list near`, and the target-the-grave-you-look-at forms).

### Players

| Command | What it does | Permission |
|---|---|---|
| `/grave` · `/grave help` | Lists the commands you can use | `ograves.command.help` |
| `/grave info` | What the plugin does, version and authors | `ograves.command.info` |
| `/grave list [page]` | Your graves: location, items, time left, who they are shared with | `ograves.command.list` |
| `/grave trust [player] [grave]` | Lets a player loot your grave (without a player: a picker dialog) | `ograves.command.trust` |
| `/grave untrust <player> [grave]` | Takes that back (without a grave: on all your graves) | `ograves.command.trust` |
| right-click a tombstone | Gets your items back | `ograves.command.loot` |
| sneak + right-click a tombstone | Opens the item menu | `ograves.command.loot` |

### Staff

| Command | What it does | Permission |
|---|---|---|
| `/grave inspect [grave]` | Owner (+ UUID), location, created, time left or expired, contents (hover lists the items), xp, trusted players | `ograves.admin.inspect` |
| `/grave list player <player> [page]` | All graves of a player, active and expired | `ograves.admin.list` |
| `/grave list near [radius]` | Graves around you, nearest first (default 32, max 256 blocks) | `ograves.admin.list` |
| `/grave list expired [page]` | Expired graves, newest first | `ograves.admin.list` |
| `/grave tp <grave>` | Teleports you next to a tombstone | `ograves.admin.tp` |
| `/grave open [grave]` | Opens the item menu of any grave, expired ones too; take what you need | `ograves.admin.open` |
| `/grave restore <grave> [player]` | Gives all items and xp to the owner (or to `[player]`) and removes the grave. What doesn't fit drops at the player's feet. For a finished grave from `/grave history` (its full id), the items it held at death are given **again**, after a confirmation (console: add `confirm`) | `ograves.admin.restore` |
| `/grave extend <grave> <minutes>` | Gives an active grave more time (1–10080 minutes) | `ograves.admin.extend` |
| `/grave remove [grave]` | Removes a grave **and its items** from the world; the original blocks come back. With the grave history on it stays in `/grave history` and can be restored from there | `ograves.admin.remove` |
| `/grave purge <player>` | Removes all open and expired graves of a player with their items (like `remove`) | `ograves.admin.purge` |
| `/grave cleanup` | Removes graves in worlds that no longer exist (like `remove`) | `ograves.admin.purge` |
| `/grave log <player> [page]` | Who took what from whose grave: entries where the player is the owner or the one who took items. Hover over a count to see the items | `ograves.admin.log` |
| `/grave history <player> [page]` | All graves of a player, newest first: open, expired, looted, restored and removed ones, with location, time of death, items (hover: what it held at death, or holds now while open) and who finished it when. A **[Restore]** button runs `/grave restore` for it | `ograves.admin.history` |

Staff with `ograves.admin.open` can also sneak + right-click any tombstone. With `ograves.admin.tp`, the location in death messages and lists is clickable. Every staff action is logged in the console and in the [action log](#logging) with who did it (for `remove`, `purge` and `cleanup` including the removed items).

### Admin

| Command | What it does | Permission |
|---|---|---|
| `/grave version` | Plugin version, server version and authors | `ograves.admin.version` |
| `/grave reload` | Reloads `config.yml` and the language files, runs the startup checks again and replies with the result | `ograves.admin.reload` |
| `/grave status` | Runs every health check and shows the result (see [Status & troubleshooting](#status--troubleshooting)) | `ograves.admin.status` |
| `/grave storage migrate <from> <to>` | Copies all data to another storage type (`yaml`, `sqlite`, `mysql`) | `ograves.admin.storage` |

Never use Bukkit's `/reload`; use `/grave reload`.

## Permissions

**Every permission defaults to `false`, for operators too.** Grant them with your permission plugin. The server console may always do everything.

| Permission | Allows |
|---|---|
| `ograves.command.help` | `/grave help` (and `/grave` without arguments) |
| `ograves.command.info` | `/grave info` |
| `ograves.command.loot` | Getting a grave on death, and looting your own graves and graves you are trusted for |
| `ograves.command.list` | `/grave list` (own graves) |
| `ograves.command.trust` | `/grave trust`, `/grave untrust` |
| `ograves.admin.version` | `/grave version` |
| `ograves.admin.reload` | `/grave reload` |
| `ograves.admin.status` | `/grave status` |
| `ograves.admin.storage` | `/grave storage migrate` |
| `ograves.admin.inspect` | `/grave inspect` |
| `ograves.admin.list` | `/grave list player`, `/grave list near`, `/grave list expired` |
| `ograves.admin.tp` | `/grave tp` and clickable locations |
| `ograves.admin.open` | `/grave open`, and sneak + right-click on any tombstone |
| `ograves.admin.restore` | `/grave restore` |
| `ograves.admin.extend` | `/grave extend` |
| `ograves.admin.remove` | `/grave remove` |
| `ograves.admin.purge` | `/grave purge`, `/grave cleanup` |
| `ograves.admin.log` | `/grave log` |
| `ograves.admin.history` | `/grave history` |

**Wildcards**

| Wildcard | Contains |
|---|---|
| `ograves.command.*` | All `ograves.command.…` permissions |
| `ograves.admin.*` | All `ograves.admin.…` permissions |
| `ograves.*` | `ograves.command.*` and `ograves.admin.*` |

**Recommended setup** (LuckPerms):

```
# everybody
lp group default permission set ograves.command.* true
# moderators: look into things, help players who lost their stuff
lp group moderator permission set ograves.admin.inspect true
lp group moderator permission set ograves.admin.list true
lp group moderator permission set ograves.admin.tp true
lp group moderator permission set ograves.admin.open true
lp group moderator permission set ograves.admin.restore true
lp group moderator permission set ograves.admin.extend true
lp group moderator permission set ograves.admin.log true
lp group moderator permission set ograves.admin.history true
# admins: everything
lp group admin permission set ograves.* true
```

## Configuration

`plugins/oGraves/config.yml`. Change it, then run `/grave reload`.

- Settings added by an update are filled in automatically with their default and comment; your values and comments stay.
- An invalid value (wrong type or out of range) is reported in the console and in `/grave status` with the key, the bad value and the default used instead; the plugin keeps running with the default.
- Settings the plugin doesn't know (often a typo) are reported but left in the file.
- If the file can't be read at all (a YAML syntax error), it is never overwritten. On startup the graves are locked until it is fixed; on `/grave reload` the settings that were already active stay.

| Key | Type | Default | Allowed | Effect |
|---|---|---|---|---|
| `config-version` | number | `1` | – | Layout version of the file. Don't change it; used to update older files |
| `prefix-name` | text | `Graves` | 1–32 characters | Name in the chat prefix (`Graves » …`), plain text |
| `default-locale` | language code | `de` | e.g. `de`, `en`, `de_DE` | Language for notifications stored for offline players. Everything else follows each player's game language |
| `storage.type` | text | `sqlite` | `yaml`, `sqlite`, `mysql` (`mariadb` also accepted) | Where the data is stored (see [Storage](#storage)) |
| `storage.mysql.host` | text | `localhost` | – | Database host |
| `storage.mysql.port` | number | `3306` | 1–65535 | Database port |
| `storage.mysql.database` | text | `minecraft` | – | Database name; it must exist, the tables are created automatically |
| `storage.mysql.username` | text | `minecraft` | – | Database user |
| `storage.mysql.password` | text | `""` | – | Password (never logged or shown) |
| `storage.mysql.table-prefix` | text | `ograves_` | letters, digits, `_`; max 24 | Put in front of every table name |
| `storage.mysql.pool-size` | number | `10` | 1–100 | Most connections kept open at once |
| `storage.mysql.ssl` | true/false | `false` | – | Encrypt the connection (needs SSL on the database server) |
| `storage.mysql.allow-public-key-retrieval` | true/false | `true` | – | Lets MySQL 8.4+ log in without SSL. Only safe on the same machine or a trusted network. MariaDB doesn't need it |
| `storage.mysql.properties` | map | `{}` | driver options | Extra MySQL driver options, e.g. `characterEncoding: utf8`. They win over the two switches above |
| `tombstone.style` | text | `headstone` | `headstone`, `wall`, `slab` | `headstone`: a carved, mossy headstone with the owner's name and the head on top (2 blocks tall), built from display entities around an invisible barrier block. `wall`: a wall post with the head on top (2 blocks tall). `slab`: an upper slab with the head resting flush on it (the slab floats half a block above the ground, because a head can't sit directly on a lower slab). Only affects new graves |
| `tombstone.wall-block` | block | `stone_brick_wall` | any wall | The wall of the `wall` style, e.g. `cobblestone_wall`, `deepslate_brick_wall` |
| `tombstone.slab-block` | block | `stone_brick_slab` | any slab | The slab of the `slab` style, e.g. `deepslate_tile_slab` |
| `tombstone.search-radius` | number | `3` | 0–8 | If the death spot can't be used, look this many blocks around it for a free spot. `0`: only the death spot |
| `expiry.minutes` | number | `180` | 1–525600 | How long a grave lasts, in minutes of real time |
| `expiry.warning-minutes` | number | `15` | 0 or less than `expiry.minutes` | Warn the owner this long before; `0` = no warning |
| `display.text` | true/false | `true` | – | Floating text above graves (owner, time left) |
| `display.view-range` | number | `0.5` | 0.05–4 | How far the text is visible; `1.0` = 64 blocks |
| `notifications.looted` | true/false | `true` | – | Tell the owner when a trusted player or staff takes items |
| `notifications.expiring` | true/false | `true` | – | Warn the owner shortly before a grave expires |
| `notifications.expired` | true/false | `true` | – | Tell the owner when a grave expired |
| `notifications.restored` | true/false | `true` | – | Tell the owner when staff gave the items to someone else with `/grave restore` |
| `effects.loot-particles` | true/false | `true` | – | A small puff of soul particles when a grave is looted |
| `logging.coreprotect` | true/false | `true` | – | Log graves to CoreProtect when it is installed (see [Logging](#logging)). Until 1.1 this was `integrations.coreprotect` |
| `logging.files` | true/false | `true` | – | One line per action in `plugins/oGraves/logs/YYYY-MM-DD.log` |
| `logging.history` | true/false | `true` | – | Keep the loot log (`/grave log`) and finished graves (`/grave history`). `false`: nothing new is kept and finished graves are deleted right away |
| `logging.keep-days` | number | `0` | 0–36500 | Delete log files, loot entries and finished graves older than this many days (checked on start, on reload and once a day). Open and expired graves are never deleted by this. `0` keeps everything |

## Storage

| Type | Good for | Where |
|---|---|---|
| `yaml` | Small servers, admins who want to read the files | `plugins/oGraves/data/`: `graves.yml`, `notifications.yml`, `meta.yml`, and the loot log by month in `loot/2026-10.yml` |
| `sqlite` (default) | Single servers of any size; nothing to set up | `plugins/oGraves/graves.db` |
| `mysql` | Networks, very large servers | A MySQL or MariaDB database, tables `ograves_graves`, `ograves_loot_log`, `ograves_notifications`, `ograves_meta` |

All three store exactly the same data. Finished graves (looted, restored, removed) stay in the same table as history while `logging.history` is on; they are read only when staff look at them. oGraves keeps all open and expired graves in memory while running and writes changes in the background, so gameplay never waits for the storage. A new grave is saved right away.

**Only one server may use the same data.** With a shared MySQL database, give every server its own `table-prefix`.

### MySQL / MariaDB setup

1. Create a database and a user, for example in MariaDB:
   ```sql
   CREATE DATABASE minecraft;
   CREATE USER 'minecraft'@'localhost' IDENTIFIED BY 'a-strong-password';
   GRANT ALL PRIVILEGES ON minecraft.* TO 'minecraft'@'localhost';
   ```
2. Fill in `storage.mysql` in `config.yml` (host, port, database, username, password).
3. Either migrate your existing data (below), or set `storage.type: mysql` and run `/grave reload` to start empty.

The MySQL driver comes with Paper. The connection pool (HikariCP 7.0.2) is downloaded by Paper on the first start, whatever storage type you use. On a server without internet access, download `com.zaxxer:HikariCP:7.0.2` elsewhere and put it into Paper's `libraries` folder in the Maven layout (`libraries/com/zaxxer/HikariCP/7.0.2/HikariCP-7.0.2.jar`).

### Migrating between storage types

`/grave storage migrate <from> <to>` copies everything between any two types, in any direction. `<from>` doesn't have to be the active type. The source is never changed.

1. Fill in the settings of the target (for MySQL: `storage.mysql`), then `/grave reload`.
2. Run, e.g., `/grave storage migrate sqlite mysql`.
3. If the target already contains data, you are asked to confirm that it gets replaced (console: repeat the command with `confirm`).
4. While copying, nothing can be looted or changed ("Data is being migrated right now"); players who die in that moment drop their items like in vanilla and are told. Open menus and dialogs are closed.
5. The target is backed up, the data is copied in batches and every record is verified (count and checksum). Progress is shown every few seconds.
6. On success you get a **Switch to … now** button: it sets `storage.type` in `config.yml` (comments stay) and reloads. You can also switch later by hand. On failure the target is rolled back and nothing changes.

   **Nobody should play between the end of a migration and the switch.** The copy is the state at the end of the migration: anything looted, restored or changed afterwards happens only in the old storage and is missing (or comes back) after the switch. oGraves only carries over graves whose items came back during the migration; others it doesn't track. Switch right away, or migrate again before switching.

### Backups

oGraves makes a backup before every change it can't undo:

| What | When | Where |
|---|---|---|
| SQLite database | Before a schema upgrade or before a migration overwrites it | `plugins/oGraves/backups/graves-<reason>-<time>.db` |
| MySQL/MariaDB tables | Same | Copies of every table with the suffix `_bak_<time>` in the same database |
| YAML files | Same | `plugins/oGraves/backups/yaml-<reason>-<time>/` |
| `config.yml` | Before an older layout is updated | `plugins/oGraves/backups/config-<time>.yml` |
| Language files | Before keys this version no longer uses are removed | `plugins/oGraves/lang/backups/` |

Old backups are never deleted automatically.

### If the storage can't be reached

oGraves does **not** fall back to another storage type (that would split the data). It keeps running in a safe locked state: tombstones stay protected, nothing can be looted or changed ("Graves are unavailable right now"), and players who die drop their items like in vanilla (they are told). `/grave status` shows the reason. Fix the problem, then run `/grave reload`.

## Logging

Staff can always answer "who did what with this grave, and when?". oGraves logs in up to three places, each switched on its own in `config.yml` (`logging.*`, changes take effect on `/grave reload`):

| Where | What | Switch |
|---|---|---|
| **CoreProtect** (optional) | Tombstones built (as the player who died) and taken away (as whoever emptied, restored or removed them; `#oGraves` when they expired, when the console did it, or when a tombstone was rebuilt after a rollback). Looting shows up as a click on the grave by the looter, because CoreProtect can only log item moves for real containers; the items themselves are in the log file and `/grave log`. Players placing and breaking blocks are logged by CoreProtect itself. | `logging.coreprotect` |
| **Log files** | `plugins/oGraves/logs/YYYY-MM-DD.log`, one line per action, a new file every day | `logging.files` |
| **Grave history** | The loot log (`/grave log`) and finished graves with what they held at death (`/grave history`, restorable) | `logging.history` |

Look up a grave in CoreProtect with `/co lookup u:#oGraves` (automatic actions) or `/co lookup u:<player> r:5` at its location. Without CoreProtect (or with `logging.coreprotect: false`) nothing is sent there and graves work the same; `/grave status` shows what is used.

**Actions in the log files**

```
2026-11-01T09:12:04+01:00 oGraves GRAVE_LOOTED actor=Alex uuid=… world=world x=120 y=64 z=-33 grave=… owner=Steve owner-uuid=… kind=trusted items="16x minecraft:oak_log, 1x minecraft:diamond_sword" xp=0 emptied=false
```

Every line has the time, `oGraves`, the action, `actor` (a player with `uuid`, or `#oGraves` without), the place (`world x y z`, the tombstone's base block) and these fields:

| Action | Actor | Fields |
|---|---|---|
| `GRAVE_CREATED` | the player who died | `grave`, `owner`, `items`, `xp` |
| `GRAVE_NOT_CREATED` | the player who died | `reason` (`no-room`, `storage-unavailable`, `error`), `dropped` (the items dropped like in vanilla); place = where they died |
| `GRAVE_LOOTED` | the looter | `grave`, `owner`, `kind` (`owner`, `trusted`, `staff`), `items`, `xp`, `emptied` |
| `GRAVE_EXPIRED` | `#oGraves` | `grave`, `owner`, `items`, `xp` (kept for the staff) |
| `GRAVE_RESTORED` | staff (`#oGraves` from the console) | `grave`, `owner`, `receiver`, `from` (`grave`, or `history` for a finished grave given again, then also `was`), `items`, `xp`, `dropped` (what didn't fit and dropped at the receiver's feet) |
| `GRAVE_REMOVED` | staff (`#oGraves` from the console) | `grave`, `owner`, `reason` (`remove`, `purge`, `cleanup`), `items`, `xp` (what was removed) |
| `GRAVE_EXTENDED` | staff | `grave`, `owner`, `minutes`, `expires-at` |
| `GRAVE_TRUSTED`, `GRAVE_UNTRUSTED` | the owner | `grave`, `owner`, `player` |
| `GRAVE_REBUILT` | `#oGraves` | `grave`, `owner` (the tombstone came back after a rollback put the original blocks back) |
| `GRAVE_NOT_SAVED` | `#oGraves` | `grave`, `owner`, `state`, `reason` (`migration`, `reload`, `storage-unavailable`, `storage-replaced`, `storage-changed`, `not-in-storage`, `error`), `items` (`unreadable` if the item data can't be read), `xp`: a grave changed while writes were paused and its newest state couldn't be saved, or the next start uses another storage than the one it was saved in. Compare with the grave after the restart and give back by hand what is missing. Also in the server log |

Items are written as `<amount>x <item id>`, added up per item, in plain English. Values with spaces, quotes or `=` are quoted.

**How long entries are kept**: forever by default. With `logging.keep-days: 30`, log files, loot entries and finished graves older than 30 days are deleted on start, on `/grave reload` and once a day. Open and expired graves, and messages waiting for offline players, are data the plugin needs and are never deleted by this. Turning a switch off stops new entries only; what was written stays until `keep-days` removes it.

**Privacy**: the log files, the loot log and the grave history contain player names and UUIDs, places and items. Mention them (and `keep-days`) in your server's privacy documents.

## Messages & languages

All messages are in `plugins/oGraves/lang/en.yml` and `lang/de.yml` and use [MiniMessage](https://docs.papermc.io/adventure/minimessage/format/). Edit them, then run `/grave reload`.

- **Each player sees their own game language**: German clients get `de.yml`, everything else falls back to `en.yml`. This includes the floating text above graves. Notifications for offline players use `default-locale`.
- **Updates never break your edits**: keys missing from your file are added from the bundled one, keys no longer used are removed (after a backup in `lang/backups/`), and a value that can't be used (not text, broken MiniMessage, unknown tag) falls back to the bundled text. All of this is shown in the console and in `/grave status`.
- **A broken file is never overwritten**; the bundled messages are used until you fix it.
- **Adding a language**: copy `en.yml` to e.g. `fr.yml` (or `pt_BR.yml`), translate it and run `/grave reload`. Players with that game language now see it.
- Keep the `<…>` arguments of a message when you translate it; you can move them around.
- Dimension names (Overworld, Nether, The End) stay English in German too, like in the other plugins of the network.

**Tags you can use**

| Tag | Shows |
|---|---|
| `<prefix>` | The chat prefix, `Graves » ` (name from `prefix-name`) |
| `<primary>` | Headings and clickable text (`#F2798F`) |
| `<separator>` | The `»`, bullets and dividers (`#555555`) |
| `<hl>` | Values: amounts, items, players, coordinates, times (`#EAEBEF`) |
| `<success>` | Successful actions (`#74D3B3`) |
| `<error>` | Errors and denied actions (`#FFA474`) |
| `<warn>` | Warnings (`#F2C14E`) |
| `<muted>` | Hints and secondary info (`#909298`) |

Text without a tag is shown in the base colour `#BABDC6`. All standard MiniMessage tags work too, but to keep the look consistent with the other plugins, stick to the tags above.

<details>
<summary><b>Every message and its arguments</b></summary>

| Key | Arguments |
|---|---|
| `ograves.common.no-permission` | – |
| `ograves.common.player-only` | – |
| `ograves.common.player-not-found` | `<player>` |
| `ograves.common.internal-error` | – |
| `ograves.common.reloaded` | – |
| `ograves.common.reloaded-with-problems` | `<count>`, `<command>` |
| `ograves.common.click-to-run` | – |
| `ograves.common.click-to-insert` | – |
| `ograves.common.help-header` | – |
| `ograves.common.help-line` | `<command>`, `<description>` |
| `ograves.common.info-footer` | `<version>`, `<authors>` |
| `ograves.common.version` | `<plugin>`, `<version>`, `<server>`, `<authors>` |
| `ograves.common.confirm-button` | – |
| `ograves.common.cancel-button` | – |
| `ograves.common.back-button` | – |
| `ograves.common.close-button` | – |
| `ograves.common.previous-page` | – |
| `ograves.common.next-page` | – |
| `ograves.about.line-1` | – |
| `ograves.about.line-2` | – |
| `ograves.grave.created` | `<location>`, `<time>` |
| `ograves.grave.location` | `<coordinates>`, `<world>` |
| `ograves.grave.no-room` | – |
| `ograves.grave.unavailable` | – |
| `ograves.grave.not-yours` | `<owner>` |
| `ograves.grave.expired` | – |
| `ograves.grave.gone` | – |
| `ograves.grave.unreadable` | – |
| `ograves.grave.too-far` | – |
| `ograves.grave.busy` | – |
| `ograves.grave.break-own` | – |
| `ograves.loot.all` | – |
| `ograves.loot.all-other` | `<owner>` |
| `ograves.loot.partly` | `<count>` |
| `ograves.loot.inventory-full` | – |
| `ograves.menu.title` | `<owner>` |
| `ograves.display.text` | `<owner>`, `<time>` |
| `ograves.tombstone.engraving` | – (engraved on the `headstone` style when the owner's name is longer than 10 characters) |
| `ograves.trust.added` | `<player>`, `<location>` |
| `ograves.trust.removed` | `<player>`, `<location>` |
| `ograves.trust.received` | `<owner>`, `<location>` |
| `ograves.trust.already` | `<player>` |
| `ograves.trust.not-trusted` | `<player>` |
| `ograves.trust.self` | – |
| `ograves.trust.no-grave` | – |
| `ograves.trust.nobody-online` | – |
| `ograves.trust.left` | – |
| `ograves.dialog.share.title` | – |
| `ograves.dialog.share.body` | `<location>` |
| `ograves.dialog.share.player` | – |
| `ograves.dialog.share.confirm` | – |
| `ograves.notify.live` | `<message>` |
| `ograves.notify.offline-header` | – |
| `ograves.notify.offline-line` | `<message>` |
| `ograves.notify.looted` | `<player>`, `<count>`, `<location>` |
| `ograves.notify.expiring` | `<location>`, `<time>` |
| `ograves.notify.expired` | `<location>` |
| `ograves.notify.restored` | `<location>`, `<player>` |
| `ograves.list.header-own` | `<page>`, `<pages>`, `<count>` |
| `ograves.list.entry-own` | `<location>`, `<items>`, `<time>`, `<trusted>` |
| `ograves.list.header` | `<title>`, `<page>`, `<pages>`, `<count>` |
| `ograves.list.header-of` | `<owner>` |
| `ograves.list.header-near` | `<radius>` |
| `ograves.list.header-expired` | – |
| `ograves.list.entry` | `<id>`, `<owner>`, `<location>`, `<items>`, `<status>` |
| `ograves.list.status-active` | `<time>` |
| `ograves.list.status-expired` | – |
| `ograves.list.distance` | `<distance>` |
| `ograves.list.click-tp` | – |
| `ograves.list.click-info` | – |
| `ograves.list.empty` | – |
| `ograves.list.empty-own` | – |
| `ograves.inspect.header` | `<id>` |
| `ograves.inspect.owner` | `<owner>`, `<uuid>` |
| `ograves.inspect.location` | `<location>` |
| `ograves.inspect.location-gone` | `<location>` |
| `ograves.inspect.created` | `<time>` |
| `ograves.inspect.expires` | `<time>` |
| `ograves.inspect.expired` | `<time>` |
| `ograves.inspect.contents` | `<items>`, `<xp>` |
| `ograves.inspect.unreadable` | – |
| `ograves.inspect.trusted` | `<players>` |
| `ograves.inspect.nobody` | – |
| `ograves.inspect.more-items` | `<count>` |
| `ograves.log.header` | `<player>`, `<page>` |
| `ograves.log.entry-owner` | `<time>`, `<looter>`, `<items>`, `<xp>` |
| `ograves.log.entry-trusted` | `<time>`, `<looter>`, `<items>`, `<xp>`, `<owner>` |
| `ograves.log.entry-staff` | `<time>`, `<looter>`, `<items>`, `<xp>`, `<owner>` |
| `ograves.log.entry-restore` | `<time>`, `<items>`, `<xp>`, `<owner>`, `<looter>` |
| `ograves.log.empty` | – |
| `ograves.history.header` | `<player>`, `<page>`, `<pages>`, `<count>` |
| `ograves.history.entry` | `<id>`, `<location>`, `<time>`, `<items>`, `<status>`, `<actions>` (built in code) |
| `ograves.history.state-active` / `-expired` / `-looted` / `-restored` / `-removed` | – |
| `ograves.history.finished` | `<state>`, `<player>`, `<time>` |
| `ograves.history.restore-button` | – |
| `ograves.history.click-restore` | – |
| `ograves.history.empty` | `<player>` |
| `ograves.history.restore-title` | – |
| `ograves.history.restore-body` | `<state>`, `<player>`, `<time>`, `<count>`, `<receiver>` |
| `ograves.history.restore-stale` | `<owner>` |
| `ograves.history.receiver-left` | `<player>` |
| `ograves.staff.look-at-grave` | – |
| `ograves.staff.unknown-grave` | `<id>` |
| `ograves.staff.world-missing` | – |
| `ograves.staff.no-tombstone` | – |
| `ograves.staff.teleported` | `<owner>` |
| `ograves.staff.owner-offline` | `<owner>`, `<id>` |
| `ograves.staff.receiver-left` | `<player>` |
| `ograves.staff.restored` | `<owner>`, `<player>` |
| `ograves.staff.restored-to-you` | `<owner>` |
| `ograves.staff.dropped` | `<count>` |
| `ograves.staff.extended` | `<owner>`, `<time>` |
| `ograves.staff.extend-expired` | – |
| `ograves.staff.remove-title` | – |
| `ograves.staff.remove-body` | `<owner>`, `<location>`, `<count>` |
| `ograves.staff.removed` | `<owner>` |
| `ograves.staff.purge-title` | `<owner>` |
| `ograves.staff.purge-body` | `<count>`, `<owner>`, `<items>` |
| `ograves.staff.purged` | `<count>`, `<owner>` |
| `ograves.staff.cleanup-title` | – |
| `ograves.staff.cleanup-body` | `<count>` |
| `ograves.staff.cleaned` | `<count>` |
| `ograves.staff.cleanup-nothing` | – |
| `ograves.staff.confirm-console` | – |
| `ograves.staff.storage-error` | – |
| `ograves.description.help` | – |
| `ograves.description.info` | – |
| `ograves.description.version` | – |
| `ograves.description.reload` | – |
| `ograves.description.status` | – |
| `ograves.description.storage` | – |
| `ograves.description.list` | – |
| `ograves.description.trust` | – |
| `ograves.description.untrust` | – |
| `ograves.description.list-player` | – |
| `ograves.description.list-near` | – |
| `ograves.description.list-expired` | – |
| `ograves.description.inspect` | – |
| `ograves.description.tp` | – |
| `ograves.description.open` | – |
| `ograves.description.restore` | – |
| `ograves.description.extend` | – |
| `ograves.description.remove` | – |
| `ograves.description.purge` | – |
| `ograves.description.cleanup` | – |
| `ograves.description.log` | – |
| `ograves.description.history` | – |
| `ograves.storage.same-type` | – |
| `ograves.storage.not-configured` | `<type>` |
| `ograves.storage.already-running` | – |
| `ograves.storage.busy` | – |
| `ograves.storage.confirm-title` | – |
| `ograves.storage.confirm-body` | `<to>`, `<count>`, `<from>` |
| `ograves.storage.started` | `<from>`, `<to>` |
| `ograves.storage.progress` | `<done>`, `<total>` |
| `ograves.storage.finished` | `<count>`, `<switch>` |
| `ograves.storage.switch-now` | `<to>` |
| `ograves.storage.click-to-switch` | – |
| `ograves.storage.switched` | `<type>` |
| `ograves.storage.failed` | `<reason>`, `<from>` |
| `ograves.storage.unavailable` | – |
| `ograves.storage.unknown-type` | `<type>` |
| `ograves.storage.confirm-console` | – |
| `ograves.status.header` | – |
| `ograves.status.line-ok` | `<name>`, `<value>` |
| `ograves.status.line-warn` | `<name>`, `<value>`, `<reason>` |
| `ograves.status.line-fail` | `<name>`, `<value>`, `<reason>` |
| `ograves.status.summary` | `<ok>`, `<warnings>`, `<failed>`, `<duration>` |
| `ograves.status.check.version` | – |
| `ograves.status.check.storage` | – |
| `ograves.status.check.languages` | – |
| `ograves.status.check.config` | – |
| `ograves.status.check.dependencies` | – |
| `ograves.status.check.logging` | – |
| `ograves.status.check.graves` | – |
| `ograves.status.check.integrity` | – |
| `ograves.status.no-problems` | – |
| `ograves.status.problems-one` | – |
| `ograves.status.problems` | `<count>` |
| `ograves.status.and-more` | `<first>`, `<count>` |
| `ograves.status.version-value` | `<version>`, `<server>` |
| `ograves.status.version-untested` | `<versions>` |
| `ograves.status.storage-value` | `<type>`, `<schema>`, `<time>` |
| `ograves.status.storage-locked` | `<reason>` |
| `ograves.status.storage-unreachable` | `<reason>` |
| `ograves.status.storage-timeout` | `<seconds>` |
| `ograves.status.storage-migrating` | – |
| `ograves.status.storage-slow` | – |
| `ograves.status.config-invalid` | `<setting>`, `<value>`, `<default>` |
| `ograves.status.config-unknown` | `<setting>` |
| `ograves.status.config-unreadable` | `<file>` |
| `ograves.status.config-newer` | `<version>` |
| `ograves.status.languages-file` | `<file>`, `<details>` |
| `ograves.status.languages-added` | `<count>` |
| `ograves.status.languages-removed` | `<count>` |
| `ograves.status.languages-invalid` | `<count>` |
| `ograves.status.languages-unreadable` | – |
| `ograves.status.languages-skipped` | – |
| `ograves.status.languages-not-saved` | – |
| `ograves.status.dependencies-none` | – |
| `ograves.status.dependencies-missing` | `<names>`, `<type>` |
| `ograves.status.dependencies-optional` | `<names>` |
| `ograves.status.logging-coreprotect` / `logging-not-used` | `<version>` |
| `ograves.status.logging-off` / `logging-missing` / `logging-api-off` | – |
| `ograves.status.logging-too-old` | `<api>`, `<needed>` |
| `ograves.status.logging-files-on` / `-off`, `logging-history-on` / `-off`, `logging-kept-forever` | – |
| `ograves.status.logging-kept-days` | `<days>` |
| `ograves.status.graves-value` | `<active>`, `<expired>` |
| `ograves.status.graves-locked` | – |
| `ograves.status.integrity-missing-world` | `<count>` |
| `ograves.status.integrity-missing-block` | `<count>` |
| `ograves.status.integrity-unreadable` | `<count>` |
| `ograves.status.integrity-unknown` | `<count>` |
| `ograves.status.storage-unknown` | – |
| `ograves.status.see-log` | – |
| `ograves.format.day` | `<value>` |
| `ograves.format.hour` | `<value>` |
| `ograves.format.minute` | `<value>` |
| `ograves.format.second` | `<value>` |
| `ograves.format.item-amount` | `<amount>`, `<item>` |
| `ograves.format.coordinates` | `<x>`, `<y>`, `<z>` |
| `ograves.format.world-overworld` | – |
| `ograves.format.world-nether` | – |
| `ograves.format.world-end` | – |
| `ograves.format.millisecond` | `<value>` |
</details>

## Status & troubleshooting

`/grave status` runs every check and shows one line per check:

```
Graves » Status
  • Version: 1.3.0 on Paper 26.3 ✔
  • Storage: SQLite · schema 2 · 3 ms ✔
  • Language files: de, en ✔
  • Config: 1 problem ⚠ expiry.minutes = -5, using 180
  • Dependencies: SQLite, MySQL, HikariCP 7.0.2, CoreProtect 24.1 ✔
  • Logging: CoreProtect 24.1 · log files · grave history · kept forever ✔
  • Graves loaded: 12 active · 3 expired ✔
  • Grave integrity: No problems ✔
  OK: 7 · Warnings: 1 · Failed: 0 · 41 ms
```

✔ = OK, ⚠ = warning (works, but look at it), ✖ = failed (something doesn't work). The same checks (except slow ones) run on every start and after `/grave reload`; `/grave reload` then replies "Reloaded with N problems. Run /grave status for details." when something is wrong. The checks only look; they never change anything.

| Line | Warning / failure | What to do |
|---|---|---|
| **Version** | ⚠ *not tested on this server version* | oGraves 1.3.0 was tested on Paper 26.3. It probably works, but test it before using it on a live server |
| **Storage** | ✖ *locked: …* | The storage couldn't be opened (reason shown), or `config.yml` can't be read. Graves are locked. Fix it, then `/grave reload` |
| | ✖ *no answer: …* / *no answer within 10 s* | The database stopped answering. Check that it runs and the network |
| | ⚠ *slow* | A round trip took more than 500 ms. Check the database server and the connection |
| | ⚠ *a migration is running* | Expected during `/grave storage migrate`; changes are paused until it finishes |
| **Language files** | ⚠ *de.yml: 2 added, 1 invalid* | Keys were added from the bundled file, removed, or replaced because they couldn't be used. The console lists the exact keys. Fix your edits and `/grave reload` |
| | ⚠ *can't be read* / *skipped* | YAML syntax error, a file name that isn't a language code, or two files for the same language |
| **Config** | ⚠ *setting = value, using default* | An invalid value; the default is used. Fix it and `/grave reload` |
| | ⚠ *… is not a setting* | Probably a typo; the line is ignored |
| | ⚠ *from a newer plugin version* | The file was written by a newer oGraves; settings this version doesn't know are ignored |
| | ✖ *config.yml can't be read* | YAML syntax error; every setting uses its default and the storage stays locked. Fix the file and `/grave reload` |
| **Dependencies** | ✖ *… missing, needed for …* | A library the active storage type needs isn't there (e.g. HikariCP for MySQL, see [Storage](#storage)) |
| | ⚠ *… missing, only needed to migrate to it* | Only matters for `/grave storage migrate` to that type |
| **Logging** | ⚠ *CoreProtect … not used* | CoreProtect is installed but can't be used: its API is turned off (`api-enabled` in CoreProtect's config) or it is older than API 12 (CoreProtect 24.0). Graves work and the log files and history still are written; nothing goes to CoreProtect. Not having CoreProtect at all is fine |
| **Graves loaded** | ✖ *not loaded, the storage is locked* | See the Storage line |
| **Grave integrity** | ⚠ *in worlds that no longer exist* | Run `/grave cleanup` (this removes them with their items; `/grave restore` them first if they matter) |
| | ⚠ *with a missing or changed tombstone* | Something changed the tombstone without an event (WorldEdit, `/setblock`, a rollback without CoreProtect). The items are safe: `/grave restore` them. If the original blocks came back (a rollback), the tombstone is rebuilt automatically when its chunk loads |
| | ⚠ *with unreadable items* | The stored items can't be read (e.g. from a removed datapack). They are kept unchanged; the grave can't be looted |
| | ⚠ *of an unknown kind, skipped* | Data from a newer oGraves; it is skipped and left as it is |

**Other common situations**

| Symptom | Cause |
|---|---|
| Players don't get graves | They need `ograves.command.loot` (OP alone gives nothing). No grave with `keepInventory`, in the void, or when only experience drops |
| "There was no room for a grave here" | Every spot within `tombstone.search-radius` was blocked (containers, other graves, bedrock, …). The items dropped |
| "Graves are unavailable right now" | The storage is locked or a migration runs; see `/grave status` |
| The floating text is missing | `display.text` is off, or the chunk just loaded; it appears within a second |
| A `headstone` grave shows only the head on an invisible block | The chunk just loaded (the stone appears within a second), or the client is too far away (the stone is visible up to about 96 blocks) |
| A player's head shows the default skin | The skin is filled in by the client; it can take a moment, or the player changed their skin |
| A trusted player can't loot | They need `ograves.command.loot` too, and the grave must not be expired |
| "You're too far away from the grave" | Folia only: the click came from a thread that doesn't own the tombstone's region. Walk up to the grave and click again |
| "Items from this grave are being handed out right now" | Folia only: a staff restore or take is on its way to a player in another region (one tick). Try again |
| "… left before the items arrived" | The receiver logged off during a restore. Nothing was lost: the items are back in the grave (or, for a finished grave, nothing was given) |

**Removing the plugin**: tombstones are normal blocks. Without oGraves they are no longer protected and the items in the database are no longer reachable; `headstone` graves leave a bare barrier block with the head on it (the stone itself is never saved, so it disappears with the plugin). Restore or empty all graves first (`/grave list expired`, `/grave restore`).

## Upgrading

oGraves updates `config.yml`, the language files and the storage automatically on the first start of a new version, after a backup (see [Backups](#backups)).

### Upgrading from 1.2 to 1.3

Nothing to do; just replace the jar. The same jar now also runs on **Folia** (regionised threads). New messages (`grave.too-far`, `grave.busy`, `staff.receiver-left`, `history.receiver-left`) are added to your language files automatically.

### Upgrading from 1.1 to 1.2

Nothing to do; just replace the jar. What happens on the first start:

- **`config.yml`** is updated to `config-version: 2` (old file in `backups/`): `integrations.coreprotect` becomes `logging.coreprotect` (your value is kept) and the new `logging.files`, `logging.history` and `logging.keep-days` are added with their defaults.
- **The storage** is upgraded to schema/format version 2 (SQLite/YAML: a copy in `backups/`, MySQL: `_bak_` tables). Every existing grave's current contents become its "at death" snapshot.
- **New permission** `ograves.admin.history` for `/grave history` (included in `ograves.admin.*`).
- **Behaviour change**: graves that are emptied, restored or removed now stay in the storage as history (`/grave history`, restorable) instead of being deleted. Set `logging.history: false` for the old behaviour, or `logging.keep-days` to delete them after a while.
- **CoreProtect**: tombstones are now logged as the player who died / took them away (before: always `#ograves`); automatic actions use `#oGraves`. Old entries keep their name. oGraves now needs CoreProtect 24.0 (API 12) or newer to log there.
- **Language files**: new keys are added (`history.*`, `status.logging-*`, …) and the old `status.coreprotect-*` keys are removed (your old file is kept in `lang/backups/`).

## For developers

### Building and testing

- Java 25, Gradle 9.8 (wrapper included), Paper API 26.3. Classic `plugin.yml`; commands are registered through Paper's Brigadier lifecycle API, so they are not in `plugin.yml`.
- `./gradlew build` builds `build/libs/oGraves-<version>.jar` and runs the tests. `./gradlew runServer` starts a local Paper 26.3 test server with the plugin. `./gradlew runFolia` starts the same on Folia 26.3.
- Nothing is shaded. SQLite and MySQL drivers come with Paper; HikariCP is loaded through `plugin.yml` `libraries`. CoreProtect is a `compileOnly` dependency from `maven.playpro.com` (never shaded); only `log.CoreProtectLog` uses its classes, and it is only loaded when CoreProtect is there.
- Tests: JUnit 5 + MockBukkit (a simulated Paper 26.3 server). The MySQL/MariaDB variants of the storage tests run against real databases when `OGRAVES_TEST_MARIADB` and `OGRAVES_TEST_MYSQL` are set to `host:port` (user `root`, password `test`, database `ograves_test`); otherwise they are skipped with a message.
- GitHub Actions (`.github/workflows/build.yml`) builds and tests every push with MariaDB 11 and MySQL 8.4 service containers, uploads the jar and the test reports, and writes the build log and JUnit results to the `ci-results` branch. CI also boots a **real Paper server** and a **real Folia server** with the plugin and runs `/grave` commands from the console (help, version, status (no failed check), reload, a storage migration; `.github/scripts/smoke.sh`). A failed check or a stack trace through the plugin fails the run; the Folia run is skipped with a warning while no Folia build for 26.3 is published. Both server logs go to the `ci-results` branch too.

### Package layout

```
de.drhadrian.oGraves
├── Main                 wiring, enable/disable, reload, the 1-second grave tick
├── Threads              where code runs (Paper's main thread, Folia's regions and global thread)
├── command/             GraveCommand (the /grave tree), StorageCommands, Permissions, argument types
├── config/              PluginConfig (validated snapshot), ConfigReader, ConfigFile (config-version, updates)
├── display/             DisplayManager: the floating text and the headstone model (non-persistent display entities)
├── grave/               Grave, GraveRegistry (in-memory indexes), GraveService (all grave logic),
│                        PlacementFinder, LootPlanner, BlockRules, GraveItems (item encoding)
├── health/              HealthCheck framework and the checks, StatusView, Diagnostics
├── listener/            death, clicks and the item menu, protection, chunks/worlds, locked storage
├── log/                 BlockLog (+ BlockLogs, CoreProtectLog: the only class using CoreProtect), ActionLog (daily files)
├── storage/             repositories, StorageManager, StorageMigrator, sql/ (SQLite + MySQL), yaml/
├── text/                Palette, Msg, Lang (translation store), Format, Texts
└── ui/                  GraveMenus (chest menu), GraveDialogs (share picker, confirmations), OpenDialogs, Sounds
```

`Palette`, `Msg`, `Lang`, `Format`, `Sounds`, `Threads`, `OpenDialogs`, the storage infrastructure (including `SqlDialect`) and the `.health` framework (including `DependenciesCheck` and `Diagnostics`) are shared with the other plugins of the ecosystem and must stay identical. 1.3.0 took over `Threads`, `OpenDialogs` and `Diagnostics` from oStats (Folia) and `Sounds` with `MILESTONE`, `COMMUNITY_GOAL` and `HOVER` from oRadial; the other plugins take over `HOVER` the same way. 1.2.0 brought `SqlDialect` (`onConflictAdd`) and `DependenciesCheck` (optional plugins such as CoreProtect) up to the versions in oShops. The `.log` package follows oShops (`ActionLog` is the same apart from the plugin name).

### How it works inside

- **Memory is the truth while running.** On start every grave is loaded into `GraveRegistry` (indexed by id, and for graves with a tombstone also by block and chunk). Reads come from memory; changes are written through the repositories on one storage thread, in order.
- **Looting is one step.** Looting plans the result on copies of the player's inventory (`LootPlanner`), then writes the changed slots and the grave in the same tick, on the thread that owns both (see Threads below). The item menu re-checks the clicked stack against the grave at the moment of the click, so stale menus can't duplicate anything.
- **Creating a grave** clears the death drops only after the tombstone is built and the grave is registered; if anything fails before that, the grave is undone and the items drop normally.
- **Tombstones** replace two blocks whose block data is stored and put back when the grave goes away (now, or when the chunk loads). Blocks are only put back if the tombstone is still there, so nothing someone else placed is ever overwritten. The head carries a hidden `ograves:grave` tag for the locked-storage protection.
- **Display entities** (`DisplayManager`): the floating text and the `headstone` model (block displays described by `HeadstoneModel`, plus a text display for the engraving) are non-persistent and tagged with `ograves:grave_id`. They are spawned when a grave's chunk is loaded and removed when it unloads, on reload and on disable; any tagged entity that comes back from disk is removed as a leftover.
- **Finished graves** (looted, restored, removed) leave the registry and the world but stay in the storage with `finished_at`/`finished_by` and their `snapshot` (the items and xp at death), unless `logging.history` is off. Only active and expired graves are loaded on start (`findLive`); `/grave history` and restoring a finished grave read the storage on demand.
- **Logging**: every action calls `BlockLog` (CoreProtect or nothing) for the blocks it changes and writes one `ActionLog` line, after it succeeded and in the same tick. The actor is the player (`CommandSender`), or `#oGraves` (`ActionLog.AUTOMATIC`) for the console and automatic actions.
- **Expiry** runs every second on the global thread, which hands each grave to its own thread: graves past their time expire, owners in the warning window are warned once (`warned` is stored), and the countdown text is refreshed.
- **Items** are stored with Paper's serialization (with data version) together with their slot, so they upgrade with Minecraft.

### Threads (Paper and Folia)

The same jar runs on Paper and on Folia. Folia has no single main thread: the world is split into regions that tick on their own threads, a global thread runs everything not tied to a place, and each player belongs to the thread of the region they stand in. On Paper all of these are the main thread, so everything below runs right away, as before. oGraves only uses Paper's region-aware schedulers, through `Threads`; the classic Bukkit scheduler isn't used at all (it doesn't exist on Folia).

| State or action | Thread | Notes |
|---|---|---|
| A grave: its items, experience, trust list, tombstone, floating text, expiry | The region that owns the tombstone's block; the global thread while that chunk isn't loaded | Deaths, clicks on the tombstone and chunk loads already arrive there. Commands, the per-second tick, joins (new owner name), dialogs and reloads hand the work over (`GraveService.onGraveThread`), and check again when they get there |
| Creating a grave | The dying player's region | Only blocks of that region are used; a spot in another region counts as no room |
| `GraveRegistry`, displays' and menus' tracking maps, the hand-overs | Any thread reads, the grave's thread changes | Concurrent maps, so every region can ask "is there a grave here?" without waiting. A grave's fields are volatile, its items and trusted players immutable copies |
| Items for a player in another region (a restore, `/grave open` from afar) | The grave's thread, then the player's | The items leave the grave first (saved), then go to the player's thread. If the player left, or doesn't have room for a menu item, they go back into the grave; if the grave is gone by then, they drop at the tombstone. Exactly one side claims each hand-over, so nothing is duplicated. While items are on their way the grave can't expire, be removed or finish. On disable, hand-overs that haven't arrived go back into their graves before the storage closes. A save refused because writes are paused (a migration, a reload, a reconnect) is remembered and done once writes are allowed again (at most a second later). A reload keeps writes paused until the graves are swapped in, and the end of a hand-over waits a tick while that runs (neither side waits for the other). On disable a remembered save is done only if that is safe: never while a migration runs or its replaced data hasn't been loaded yet, and never if the next start uses another storage; otherwise the grave goes into the log as `GRAVE_NOT_SAVED` |
| Players: inventories, menus, dialogs, sounds, teleports | The player's thread | `Threads.onPlayer` / `Threads.forPlayer`; messages are sent right away (safe from any thread), their sound on the player's thread. A menu stays tracked until it is really closed on the viewer's thread, so every click in it is cancelled. Teleports use `teleportAsync`; to a grave in another region the spot is on top of the tombstone |
| Config, language files, reload, storage switch and migration | Global thread | `/grave reload` from a player is handed there |
| Storage | Its own thread | Futures continue on a named thread. A reload that opens another storage connects in the background while the old one keeps working (the same storage type, e.g. other MySQL settings or after a migration into it: that one is closed first and the graves are locked until the new connection is open), then the new one takes over on the global thread and the old one finishes its queue and closes in the background. Graves from the new storage are read there while writes wait, then swapped in on the global thread. No game thread waits for the storage (only startup does, before anything ticks); `/grave reload` answers once the graves from the new storage are in |
| Health checks | Storage check async, results on the global thread | They only read |
| Shutdown (`onDisable`) | Folia's shutdown thread, regions stopped | Texts and stones are only forgotten, never removed (Folia throws there; they aren't saved anyway). Every step runs on its own, so a failing one can't skip the hand-overs or closing the storage |

`FoliaReadinessTest` reads the sources and fails on the classic scheduler, a synchronous teleport, or a player action outside a task for the player's thread. `GraveThreadsTest` checks that work arriving on a thread that doesn't own the grave is refused or handed over, and that hand-overs whose player left come back. MockBukkit runs every region on one thread, so real Folia behaviour still needs a test on a Folia server.

### Storage layout

SQL schema version 2 (stored in `<prefix>meta`, `schema_version`); YAML format version 2 (`data/meta.yml`). Newer versions are refused; older ones are upgraded after a backup (1 → 2: the new grave columns, snapshot = contents, index by owner).

| Table / file | Content |
|---|---|
| `graves` / `graves.yml` | `id`, `owner`, `owner_name`, `world`, `world_name`, `x`, `y`, `z` (the base block; the head is above), `style` (`headstone`/`wall`/`slab`), `placed_base`, `original_base`, `original_head` (block data), `contents` (items with slots), `xp`, `created_at`, `expires_at`, `state` (`active`/`expired`, finished: `looted`/`restored`/`removed`), `placed` (tombstone in the world), `warned`, `trusted` (`uuid=name;…`), `snapshot` (items at death), `snapshot_xp`, `finished_at`, `finished_by` (name or `#oGraves`), `finished_by_uuid` |
| `loot_log` / `loot/<yyyy-MM>.yml` | every loot: `grave_id`, `time`, `looter`, `looter_name`, `owner`, `owner_name`, `kind` (`owner`, `trusted`, `staff`, `restore`), `items`, `item_count`, `xp`, `world`, `x`, `y`, `z` |
| `notifications` / `notifications.yml` | messages waiting for offline owners: `player`, `message` (MiniMessage, server language), `created_at` |

To add a data type: add a record, a repository with YAML and SQL implementations and a `RecordType`; the migration and its verification pick it up automatically.

### Adding things

- **A message**: add the key to `lang/en.yml` **and** `lang/de.yml` (`LangFilesTest` checks both have the same keys and arguments), and send it with `Msg.of("ograves.…", Argument…)` plus the matching `Sounds` constant.
- **A permission**: add a constant to `Permissions` (and to `ALL`), declare it in `plugin.yml` with `default: false` and add it to its wildcard (`DescriptorTest` checks this).
- **A command**: a literal in `GraveCommand.build()` with `.requires(...)`, an executor wrapped in `safe(...)`, a help entry and an `ograves.description.<sub>` key. The service re-checks the permission.
- **A config option**: add it to `config.yml` with a comment, read it in `PluginConfig.load` through `ConfigReader` (it validates and reports), and document it here. If an existing setting is renamed or moved, raise `ConfigFile.CURRENT_VERSION` and add a migration step.
- **A health check**: implement `HealthCheck` in `.health`, register it in `Main.healthChecks()`, and add `ograves.status.check.<id>` to both lang files.
