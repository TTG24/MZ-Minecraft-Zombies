# MZ-Minecraft-Zombies

**MinecraftZombies**: round-based zombie survival for Paper/Purpur servers, inspired by Call of Duty Zombies.
Players hold barriers, buy doors and weapons, hit the mystery box and survive as long as they can.

A fork of [Call of Minecraft: Zombies](https://github.com/TheTurkeyDev/Call_Of_Minecraft-Zombies) by TurkeyDev
(MIT License). Changes per version are in [RELEASE_NOTES.md](RELEASE_NOTES.md), and the jars are on the
[releases page](https://github.com/TTG24/MZ-Minecraft-Zombies/releases).

## Features

- **Zombie AI.** Arena zombies and hellhounds use MZ's own route planner: they pick barriers past opened doors,
  hold at a barrier until it breaks, and never hit through fences, walls or slabs. A zombie with no route to its player
  goes room to room through open doors, or for a window into the player's area.
- **Crawlers, grenades and gore.** Grenades can blow a zombie's legs off and leave it crawling. Players start with
  4 grenades and get 2 more each round (of the kind they have: grenades, Monkey Bombs or Molotovs). Monkey Bombs draw
  every zombie to them; a Molotov leaves a pool of fire that burns zombies.
- **COD-style guns.** Shots from the hip spread in a cone (wider for heavier guns); aimed (sneaking, or aiming down the
  sights with the client mod) they go where you look. Semi-automatic pistols fire as fast as you click; burst guns fire
  evenly spaced bursts with a short pause between. The Ray Gun and Wunderwaffe are always on target.
- **COD-style economy.** Points for barrier repairs and kills (knife 130, headshot 100, body 60, configurable),
  doors, perks, Pack-a-Punch and a mystery box.
- **Press F to interact.** Doors, barriers, power switches, mystery boxes, perk machines and Pack-a-Punch work from
  up to 3 blocks away with Swap Item With Offhand, and show an on-screen prompt. Game signs are optional.
- **Menus and accessibility.** `/z` opens a clickable menu (`/z admin` for staff) that shows only the commands you
  may use. `/z access` offers hold-or-toggle barrier repair and a teammate glow in a colour you pick.
- **Many matches per map.** One arena can run several independent copies at once, plus private solo copies.
- **Quality of life.** A 5-minute rejoin window, a game-over leaderboard, round music, configurable signs and
  sounds, and daily backups.

## Requirements

| | |
|---|---|
| Server | **Paper** or a fork such as **Purpur**, Minecraft 26.3 |
| Java | 25 |
| Optional | [FastAsyncWorldEdit](https://www.spigotmc.org/resources/fastasyncworldedit.13932/) (or WorldEdit) for arena copies, WorldGuard for arena regions, Vault, PlaceholderAPI |
| Recommended | [BlockBlocker](https://github.com/TTG24/BlockBlocker) for barrier collision, and the [MZ-Movement](https://github.com/TTG24/MZ-Movement) client mod for players |

## Installation

1. Download `MinecraftZombies-<version>.jar` from the [releases page](https://github.com/TTG24/MZ-Minecraft-Zombies/releases).
2. Put it in `plugins/` (keep only one MinecraftZombies jar) and restart the server.
3. Edit `plugins/MinecraftZombies/config.yml` if needed, then run `/z reload` between games. A reload ends
   games that are running.

### Configuration

`config.yml` describes every setting above it, grouped by topic. Upgrading never loses your settings. On startup and
`/z reload`, an existing config (including one from the original COMZombies plugin) is put into the current layout:
every value you set is kept, new settings are added, and settings this version doesn't use are kept with a note. A
copy of the old file goes to `config-backups/` first. A config with a YAML mistake is never overwritten; the
defaults are used until it is fixed.

## Commands

`/zombies` has the aliases `/z`, `/zo` and `/zom`. Run `/z` for the clickable menu or `/z help` for the full list.

| Command | What it does |
|---|---|
| `/z join <arena>` | Join a match (also from a join sign) |
| `/z solo <arena>` | Play a private one-player copy of an arena |
| `/z leave` / `/z rejoin` | Leave a match / get back into it within 5 minutes |
| `/z spectate <arena>` | Watch a match |
| `/z access` | Accessibility options |
| `/z leaderboard` | Lifetime stats |
| `/z admin` | Staff menu |
| `/z createarena <name>` | Create an arena, then follow the chat prompts |
| `/z adddoor`, `/z addbarrier`, `/z editspawns` | Set up doors, barriers and zombie spawns |
| `/z roomadd` (`ar`), `/z editroom` (`er`), `/z rooms` (`sr`), `/z roomspawns` (`rs`), `/z roomremove` (`rr`), `/z renameroom` (`rn`) | Rooms: zombies spawn where they can reach the player |
| `/z showall` | Outline everything set up in an arena |
| `/z instances <arena> <count>` | Run several copies of one arena |
| `/z setregion <arena> <regionId>` | Link a WorldGuard region as the arena's shape |
| `/z start` / `/z end <arena>` | Force a match to start / end |

## Setting up an arena

1. `/z createarena <name>` and follow the prompts. Only the game warp (`gw`) and spectator warp (`sw`) are
   required. Without a lobby warp (`lw`), the match starts as soon as enough players join, with a 3-second spawn
   freeze.
2. Add doors and barriers. Select the blocks, type `done`, select their spawn points, type `done` again, then enter
   the price (`POWER:PRICE` for powered doors) or the repair reward. No signs are needed.
3. Place machines (power switch, perks, mystery box, Pack-a-Punch) with the usual game signs. Signs can be hidden
   afterwards with `/z signs`, and the machines keep working with F. A Pack-a-Punch can instead be two enchanting
   tables placed side by side: it gets its own model, facing the side you stood on, and `/z pap price <points>` sets
   its price.
4. Optional, for maps with separate areas (for example two player starts that a door splits): draw rooms. See
   [Rooms](#rooms).
5. Check everything with `/z showall`, then `/z enable <arena>`.

### Rooms

Without rooms, zombies spawn at the open spawns nearest to a player. On a map where one area sits right next to another
that is shut off, they can spawn on the wrong side and never reach anyone. Rooms fix that: while a player is in a room,
their zombies only come from that room's spawns and the spawns of rooms joined to it by an **open** door.

- `/z roomadd [arena] <name>`: with the wooden sword, left-click the floor at each corner, in order around the room.
  Right-click takes the last corner back. Clicking a block straight above the last corner sets the ceiling. Two corners
  make a box. Or make a `//sel poly` (or box) selection with WorldEdit/FAWE and type `we`. Type `part` to add another
  shape to the same room (an upper floor, an odd corner), `y <min> <max>` to type the height, then `done`.
  Alias: `/z ar`.
- `/z editroom [arena] <name>` (alias `/z er`) opens a room's parts again. `parts` lists them, `edit <n>` reopens a
  part's corners (right-click a corner to take it out), `delete <n>` removes a part, and
  `expand|contract <blocks> up|down [n|all]` raises or lowers its top (up) or bottom (down). This also works while
  drawing. Nothing changes until `done`.
- Standing in a room, you can leave its name out: `/z er`, `/z rs` and `/z rr` work on the room you're in (`/z rr`
  asks you to run it again to confirm).
- `/z renameroom [arena] [name] <new name>` (alias `/z rn`) renames a room and keeps its shape and spawns. With one
  name it renames the room you're in.
- A room's spawns are worked out automatically: the spawns of every barrier in or touching its outline, plus any spawn
  inside it. Pick them by hand with `/z roomspawns [arena] <name>` (click spawns, then `done`; `auto` goes back).
- A door joins two rooms when its blocks touch both outlines. Draw one room per walled-off area, and make one open
  area a single room (use parts), because only doors join rooms.
- A spawn or barrier in a room that a player can reach is in use even if a door still lists it as behind it, so a
  second start behind a closed door gets its zombies.
- `/z rooms` lists each room's barriers, spawns and doors, says which room you're in, and outlines them.
- Where rooms overlap, a player standing there is in all of them, so zombies come from each. With a name left out,
  `/z er`, `/z rs` and `/z rr` ask which one you mean.
- A player between rooms (in a doorway) counts as being in the last room they were in. A player who has never been in
  a room, or whose rooms have no spawns, gets zombies as before. `spawnNearestCount` and `farSpawnChance` still
  apply, within the reachable rooms.

Prompts and messages are set under `config.interaction`, `config.doorProximity` and `config.barrierProximity`.
They use `&` colour codes and placeholders such as `{key}`, `{price}` and `{missing}`. Set a message to `''` to
hide it.

### Power-ups

Zombies drop power-ups by World at War's rules. A kill has a 3% chance, and a drop also comes due each time the
players' points earned together pass the next mark (2000 at first, the gap growing by 14% each time). There's no limit a
round (`maxPerRound` can set one). Drops go round a shuffled list of the arena's power-ups and only appear inside a room (anywhere, if the arena
has no rooms). The numbers are under `gameSettings.powerUps` in `config.yml`.

A drop floats as a gold model (from the server pack) with a red glow, spinning and drifting. It stays 15 seconds, then
blinks faster and faster until it's gone at 26.5 seconds. Walk into it to pick it up. Picking up an Insta-Kill or Double
Points that is already running starts its timer again. Max Ammo fills every gun's magazine as well as its spare ammo
(an arena can turn the magazine off with `"max_ammo_fills_clip": false` in its settings in `arenas.json`). A Nuke kills
every zombie out and pays each player 400; a Carpenter repairs every barrier and pays each player 200 (both doubled
during Double Points, which also doubles kill, hit and repair points). Players with the client mod see the running ones
as icons just above the stamina bar; everyone else gets a boss bar for each.

With the server pack, each power-up has its own pickup sound (`mz:powerup_grab_<type>`) and an announcer calls it out
(`mz:announcer_<type>`), and a Nuke flashes the screen white. Without the pack, players hear the old vanilla sound and
get no flash. The announcer is made by `resourcepack/make_announcer.py` (Piper TTS, then processed into a ghostly
voice). The pickup sounds were made with Stable Audio Open and prepared by the scripts in `resourcepack/ai/`.
`tools/soundboard/make_soundboard.py` builds a local page that plays every sound in the packs, with volume sliders.

`/z debug powerup <type|all>` drops power-ups in front of you to test them (in a game that has started).

## Several matches on one map

`/z instances Hospital 3` followed by a restart or `/z reload` prepares three independent copies of the arena
(`Hospital~1`, `Hospital~2`, ...). Players still use `/z join Hospital`, and busy copies queue players in join
order. The original arena becomes the template you edit, and changes are applied on the next reload.

- Needs FastAsyncWorldEdit (recommended) or WorldEdit. Each copy is a void world holding only the arena's
  two-corner box at its original coordinates, so keep every warp, spawn, door and machine inside that box.
- Copies are kept ready on demand (4 ready plus 1 spare) and pasted in slices so the server doesn't freeze. The
  size limit is `config.instances.maxCopyBlocks` (default 5,000,000 blocks).
- With WorldGuard, each copy gets the template world's regions, so a linked region still controls the arena's
  shape.
- `mz_instance_*` world folders belong to the plugin and are rebuilt as needed. Set the count to `0` and reload
  to remove them.

## Building

```
./gradlew build        # .\gradlew.bat build on Windows
```

The jar is written to `Core/build/libs`. Gradle runs on JDK 21 and compiles with a Java 25 toolchain, which it
downloads automatically if it isn't installed.

## Related projects

- [BlockBlocker](https://github.com/TTG24/BlockBlocker): server plugin for invisible barriers that block players and mobs.
- [MZ-Movement](https://github.com/TTG24/MZ-Movement): the Fabric client mod (tactical movement, zombie animations, crawlers, gore).

## Credits and license

Based on [Call of Minecraft: Zombies](https://github.com/TheTurkeyDev/Call_Of_Minecraft-Zombies) by TurkeyDev,
released under the MIT License. Contributions are welcome: open a pull request, and keep to the style of the
surrounding code.
