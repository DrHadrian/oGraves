# Changelog

All notable changes to oGraves. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
versions follow [Semantic Versioning](https://semver.org/).

## [1.3.0] - unreleased

Supported: Paper 26.3 and Folia 26.3 (the same jar; not yet tested on a real Folia server), Java 25. Optional: CoreProtect 24.0+ (API 12).

### Added
- **Folia support** (`folia-supported: true`): a grave belongs to the region that owns its tombstone (the global thread while its chunk isn't loaded) and is only changed there; everything that touches a player runs on that player's thread; files and the network run async. Only the region-aware schedulers are used.
- Items for a player in another region (a staff restore, `/grave open` from afar) leave the grave first and come back if they can't arrive. New messages: `grave.too-far`, `grave.busy`, `staff.receiver-left`, `history.receiver-left`.
- Shared `Threads` class, and `Sounds.MILESTONE`, `COMMUNITY_GOAL` and `HOVER` (shared with the other plugins).

### Changed
- **Chat colours: the o-net raspberry palette** (decided 24 Dec 2026), the same as the o-net website's dark mode: `<primary>` #F2798F, `<hl>` #EAEBEF (white), `<success>` #74D3B3, `<error>` #FFA474, `<warn>` #F2C14E, `<muted>` #909298, base text #BABDC6; `<separator>` stays #555555. Shared class `Palette` changed; the new shared `PaletteColoursTest` checks it against a copy of the website's `colours.json` (`src/test/resources/kit/`). Language files are unchanged.
- `/grave reload` and storage switches no longer pause the server while a database connects: the new storage is opened in the background while the old one keeps working (the same storage type, e.g. other MySQL settings, is closed first and locked until then), then takes over on the global thread, and the old one finishes its queued writes and closes in the background. The answer comes once the graves from the new storage are in (before, it could report "a migration is running" while they were still being read). A migration can't start while a reload reconnects (new message `storage.reconnecting`).
- A death only uses blocks of its own region for the grave (always the case on Paper).
- `/grave tp` to a grave in another region lands on top of the tombstone.
- `/grave reload` and storage switches read the graves in the background and swap them in on the global thread.
- `OpenDialogs` and `Diagnostics` updated to the shared Folia versions from oStats.
- Tests: MockBukkit 4.134.1 (4.118.0 can't load paper-api 26.3 build 273).
- CI boots a real Paper and a real Folia server with the plugin and runs `/grave` commands from the console; `./gradlew runFolia` starts a local Folia test server.
- `/grave status` reads the config problems and the shared `Lang` lists through volatile fields: status runs on the caller's thread (on Folia a region thread), reload on the global thread.

### Fixed
- Folia: stopping the server threw an error in `onDisable` ("Error occurred while disabling") when graves were shown. That skipped everything after it, including returning items that were on their way to a player and closing the storage, so writes queued in the last moments could be lost. The texts and stones are now only forgotten while the server stops (they are never saved, and Folia can't remove entities from its shutdown thread), and every step of `onDisable` runs on its own: one that fails is logged and the rest still runs.
- Folia: items on their way to a player that came back into their grave (the player left, the inventory was full, the server stopped) while a migration or a reload paused writes, or while the storage reconnected, were only put back in memory and lost on the next restart or reload. Such saves are now remembered and done as soon as writes are allowed again, with the grave's state at that moment. A reload keeps that newer state (writes stay paused until the graves are swapped in), and "switch now" after a migration gets it for the graves whose items came back during the migration; other changes between the end of a migration and the switch are not carried over (README). Data a migration put into the active storage is never written over, also when reconnecting failed in between. Graves finished while the storage reconnects are no longer written back after the reload (they could come back empty). The loot log and a restore from the history no longer write while writes are paused (they threw while the storage reconnected). On stop, remembered graves are saved only when that is safe (never during a migration, before its replaced data was loaded, or when the next start uses another storage, also after a change of `storage.type` by hand); otherwise everything they hold is logged as `GRAVE_NOT_SAVED` for staff.
- The text over a grave now changes for players when only its values change, so the time left counts down and a new owner name shows. The server compared the texts before filling in their values, so it saw no change and sent nothing.

## [1.2.0] - 2026-11-01

Supported: Paper 26.3, Java 25. Optional: CoreProtect 24.0+ (API 12).

### Added
- Logging of every grave action with who did it (the player, or `#oGraves` for the console and
  automatic actions), in up to three places, each with its own switch:
  - CoreProtect (`logging.coreprotect`): tombstones built as the player who died, taken away as
    whoever emptied, restored or removed them (`#oGraves` on expiry), looting as a click on the grave.
  - Daily log files `logs/YYYY-MM-DD.log` (`logging.files`), one line per action: `GRAVE_CREATED`,
    `GRAVE_NOT_CREATED` (with the dropped items), `GRAVE_LOOTED`, `GRAVE_EXPIRED`, `GRAVE_RESTORED`
    (with items dropped at the receiver's feet), `GRAVE_REMOVED`, `GRAVE_EXTENDED`, `GRAVE_TRUSTED`,
    `GRAVE_UNTRUSTED`, `GRAVE_REBUILT`.
  - The grave history (`logging.history`): the loot log and finished graves.
- `logging.keep-days`: deletes log files, loot entries and finished graves older than that (0 = forever).
- Every grave keeps a snapshot of what it held at death.
- `/grave history <player> [page]` (`ograves.admin.history`): all graves of a player, also looted,
  restored and removed ones, with location, time, contents and who finished them, and a Restore button.
- `/grave restore` also takes the full id of a finished grave and gives its items again from the
  snapshot, after a confirmation.
- Status: a Logging line (CoreProtect, files, history, retention); Dependencies lists CoreProtect.

### Changed
- Emptied, restored and removed graves stay in the storage as history instead of being deleted
  (`logging.history: false` restores the old behaviour).
- `integrations.coreprotect` is now `logging.coreprotect`; `config.yml` is migrated to version 2.
- Storage schema/format 2 (upgraded automatically after a backup).
- CoreProtect is now a compile-time optional dependency (needs CoreProtect 24.0+ instead of API 10).
- Removal confirmations no longer say the items are deleted "for good".

### Removed
- The Integrations status line (replaced by Logging).

## [1.1.1] - 2026-10-23

Supported: Paper 26.3, Java 25.

### Fixed
- `headstone` style: the stone was turned the wrong way, so the engraving was on the back of the
  head. Existing graves are fixed when their chunk loads (the stone is never saved).

## [1.1.0] - 2026-10-23

Supported: Paper 26.3, Java 25.

### Added
- New tombstone style `headstone`: a carved, mossy headstone with the owner's name engraved (names
  longer than 10 characters get *RIP*, lang key `ograves.tombstone.engraving`) and the player head
  on top. Built from display entities around an invisible barrier block, so it needs no resource pack
  and is solid, clickable and protected like the other styles.

### Changed
- `headstone` is the default style for new installs. Existing configs keep their `tombstone.style`,
  and every grave keeps the style it was created with.

## [1.0.0] - 2026-10-23

Supported: Paper 26.3, Java 25.

### Added
- A grave when a player dies with items: a tombstone block (wall or top slab, configurable) with the
  player's head, placed near the death spot. The blocks it replaces are restored when it goes away;
  containers, shops, other graves, beds, doors and block entities are never replaced.
- No grave on void deaths, with keepInventory, or when only experience would be stored.
- Floating text with the owner's name and the time left.
- Right-click gives everything back into the original slots (armour is equipped for the owner);
  sneak + right-click opens a paged item menu.
- The vanilla amount of experience is stored and given to whoever takes the first item.
- Sharing per grave: `/grave trust [player] [grave]` (a player picker opens when no name is given),
  `/grave untrust`.
- Graves expire after 3 hours of real time (configurable) with a warning 15 minutes before; expired
  graves are kept for staff to restore.
- Death message with the coordinates and `/grave list`.
- Notifications for the owner (looted by a trusted player, expiring soon, expired, restored by staff),
  delivered on join when they were offline.
- Staff tools: `/grave inspect`, `list player|near|expired`, `tp`, `open`, `restore`, `extend`,
  `remove`, `purge`, `cleanup`, `log`.
- Tombstones can't be broken, pushed, flooded, burnt or blown up.
- Optional CoreProtect logging as `#ograves`.
- Storage in SQLite (default), YAML or MySQL/MariaDB, with `/grave storage migrate`.
- `/grave status` health checks, `/grave reload`, English and German messages.
