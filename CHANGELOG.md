# Changelog

All notable changes to oGraves. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
versions follow [Semantic Versioning](https://semver.org/).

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
