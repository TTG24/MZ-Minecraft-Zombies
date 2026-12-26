# MinecraftZombies 1.14.31

For Paper 26.4 and 26.4.1. Goes with MZ-Movement 1.11.22 and MZMovementPlugin 0.4.18.

## New since 1.14.30

- **Names stay put.** For players without the mod, single letters of colour-gradient names could jump to the top left of the screen and shake there. The no-mod HUD's resource pack took them for its own text. It now goes by a mark no name can have.

Update the plugin and the no-mod HUD pack (`tools/hud_pack`) together: the new HUD needs the new pack, and the other way round.

# MinecraftZombies 1.14.30

For Paper 26.4 and 26.4.1. Goes with MZ-Movement 1.11.21 and MZMovementPlugin 0.4.17.

## New since 1.14.29

- **Loose change under the perk machines.** Go prone at a perk machine to find 10 points. Without the mod, sneak at it instead. Each player can search each machine once per match.
- **The HUD for players without the mod works on Minecraft 26.4 and 26.4.1.** Its resource pack (`tools/hud_pack`) now carries a text shader for 26.4 next to the one for 26.3. Before, 26.4 players without the mod got no zombies HUD.

# MinecraftZombies 1.14.29

For Paper 26.4. The server resource pack supplies the weapon models and textures separately from the plugin JAR.

## New since 1.14.26

- All 46 guns have smoother contours and 512 × 512 textures, including Pack-a-Punch finishes. Look for checkered grips, slide serrations, wood grain and distinct metal finishes.
- The knife has a finer taper and a larger first-person model. Its handle stays centered in either hand.
- Switching weapons cancels an unfinished reload. Shot and reload messages identify the original gun so animations can finish on the correct weapon.
- Arena instances generate in the void again on Paper 26.4.

# MinecraftZombies 1.14.26

The knife's hit sound lands with the blade, knife clashes lose their rumble, and the server starts up without the
long lag spikes.

Goes with MZ-Movement 1.11.2 and MZMovementPlugin 0.4.16.

## New since 1.14.24

- **Knife hits sound on time.** The wet cut of a knife hit used to come up to half a second after the blow (it sat
  late inside the sound). Every take now cuts right away, so you hear it as the blade connects.
- **Cleaner knife clashes.** One clash take was a low rumble with no blade in it; it is replaced, and another lost
  the faint noise in front of its clang.
- **Right materials on more blocks.** Bullet impacts and marks treat mud bricks as stone, hanging signs and shelves
  as wood, and roots, vines and small plants as soft.
- **Four new zombie looks** (a nurse, a woman in a coat and headscarf, a factory worker, a woman in a nightgown), for
  players with and without the mod, and the dragged-leg walks move both legs.
- **No startup lag.** Making the arena copies after a restart no longer runs on the server thread, so the first few
  minutes after a restart stay smooth.

# MinecraftZombies 1.14.24

The Carpenter rebuilds the barriers one by one, with the planks floating back into place, and repairs the bus too.
Barriers lose their damage cracks, more zombies at one barrier break it faster, and the bus's windows sound like
barriers.

Goes with MZ-Movement 1.8.33 and MZMovementPlugin 0.4.15.

## New since 1.14.19

- **The Carpenter rebuilds, one barrier at a time.** Instead of every barrier snapping whole at once, the damaged
  barriers and the bus's windows are repaired in random order, one a second. At each one the missing planks appear
  on the zombies' side, float up one after another in front of the window, then fly into place together. A dark
  hammering loop plays the whole time, and a closing thud ends it once the last barrier is done.
- **The Carpenter repairs the bus.** Its windows used to be left as they were; now they're boarded back up with the
  rest, the boards rising alongside the moving bus.
- **No damage cracks on barriers.** Zombies tearing at a barrier no longer paint the cracking texture over it; the
  boards coming off show the damage.
- **More zombies, faster break.** One zombie still takes a board off every 3 seconds; two take one every 1.5
  seconds, and three or more every second.
- **Bus windows sound like barriers.** Boarding up a bus window plays only the new plank sound (the old repair slams
  are gone), with the low repair hum underneath while you work, following the bus as it drives.

# MinecraftZombies 1.14.19

Bullets have their own impact sounds on every material, cloth gets footsteps of its own, and hit and zombie movement
get cleaned up.

Goes with MZ-Movement 1.8.33 and MZMovementPlugin 0.4.15.

## New since 1.14.18

- **Bullet impact sounds.** A shot that hits a wall now plays that material's own impact: stone, metal, wood, glass,
  dirt, snow and wool, always matching the mark the hit leaves on the surface. The sounds arrive with the server's
  resource pack when you join.
- **Cloth footsteps.** Walking and sprinting on wool blocks or carpets plays cloth footsteps of its own; crawling on
  them keeps the generic crawl. Glass footsteps also settled on one clean crunch instead of a mix of takes.
- **One grunt per hit.** A zombie hit used to double its grunt — the vanilla hurt packet on top of ours. Every hit
  now gets exactly one grunt, and the mod drops the vanilla sounds that doubled up (MZ-Movement 1.8.33).
- **Zombies stop spinning on the spot** when they walk past a player.
- **Landing sounds land.** Falls of a block or more now play the landing sound of the surface you hit (the condition
  was inverted, so real landings were the only ones skipped).

# MinecraftZombies 1.14.18

Players without the mod get the whole zombies HUD, Double Tap and Speed Cola do what they should, buying, doors,
teleporters, barriers, falls and burns have their own sounds, and the Executioner fires like a shotgun.

Goes with MZ-Movement 1.8.31, MZMovementPlugin 0.4.9 and BlockBlocker 1.2.0.

## New since 1.14.11
- **The zombies HUD without the mod.** Players without MZ-Movement now get most of the mod's game HUD, drawn by the
  server's resource pack: the weapon card (the gun's name, clip and reserve, the rounds in the clip, the reload's
  progress, a shimmer when Pack-a-Punched), RELOAD / LOW AMMO / NO AMMO under the crosshair, the round tally
  bottom-left (round 1 big in the middle, the old round blinking out) with the zombies left beside it, the perks as
  tiles with their bottles on the same row, the power-ups above the hotbar with their time left, the teleporter link
  countdown top-left, up to 7 teammates, points popups floating off, and a face that gets bloodier as they're hurt.
  Getting hit brings blood to the screen's edges with a red flash and a shake, low health adds a heartbeat and
  interference, and while burning (fire or lava) flames flicker round the edges and fade out after. Players who see
  it get no sidebar, no "Round N" titles and no power-up boss bars, since the HUD shows all of that.
- **Double Tap and Speed Cola fixed.** Speed Cola sped up firing and Double Tap did nothing. Now, as in Black Ops,
  Double Tap makes guns fire faster and Speed Cola halves the reload time (the mod's reload animation is told the
  shorter time too).
- **No more zombies stuck at a broken window.** A zombie that stopped a little to the side of a broken barrier's
  opening could stand there for good, never climbing in. It now climbs in from beside the opening, and one still
  waiting at its window after a second and a half climbs in anyway from where it stands.
- **New sounds.** Buying a gun or its ammo off the wall plays a till's ka-ching with the gun racked. Trying to buy
  anything without the points, or with the power off, plays a "can't buy" sound. Teleporting plays a new sound where
  you leave and where you arrive, and linking a teleporter at the mainframe has its own. Turning the power on has a
  new sound. Every gun has a dry-fire click when empty (the Ray Gun and Wunderwaffe keep their own), and aiming in
  and out has sounds for players with the mod. A plank going back on a barrier or the bus plays a nailed-board
  sound, from the middle of the window. Falls (small and big) and fire damage replace Minecraft's player sounds, and
  lava damage in a game plays its own sizzle. The sounds are in the server's resource pack and arrive when you join.
- **Doors open with debris clearing away.** Opening a door (buying it, the power, linking the teleporters) plays one
  of four takes of a blocked doorway clearing, instead of a wooden door's creak. It plays from the middle of each
  doorway the door has, so a door made of two gaps far apart no longer sounds from the wall between them, and the
  purchase till plays quieter for doors so it doesn't drown the door out.
- **The Executioner is a shotgun.** The Executioner (and its Pack-a-Punched Voice of Justice) fires 7 pellets with
  the shotguns' spread, its damage split over them. Any gun's pellet count can be set with `pellets` in guns.json
  (shotguns default to 7, everything else to 1).
- **Bus windows repair at the normal pace.** The bus's windows are boarded up the way barriers are repaired: F starts
  it, a board goes on each second, F again stops, and holding to repair works. Before, every press put a board back,
  so mashing F boarded a window up at once.
- **Knife sounds right away.** The knife's slash, clang or swing through the air plays on the tick of the swing.
  Before, for players with the mod it waited for their client's answer, and the swing at nothing came two ticks late.
- **Power-up pickup sprites.** Picking up a power-up leaves its sprite (a mushroom cloud, a skull, x2, a burst of
  rounds, a hammer, a burning $) popping up, rising and fading out over two seconds where it was picked up, for every
  player with the server pack. `config.gameSettings.powerUps.pickupSprite: false` turns it off.
- **The knife has a model.** The knife is now a bowie knife from the guns pack instead of an end rod. In the guns
  pack, pistols, the S12 and the M1 Garand take their whole magazine out in a reload, a few rifles' trigger guards no
  longer leave stubs in the empty magazine well, and a frag grenade on the ground is big enough to see.

# MinecraftZombies 1.14.11

Max Ammo fills your gun all the way, guns and the knife sound like they're being handled, and the server's sounds are
remade: fleshier zombies, and footsteps that change with the ground you're on.

Goes with MZ-Movement 1.8.23, MZMovementPlugin 0.4.8 and BlockBlocker 1.2.0.

## New since 1.14.10
- **Max Ammo fills the magazine too.** It refills both the loaded magazine and the reserve, to the sizes of the gun as
  it is now, so a Pack-a-Punched gun gets its bigger magazine and reserve. Before, the reserve was refilled to the
  unpunched gun's size, and the loaded magazine only with `max_ammo_fills_clip` on (that setting is no longer used).
- **Drawing and holstering guns.** Switching to a gun plays a draw sound, and switching away from one plays a holster
  sound.
- **The knife hits what it hits.** A swing that hits a wall clangs off it, with the block's own sound under the clang
  (stone, wood, metal and so on). A swing that hits a zombie slashes flesh. Only a swing at nothing makes the whoosh.
- **New sounds.** Zombie steps, moans, hurt and death sounds are wetter and fleshier, a headshot is a skull pop with a
  thump, and Minecraft's own zombie moans, hurt and death sounds are replaced by the same set. Denizens, the knife,
  diving, crouching, going prone and standing up have new sounds too. Each sound has several takes and plays at a
  slightly different pitch each time, so it doesn't repeat the same way. The sounds are in the server's resource pack
  and arrive when you join.
- **Footsteps (with MZMovementPlugin 0.4.8).** Players' steps play once per stride, in time with MZ-Movement's camera
  bob, and sound like what they're walking on: stone, dirt, grass, gravel, sand, snow, wood or metal. Walking,
  sprinting, crouch-walking and crawling each have their own pace.
- **Fixes.** Highlight loops (doors, spawns, barriers and the like) restart cleanly and stop when their game ends.
  Setting the wave by command jumps straight to it instead of starting every round on the way. Tab completion gives no
  arena names or other hints for a command the player isn't allowed to use, and commands no longer print the usage
  line after they've already answered. A player's help page state is dropped when they leave.

# MinecraftZombies 1.14.10

A Black Ops style player panel, zombies that come from near the players on Tranzit, smarter zombies at the bus,
denizens that slink back into the ground, and zombies no longer jammed in doorways.

Goes with MZ-Movement 1.8.21, MZMovementPlugin 0.4.6, BlockBlocker 1.2.0 and the server's zombie models of the same day.

## New since 1.14.5
- **Zombies no longer circle the bus for nothing.** A zombie near the bus that made no headway for two seconds (held
  up for any reason, even right next to its player) was sent off round the bus to its nearest corner, and from there to
  the next. Now that detour is only taken when the bus really stands between the zombie and where it's going, and it
  is dropped as soon as the bus isn't in the way any more.
- **Bus windows only for players in the bus.** Zombies go for (and hang on at) the bus's windows, or its open doors,
  only when the player they're after is inside the bus or up on its roof. A player standing beside it, on its step or
  its ladder, is hunted on foot like anywhere else, even past a window, and can be clawed there. Before, anyone
  counting as "on the bus" (step and ladder included) sent every nearby zombie onto the windows.
- **Denizens go back into the ground.** Once the player a denizen is after leaves fog of `minFogDensity` (5) or more,
  it screeches, runs off away from them (towards thick fog if there is any that way), and digs itself into the ground
  with dirt flying. The same when it has been out of the fog itself for `leaveSeconds`, or its player goes down. One on
  a player's head still rides them until it's knocked off.
- **Zombies don't block each other.** A match's zombies, hellhounds and denizens pass through each other, so two can
  no longer jam a one-block doorway; players still bump into them and can't walk through. They share a team on the
  main scoreboard (`mz_zombies`) that only collides with other teams. `zombiesCollide: true` brings the old pushing
  back.
- **Spawns near the players.** A zombie spawns at one of the open spawns nearest a player as before, but only ones
  within `spawnMaxDistance` blocks (48; the nearest one if none is). The `farSpawnChance` spawns, which could be any
  spawn on the map, now come from within twice that. On tzit (235 spawns over about 400 by 580 blocks) almost a third
  of the zombies used to spawn 100 to 600 blocks away from everyone; now none spawn further than about 100.
- **Stray zombies catch up.** A zombie further than `strayDistance` blocks (64) from every player for `straySeconds`
  (8), for example one left behind when the players ride the bus away, rises again at a spawn near the nearest player.
  Only when that spawn is nearer the player than the zombie; not denizens. `strayDistance: 0` turns it off.
- **Player panel without the mod.** Players without MZ-Movement get the bottom-right panel too, drawn by the
  server's resource pack (the new nomod-hud pack, sent only to players without the mod): their face from their skin,
  their points with a "+50" as they change, a segmented health bar that leaves the lost part pale for a moment and
  beats when low, and their teammates' faces, names and points above it (downed blinking red, dead grey). On a narrow
  screen it moves up above the hotbar. It is the title of an invisible boss bar that the pack's text shader moves to
  the corner; other boss bars (power-ups) show below it as before. The mod's own 3D panel is unchanged.
- **Zombies go round BlockBlocker's barriers.** The two plugins load each other, so MinecraftZombies often started
  first, looked for BlockBlocker once before it was enabled and never looked again: its route planner saw none of the
  barriers. Zombies walked their routes onto railings and into the barriers' walls, jumped up on top of iron-bar
  rails, and got stuck on the rail just inside a window. It now looks again until BlockBlocker is up.
- **A barrier over a railing is a wall, not a ledge.** The top of a thin barrier piece (the shape of a railing's bars
  carried up above them) is never somewhere a zombie plans to stand; one pushed up there is put back down beside it.
  Solid barriers can still be stood on, as before.
- **Player panel for the mod.** The player's own points and every teammate's (name, points, downed or dead) are sent
  to MZ-Movement for its bottom-right panel.

# MinecraftZombies 1.14.5

Barriers rebuilt: the fence stays, the gap over it is boarded up, and zombies climb in over it. Every gun has its own
sound, its own handling sounds and its own texture.

Goes with MZ-Movement 1.8.18, and the guns pack and the server's zombie models of the same day (players without the mod
see the climbs on the BetterModel zombies and hear the guns from the pack).

## New since 1.13.3
- **Barriers: the fence below, the boards above.** The bus's planks are gone from the arena's barriers (they hung over
  the whole two-block opening, the lowest down on the ground). The fence (or bars) in a window's bottom block stays as
  it is, and the gap over it is boarded up on the zombies' side with six boards of the fence's own wood (dark oak,
  spruce...): two nailed upright, one each side of the middle, and four across, reaching past the gap's sides into the
  walls, each a little crooked, spread over its height. The layout is random for every barrier, every match. Each hit
  the zombies land tears a board off (the last one nailed on first), which drops to the floor on their side; each repair
  puts one back. The boards are plain blocks (block displays), seen the same with or without the mod or the resource
  pack, and boards that went missing when their part of the arena was unloaded are put back when it loads again.
- **Zombies climb in over the fence.** Broken through, a barrier's fence stays, and a zombie gets in over it side on,
  one of three ways: a hand on the rail, leaning away from the window, a leg swung up and over sideways; ducking under
  the window's top as its weight goes over; the other leg carried round over the rail as it turns to face in; then
  straight at the players. One leads with the right leg, one with the left, one is quicker and wilder (a hop up, the
  free arm clawing, a stumble as it lands). A sprinter still running in dives over instead, hands planted on the rail,
  knees tucked, and lands running. The server moves them along the animation's path as it plays; two can come over
  side by side in a wide window. Players can no longer walk out through a broken window.
- **Every gun sounds like itself.** Each gun's shot is its own, AI-made (Stable Audio Open) from a prompt for that gun:
  its calibre, action, era and character, with a light blocky crunch; before, all guns of a kind shared the same few
  takes. The Ray Gun is an eerie warbling void zap, the Wunderwaffe crackling high-voltage arcs over a low thump, and
  their Pack-a-Punched versions their own.
- **Each gun's own handling sounds.** Magazine out and in, charging handle or slide, bolt, pump, shells, break-action,
  cylinder, its inspect and its empty click: every gun its own set, none louder than the rest.
- **Reload sounds without the mod.** Players without MZ-Movement hear the reload, the bolt or pump worked between shots
  and a gun being picked up, at the moments the mod plays them.
- **Out of ammo, the gun clicks empty.** Its own dry fire instead of the menu button click, for everyone near.
- **Each gun its own texture.** AI-made (SDXL) per gun and material: wood grain along the stock, worn bluing with bare
  metal showing on the edges, stippled polymer, laid face by face on the gun's own sheet with Minecraft-style shading
  (the guns pack; the Pack-a-Punch camo over the same detail).
- `gameSettings.barrierFences` (replaces `barrierPlanks`): false shows the barriers as before (their blocks go when
  broken and zombies walk through). Barriers with no fence, wall, bars or pane in them, or no zombie side set, work as
  before.

# MinecraftZombies 1.13.3

## Fixed since 1.13.2
- **The Pack-a-Punched Ray Gun leaves red scorch marks.** Its bolt was red but the burn it left on walls and floors was
  the plain Ray Gun's green; with MZ-Movement 1.8.12 it is red now. (Older mods draw it as a bullet hole.)

# MinecraftZombies 1.13.2

A bus that drives players round the arena on a route of its own, and a Pack-a-Punch machine with its own model, made
from two enchanting tables, that takes the gun in, works its dark magic on it and hands it back.

Goes with MZ-Movement 1.8.11 and MZMovementPlugin 0.4.5 (players without the mod ride the bus in its seats and see
everything else through the server's models).

## New since 1.9.8
- **The bus.** An arena can have a bus route: points the bus drives through in order (round and back to the first),
  some of them stops. In a match the bus waits at the first stop. A player on it (or at its door) starts it with F: it
  honks, pulls away, speeds up, slows for bends and stops at the next stop with its front door at the stop's point. F at
  any of its other stops calls it there (it comes straight there, past the others). It is driven for real along the
  route: it follows the ground under each wheel (up ramps and steps, tilting as it goes), rides on springs (it pitches
  as it brakes and pulls away, leans out on bends, bounces over bumps, shivers as it idles), its wheels turn and its
  front wheels steer. Zombies its front hits at `bus.killSpeed` (3.5 blocks a second) or more die, as killed by
  whoever started it; others it knocks aside. Players it hits are shoved aside (hurt `bus.hitDamage`, 4, by its front
  at speed). Players without the client mod ride in its seats: F at a door gets them on, sneaking gets them off at the
  nearest door. Players with MZ-Movement walk about in it as it drives, up its steps, on its roof (up the ladder
  at the back), and jump off it at its speed. The model (a rusty two-tone city bus, plated and barred, a plough on the
  front) and its sounds (the diesel engine following it, rising with its speed; starting up; the horn; the air brakes;
  hitting zombies) are in the guns and zombie-sounds packs. Settings: `bus.speed` (7 blocks a second), `acceleration`,
  `braking`, `cornering`, `departDelaySeconds`, `autoDepartSeconds` (0: only when a player starts it), `needsPower`,
  and its messages.
- **`/z bus [arena]`** lays the route out, standing on the road: `point` (a bend), `stop [name]` (where it waits),
  `insert`, `move` and `delete` (the nearest point), `rename <name>` (the nearest stop), `clear`, `show` (draws it),
  `test` (a bus on the route now, outside a match, to try it). Points must be inside the arena's corners. From the
  console: `/z bus <arena> test|go|status`.
- **Its doors open and shut.** Both doorways have folding doors (two leaves of two panels) that fold open half a
  second after it pulls in at a stop and swing shut a second before it pulls away, with a hiss of air and a thump. Shut,
  they are solid for players with the mod (no falling out of the doorway on the move), and players without it can't get
  on until they open again ("The bus's doors are shut").
- **Zombies against the bus.** No zombie (or denizen) walks through the bus any more: one inside it is put out at its
  side. While players are on it, zombies go for its four boarded-up windows instead of clawing through its walls: one
  that gets to a window hangs on there, carried along with the bus, and tears a board off every
  `bus.windowTearSeconds` (1.5); with all five gone it climbs in and goes for the players inside. Players on the bus
  board a window back up with F (a board a press, for the barrier repair's points). `bus.zombiesBoard: 0` stops them
  hanging on. Denizens never board.
- **Zombies at the bus, animated.** A zombie at a bus window hangs on by one hand on the sill and tears the planks off
  one at a time with the other, reaching to each plank where it is; the plank comes away as it yanks it. With the boards
  gone it climbs in through the window, moved along in step with its climbing animation. Inside, it shuffles at
  `bus.insideSpeed` (1.85 blocks a second, an ordinary zombie's walk less a fifth), however fast it ran to get there.
  (Players with MZ-Movement see the animations; players without it see them through MZMovementPlugin's models,
  which are in plugins/BetterModel/models.)
- **Zombies keep coming while you ride.** A player with the mod on the bus could, now and then for a moment, count as
  not on it (their position runs behind the bus by their ping): the zombies then hunted them on foot, found no way to
  them, were respawned, and their spawns were shut for a minute each, until none was left and no more came while they
  rode. A player now counts as on the bus for two seconds after they last were, and the bus remembers its places over
  more time.
- **Zombies round the bus, not into it.** The route planner and the push that keeps mobs out of the bus now go by the
  same outline (the planner went by its body, the push by a wider box: zombies routed along its side were pushed back
  off it every tick, and stood there). A zombie getting nowhere by the bus goes round it by its nearest end, and picks the
  window or door it can walk to soonest round the bus, not the nearest one as the crow flies (on its far side).
- **No dolphin dive on the bus.** Diving on the bus (MZMovementPlugin's sprint + shift dive, and the sneak + jump one) threw
  players out through its walls; neither dives there. (Riders are marked "mz_on_bus"; MZMovementPlugin 0.4.5 goes by it.)
- **Planks over the barriers.** The arena's barriers get the bus windows' planks in a match: five nailed across each
  one's opening on the zombies' side, each at its own height, tilt and overhang (random, different for each barrier).
  As zombies break a barrier a plank comes off each stage, falling away on their side, in an order of its own; repaired,
  they go back on. `gameSettings.barrierPlanks: false` turns them off.
- **Zombies use the bus's doors.** Zombies that broke into the bus get off at a door when no one is left on it: they
  walk to the nearest open door of the stopped bus and down its step (while it drives or its doors are shut they wait
  inside, and after 20 seconds are put out at a door anyway). They get on at open doors the same way.
- **Up onto the roof.** A player on the bus's roof is no longer out of reach: zombies come to its side under them and
  leap up (crouch, spring, catch the edge, haul themselves over: bus_leap, with MZ-Movement or the server's
  models), a few at a time, then shuffle after them up there at the same slow pace as inside, never falling off. With
  no one up there they jump down. Hanging on and climbing in are unchanged for players inside.
- **Zombies find their way onto the bus.** Their route planner walks round the bus (it is no blocks to the server: they
  planned straight through it to a window on its far side, were put out at whichever side was nearest, and went round
  and round). While the bus is stopped, its open doors are a way in too: a zombie at one walks up the step and in. Shut
  the doors to keep them to the windows.
- **No more being pushed out of the bus.** The server checks each move a player sends against the blocks alone (the
  bus is only displays to it): carried past something by the bus, a player with the mod was "moving wrongly" and put
  back, again and again, until they were out of the bus. Players with the mod on a bus now skip that check.
- **Over lava, not through it.** The bus drives on top of lava (it sank to the bottom of it: lava has no collision box).
- **Fog sprinters.** While the bus drives through Ambience fog at least `bus.sprintFogDensity` (5) thick with players
  on it, the match's zombies sprint, and `bus.chaserPercent` (25%) of them fast enough to catch it
  (`bus.chaserExtraSpeed`, 1 block a second over its top speed), so it's no safe haven. Ten seconds out of the fog
  they slow down again.
- **No fire on the bus.** Fire, lava and magma blocks don't hurt players in the bus (or a test drive's), nor set them
  alight: in a seat, or inside its body (between its walls, from under its floor to its roof). Clinging to its outside,
  its ladder or its roof doesn't count. Anyone hurt by fire or lava right by a bus anyway is logged with where they
  were. `/z bus <arena> status` from the console also shows the matches' buses.
- **Players work the doors.** While the bus waits at a stop (or before its doors shut as it leaves), sneak + F by a
  doorway (inside or out) opens or shuts that doorway's doors; F at a shut doorway opens it. They still open by
  themselves when it pulls in and shut before it pulls away.
- **The departure countdown, linked to a door.** `/z bus [arena] timer <seconds|off>`: the bus leaves each stop by
  itself after that long (the prompt shows "leaves in 4:32"). `/z bus [arena] link` (looking at an arena door, or by
  one) links that door: the countdown only starts once a linked door is opened in the match (as in TranZit), and runs at
  every stop after. Linking a door with no timer set sets it to 300 seconds. `link` again unlinks it, `link clear`
  unlinks them all. Players can still start the bus with F before the countdown is up. Test drives (/z bus test) count
  down without waiting for the door.
- **More of its sounds.** Stopped, it idles (the body shaking on the engine, ticking, creaking) over the engine;
  driving, the road roars under it (tyres, bumps, rattles, wind), louder the faster it goes. It honks now and then, every
  `bus.hornMinSeconds` to `bus.hornMaxSeconds` (10 to 20) at random; 0 turns that off.
- **`/z bus [arena] tool`** gives a bus route tool: left-click adds a point, right-click a stop (after the last point, on
  top of the block you look at, or where you stand looking at nothing), shift + left-click deletes the nearest point or
  stop. It breaks no blocks, and draws the route while you hold it.
- **Pack-a-Punch machine.** Place two enchanting tables side by side in an arena you are editing and they become a
  Pack-a-Punch, no sign needed. Everyone sees a machine model over them (two blocks wide and two tall, from the guns
  pack): a dark violet cabinet with a slot for the gun and two glowing eyes on top. Its front faces the side you stood
  on when you placed the second table. Players use it with F near either table, or by right-clicking it. The tables
  can't be used to enchant.
- **The gun goes through it.** Paying takes the gun out of the player's hands and into the machine's slot, and they
  crack their knuckles while it works (seen with MZ-Movement, heard by everyone; no changing weapon meanwhile).
  For `gameSettings.packAPunchSeconds` (2) the machine comes alive: its glow burns white, its head rises and looks
  about with blazing eyes inside a spinning ring of runes, a void swirls in the slot, glyphs fly into it and motes of
  light drift up. Then the gun comes back out Pack-a-Punched in a violet flash and hovers in front of the slot (lying
  sideways along it, as it went in) for
  `packAPunchTakeSeconds` (15): only its owner can take it (F or right-click). Over the last 4 seconds it drifts slowly
  back into the slot, and can be grabbed until it is in; then it is gone (`packAPunchLoseGun`: false keeps it out and
  hands it back anyway). Its own sounds for each part, in the
  server's zombie-sounds pack: the gun going in, the machine at work, the gun coming out, the knuckles.
- **Power levers.** Levers by a power switch (within `gameSettings.powerLeverRange`, 3 blocks, of a power sign, hidden
  or not) are thrown when the power comes on, flipped to their other position with a heavy clunk (a lever built up
  goes down), and go back as they were built when the match ends. Right-clicking one in a match turns the power on.
- **`/z pap`** for the machine you are looking at: `price <points>` changes its price, `turn` turns it round, `remove`
  takes it away (breaking a table does too). New machines cost `gameSettings.packAPunchPrice` (5000).
- **Existing Pack-a-Punch signs** right by a pair of enchanting tables become that machine on their own: it keeps the
  sign's price and faces the sign's side, and the sign is no longer needed.

## Fixed
- **The bus's model was turned away from the bus.** Its parts were turned by its heading twice (once when they were
  made, and again by every turn it took after, since a vehicle teleported turns its passengers with it), so it didn't
  face the way it drove and didn't line up with its doors, walls and floor for players with the mod. The model now
  rides a root that never turns, and the mod reads the bus's heading from a marker of its own.
- **`/z bus test` in an arena, with an arena called "test".** It showed the "test" arena's route instead of starting a
  test bus where you stand. A bare `/z bus <action>` now always means that action, in the arena you're in.
- **Smashed mystery boxes faced backwards.** The broken box shown where the mystery box isn't faced away from where
  its chest faced; it now faces the same way.

# MinecraftZombies 1.9.8

Denizens crawl out of the fog, the Nuke sets zombies alight, every power-up has its own spooky sounds, and fire, lava
and magma hurt.

## New since 1.8.7
- **Denizens.** Small, fast crawling fog creatures come out of thick fog at players standing in it (an Ambience fog area
  of density 5 or more; needs Ambience 1.8.0). One that reaches a player leaps onto their head and scratches at their
  face until they knock it off with three knife swings (shots pass it by). Only one can be on anyone at a time. They are
  extra to the round: not counted in the zombies left, no points, no power-ups. Settings under `denizens` in config.yml.
  Players see them with MZ-Movement 1.8.6, others with MZMovementPlugin 0.4.3.
- **The Nuke burns.** Every zombie out when a Nuke is picked up is set alight, the nearest to the players first. Each
  burns where it stands, screaming, then drops dead, charred.
- **Power-up sounds.** Each power-up hums its own dark loop while it lies on the ground, and has its own sound while it
  is in effect: Max Ammo and Carpenter once, Insta-Kill, Double Points and Fire Sale for their timer, the Nuke until its
  last zombie drops. The sound in effect waits until the announcer has called the power-up out. Volumes:
  `powerUps.humVolume` and `powerUps.activeVolume`. The sounds are in the server's zombie-sounds pack.
- **Fire, lava and magma hurt.** Players now take damage from them in arena copies (the arena worlds themselves can
  keep fire damage off for building): fire half a heart every half second, lava 2 hearts every 1.5 seconds, magma 1.5
  hearts every 1.1 seconds, the first hit as soon as they step in. Nothing burns before the match starts. Settings:
  `playerFireDamage`, `fireDamageHearts`, `lavaDamageHearts`, `magmaDamageHearts` and the matching `...DamageSeconds`.
- **Zombies wade at full speed.** Zombies and hellhounds no longer slow to a crawl in water and lava.

## Fixed
- **Zombies stuck on railings.** A zombie pushed into iron bars or another thin railing under a BlockBlocker barrier no
  longer jumps up onto it and gets stuck there, and one already up there climbs back down.
- **Sawed-off model.** Its stock was one big block; it is now a slim pistol grip like the double-barrel's (server gun
  pack, `tools/gun_models`).

# MinecraftZombies 1.8.7

Setup outlines keep up with you.

## New since 1.8.6
- **Faster outlines.** The outlines of barriers, doors, spawns, mystery boxes, rooms, links and the rest (in setup, edit
  and the show commands like `/z showall`) now update every tenth of a second instead of every half second. A block
  you select is outlined at once, and one you unselect loses its outline at once instead of after about two seconds.
  Barrier damage and doors opening change colour straight away too.

# MinecraftZombies 1.8.6

`/z showall` shows each barrier's zombie side.

## New since 1.8.5
- **Zombie sides in `/z showall`.** Like `/z barriers`, it now marks where zombies wait at each barrier with purple
  tiles, and outlines a barrier with no zombie side in white.

# MinecraftZombies 1.8.5

New barriers know which side the zombies come from as soon as they are made.

## New since 1.8.4
- **Zombie side set automatically.** `/z addbarrier` works out each barrier's zombie side from the map when it is saved
  (the side players can't walk to), and shows it as purple tiles. Before, a new barrier had no side, so in an arena
  whose other barriers had one, zombies ignored it until it was edited. If the map can't tell, or the side is wrong,
  stand on the zombie side and type `side`; it applies to the barrier saved last.

## Fixed
- **`side auto` in barrier edit** said it had worked out the side when the arena had no player spawn to check from.

# MinecraftZombies 1.8.4

Zombie spawns can be placed with a click, and rounds no longer stick on a missing zombie.

## New since 1.8.2
- **Click to add a spawn.** In `/z es <arena>`, click a block with the wooden sword to add a zombie spawn on top of it.
  Clicking a spawn's frame with the sword removes it. Typing `add` still works.
- **Find the last zombie.** `/z debug tp` takes you to a zombie still alive in your match and outlines it; run it again
  for the next one.

## Fixed
- **Rounds stuck on a zombie that is nowhere.** On large maps, a zombie spawned far from every player could land in an
  unloaded chunk and never appear, while still being counted. Its chunk is now loaded first, and a counted zombie that
  isn't in the world is brought in or replaced.
- **Far zombies no longer vanish.** Minecraft removed zombies that were more than about 128 blocks from every player,
  and the round counted them as gone.

# MinecraftZombies 1.8.2

Zombies no longer stall far from the players, and extractions are counted.

## New since 1.8.0
- **Extractions are counted** for each player: `/z leaderboard extractions` and the placeholder
  `%comz_leaderboard_extractions%`. Counting starts with this version.

## Fixed
- **Zombies waiting at broken windows.** A zombie more than 32 blocks from every player could stand at a broken window
  for around 15 seconds before going through, and past the simulation distance it stopped altogether: the server saves
  work on far monsters. Zombies of a running match are now kept active wherever they are
  (`config.gameSettings.keepZombiesActive`).
- A zombie still on its way when its window broke now walks to the window before climbing in, instead of heading for the
  inside from afar and sometimes losing its way.

# MinecraftZombies 1.8.0

Shoot and knife zombies exactly where they are drawn, and mark the walls. Goes with MZ-Movement 1.4.0,
TacticalMovementPlugin 0.3.0 and the matching BetterModel zombie models.

## New
- **Hits follow the model.** Guns, the knife, the Ray Gun and the Wunderwaffe hit a zombie's head, body, arms and legs
  as they are posed, not Minecraft's box: you can shoot an arm sticking out, and a shot past its side misses. With the
  client mod your own screen decides (checked by the server); without it the server uses the posed model. Zombie size,
  paths and behaviour are unchanged.
- **Marks on blocks.** Players with the mod see bullet holes, knife cuts and the Ray Gun's scorch that suit the block.
  Players without it see a puff of the block.
- **Ray Gun crawlers.** A zombie that survives a Ray Gun burst may lose its legs, as after a grenade.

## Changed
- **Knife reach** (`MeleeRange`) is now measured from your eyes to the spot you cut.
- **Ducking looks like a crouch.** A zombie getting through a low window stays on its feet, knees bent and hunched over,
  where it used to flatten itself and scuttle on its hands. It still fits the same gaps.

# MinecraftZombies 1.7.1

Extraction (a way out of a match with bonus money), special zombies, and zombies that duck through low windows. Goes
with MZ-Movement 1.3.11 and the matching TacticalMovementPlugin and BetterModel zombie models. The new sounds come from
the server resource pack (the extraction's: `mz:extract_start`, `mz:extract_music`, `mz:extract_success`,
`mz:extract_fail`).

## New
- **Extraction points**, drawn like rooms: `/z extractadd [arena] <name>` (`exa`), `/z editextract` (`exe`),
  `/z extractremove` (`exr`), `/z extracts` (`exs`, lists and outlines them). An arena without one has no extraction.
  Arena copies get new or changed points after `/z reload`.
- **Extraction rounds** (5, 10, 15...): for the first minute the points light up as an outline on their floor. A player
  in one presses F, and more than half of the players alive have to agree within 15 seconds (alone it starts at once).
- **The extraction:** more zombies, with 80% of the round's health, and music until it ends. Kill the number asked for
  and be in the point within two minutes. It succeeds as soon as everyone alive is in the point, or when the time runs
  out with whoever is in it (the others die). Otherwise everyone dies. The round does not end meanwhile.
- **Leaving:** after succeeding (a short chime), press F in the point within 15 seconds to leave the match with bonus
  money (50 + 10 per round). You watch the arena for 13 seconds with an "Extracted" leaderboard while the success music
  plays, then go home (`/z leave` goes at once). Those who stay play on from the next round. Who extracted can only
  watch the rest of that match.
- Settings in `config.gameSettings.extraction`, prompts in `config.interaction.extraction`.
- **Special zombies**, mixed in with the ordinary ones, each with its own sounds:
  **soldiers** from round 5 (armoured: body shots do half damage, headshots the full), **screamers** from round 7 (their
  scream sets nearby zombies sprinting, and they spit bile that hurts and turns your vision green and blurry) and
  **giants** from round 10 (bigger, with 1.5 times the health). `config.gameSettings.specialZombies` sets them up;
  `/z debug zombie [soldier|screamer|giant]` spawns one.
- **Zombies duck through low windows.** Climbing through a broken window where one would hit its head but fits low down
  (a gap at least a block tall), it crouches, scuttles through a bit slower and stands up again.
  `config.gameSettings.zombiesDuck` turns it off.

## Changed
- The mystery box's beam of light is much taller (`config.gameSettings.boxBeaconHeight`).

## Fixed
- **A zombie stuck while walking straight at its goal follows the route it then plans** instead of dropping it the next
  tick and walking straight into the same thing again.
- A revive still counting down no longer finishes after the player has bled out.
- A match that ended with nobody watching its end no longer carries its kills into the next match's leaderboard.

# MinecraftZombies 1.6.3

The Molotov, Monkey Bombs that work, and zombies that find their way round to a player. Goes with MZ-Movement 1.3.7 (no
mod update needed).

## New
- **The Molotov:** from the mystery box, 4 at a time, in the grenade slot. Thrown lit, it bursts where it lands (or on the
  first zombie or wall it hits) into a pool of fire about 2.5 blocks round, over floor a zombie could walk on (not through
  walls, bars or windows). The fire burns for 8 seconds and hurts every zombie in it (2 + 7% of its full health each half
  second: round 1 zombies burn in about a second, round 30's in about five); a zombie that walks out burns a moment longer.
  Fire kills pay the usual kill points; burning gives no hit points. The flames are shown to players only, so nothing in
  the map really burns, and players are not hurt by it. Its model and sounds (lighting, shattering, burning, made with
  Stable Audio Open) are in the guns pack (`tools/gun_models/guns.py`, `tools/gun_models/ai/install_molotov.py`).
- **`/z givegun` gives throwables too:** `/z givegun grenade`, `monkey_bomb` or `molotov` gives a full set in the grenade
  slot (or tops it up).

## Fixed
- **Monkey Bombs distract zombies again.** MZ's zombie AI took no notice of them: every zombie inside now goes for the
  nearest Monkey Bomb while it plays and leaves the players alone (zombies still at a window break in first).
- **Zombies find their way round to a player they can't walk straight to.** A zombie that found no route (on Der Riese,
  a player in the power room behind its iron bars before the power is on) walked to the spot nearest the player and stood
  at the bars. Now, with rooms set up, it goes through the open doors from room to room towards the player's room; with
  no such way, it goes for a window into the player's area that it can walk to, and failing that it is respawned near
  the player (both logged).
- **The round's grenades no longer replace Monkey Bombs:** the 2 given back each round are of the kind you have
  (grenades, Monkey Bombs or Molotovs), up to 4.
- **The mystery box's beam shows from the start of a match.** Created while a player was still loading in, it was never
  sent to them; it is now sent again to any nearby player who doesn't have it.

# MinecraftZombies 1.6.2

Power-up fixes, hip fire, faster pistols, even bursts and new gun sounds. Goes with MZ-Movement 1.3.7 (scopes, aiming
sounds, and telling the server when you aim).

## Fixed
- **Insta-Kill, Double Points and Fire Sale no longer stay on for the rest of the match.** When one ran out, its timer
  was dropped before the power-up was switched off (an error each time), so after the first Insta-Kill every zombie died
  in one hit every round. This was in 1.6.0 and 1.6.1. Ending a match now also switches them all off.
- **Carpenter pays:** every player gets 200 points (400 during Double Points), as in World at War.
- **Double Points doubles barrier repair points** too.
- **The Nuke kills properly:** its zombies die like any killed zombie (a body for players with the mod, the death
  animation for those without) instead of vanishing.
- **Bursts are even:** a burst's shots come exactly the gun's fire delay apart (they came 2 or 3 ticks apart at random),
  and there is a short pause (three shot gaps) after each burst, so clicking fast gives bursts, not a stream.
- **Shots and tracers go through BlockBlocker's barriers** and barrier blocks: tracers end where the shot stopped, the
  Ray Gun's and Wunderwaffe's walls are found the same way as other shots', and a shot through several zombies ends at
  the real wall instead of the gun's full range.
- **Zombies no longer get stuck at a window set in a thick wall:** a zombie's spot beside the window could leave its side
  touching the wall, so it pushed against the corner, was put back on its route and walked into it again. Spots now leave
  room for the body.

## Changed
- **Hip fire:** from the hip, a shot goes somewhere in a cone round where you look (pistols 0.05, SMGs 0.06, assault rifles
  0.08, LMGs 0.10, sniper rifles 0.14 radians at most); aimed, it goes where you look. Aiming is the mod saying so
  (MZ-Movement 1.3.7) or sneaking. The Ray Gun and Wunderwaffe are always on target; shotguns keep their pellet spread.
- **Semi-automatic pistols fire as fast as you pull the trigger** (at most one shot a tick), whatever their fire delay.
- **Max Ammo fills the loaded magazine too.** An arena can turn that off with `"max_ammo_fills_clip": false` in its settings
  (it replaces `max_ammo_replenish_clip`, which every arena had off).
- **Power-up sound volumes:** `powerUpGrabVolume` and `powerUpAnnouncerVolume` in `config.yml` (0 = off).

## Gun sounds
- New gunshots, reloads, inspecting and aiming sounds, made with Stable Audio Open (every take of each is used, picked at
  random) and brought up close (`tools/gun_models/ai/punch.py`: the synthesized shot's low thump under each, body,
  levelled to the old ones). `tools/gun_models/ai/install_ai.py` puts them into the guns pack; the Ray Gun and
  Wunderwaffe keep their own. The takes themselves are not in the repository (like the guns pack).

# MinecraftZombies 1.6.1

Power-up sounds and the Nuke flash. Goes with MZ-Movement 1.3.6, which moves the power-up icons above the stamina bar.

## Power-up sounds
- Each power-up has its own pickup sound (`mz:powerup_grab_<type>`), and an announcer calls it out: a ghostly voice
  with a German accent that stutters in like a radio tuning ("M-m-m-maximized ammo", "Instant death", "Extra points",
  "Exploding bomb", "Full repair", "Free sale") (`mz:announcer_<type>`).
- Spectators hear them too.
- Players without the server pack still get the old vanilla sound.

## Nuke flash
- Picking up a Nuke flashes the screen white: a quick fade in, a short hold and a fade out. It's only shown to
  players with the server pack.

## Tools
- `resourcepack/make_announcer.py` makes the announcer lines (Piper TTS, then processed).
- `resourcepack/ai/` holds the Stable Audio Open prompts and the scripts that prepare the takes for the game.
- `tools/soundboard/make_soundboard.py` builds a local page that plays every sound in the packs, with volume sliders.

# MinecraftZombies 1.6.0

Rooms, World at War power-ups and a repair sound. Needs MZ-Movement 1.3.5 for the power-up icons (players without it
get boss bars).

## Rooms: zombies come from where they can reach you
- Draw rooms by their corners (or from a `//sel poly` selection): `/z roomadd` (`ar`). While a player is in a room,
  zombies only spawn at spawns that can reach it: the room's own, and those of rooms joined to it by open doors.
  `spawnNearestCount` and `farSpawnChance` still apply, within those rooms.
- A room's spawns are worked out from its barriers; pick them by hand with `/z roomspawns` (`rs`).
- `/z editroom` (`er`) changes a room's corners and heights (`expand|contract <blocks> up|down`), `/z renameroom`
  (`rn`) renames it, `/z roomremove` (`rr`) removes it, `/z rooms` (`sr`) lists and outlines them. Standing in a room,
  the name can be left out.
- Where rooms overlap, a player standing there is in all of them.
- Arenas without rooms work as before.

## Power-ups, World at War style
- They drop: every arena had `drop_percentage` 0, so none ever did. Now a kill has a 3% chance, and a drop also comes
  due each time the players' points earned together pass a mark (2000, the gap growing 14% each time). No limit a
  round. They only drop inside a room. Settings under `gameSettings.powerUps` in `config.yml`.
- Gold models floating over the ground with a red glow, spinning and drifting. They stay 15 seconds, then blink out,
  faster and faster, by 26.5 seconds. Walk into one to pick it up. The models are in the guns pack (`tools/gun_models`).
- Nuke pays every player 400 points; it paid the one who picked it up once per player.
- Picking up an Insta-Kill, Double Points or Fire Sale that is already running starts its timer over.
- The timers show as boss bars, or as icons in the corner with the MZ-Movement mod.
- `/z debug powerup <type|all>` drops them in front of you to test.

## Barrier repair sound
- A dull, roaming drone plays at a barrier while it's being repaired, fading in and out
  (`mz:repair_loop_*`, made by `resourcepack/make_repair_loop.py`; `repairLoopVolume` in `config.yml`, 0 = off).

## Fixed
- Setup commands typed in chat with words after them (`expand 2 up`, `side auto`) work: the first space was dropped.
- Spawns can be clicked when picking a room's spawns.
- A zombie no longer stands still inside a window it should climb through.

# MinecraftZombies 1.5.1

Zombie AI rebuilt on four parts: a route planner that uses real block heights, windows that know which side zombies come from, one way of steering, and one rule for hitting. Covers everything since 1.4.11 (1.4.12–1.5.1).

## Windows know their zombie side
- Each window stores the side zombies come from (`zombie_side` in `arenas.json`). On the first start it is worked out from the map for every window: anywhere players can walk to from the player spawn and the teleporter arrivals, through doors but never through a window, is inside. `arenas.json` is copied to `arenas.json.bak-before-sides` first.
- Windows that can't be decided are named in the console and are not used until their side is set.
- Barrier edit (`/z editbarrier <id>`): `side` (stand on the zombie side), `side auto` (work it out from the map), `side clear`. The zombie side shows as glowing purple tiles.
- `/z showbarriers` lists each window's zombie side and shows it as glowing tiles; windows without one get a white outline.
- Zombies only pick a window whose zombie side they can walk to, wait in line by arrival order, break it only from outside, climb through to the inside once it is broken, and never go back to a window once in.

## Zombies don't get stuck, spin or jump at walls
- The route planner measures where a zombie's feet really are (snow layers, slabs, stairs, carpet) and only plans moves Minecraft lets it make: walk up 0.6, jump 1.2, its whole body fitting. Stairs are walked, not jumped.
- No more circling in low passages, no more freezing beside a wall corner next to a player.
- A zombie caught on its way is put back on the last point of its route (logged) instead of teleported to its window.
- Spawns whose zombies can't walk to any window or player are rested for a minute (logged).

## Hitting
- One reach and sight rule for hits and for the route planner: Minecraft's arm reach, real block shapes (over slabs, past stair steps; fences, walls, panes and bars still block), and the player's real height, crouched or prone included.
- A zombie in reach stops and hits instead of walking into the player.

## Debugging
- `/z debug zombies`: a label over each zombie (its job, route progress, time without progress) and its route as particles (green walk, yellow jump, blue drop, white goal, red stuck), shown only to you.
- Zombies that make no progress for 5 s are logged once with where they are, their goal and what is in front of them.

No mod update is needed.

# MinecraftZombies 1.4.11

- Zombies waiting at a window no longer spin in place, including where the ground outside is half slabs.
- Zombies climbing through a broken window no longer turn on the spot at a half-block step.
- Zombies caught on a post or corner close to their target find a way round instead of walking into it.

# MinecraftZombies 1.4.10

## Fixed
- Zombies no longer get stuck at barriers:
  - They queue at a window in the order they arrive.
  - They stand right in front of it, not at its corners.
  - A zombie caught on something near its window (a post, a wall corner) for 3 seconds is put on its spot, where it starts breaking the barrier.
- Zombies keep their speed:
  - Around block corners: where their route turns, they no longer cut so close that they scrape the corner block.
  - Against walls: one heading diagonally into a wall now slides along it at full speed.
- Gun shots go through the gaps in iron bars, glass panes, fences and walls, and over slabs and stairs. A shot only stops where it touches the block's actual shape. A shot that misses now draws its trail only up to the wall it hit.
- Porter's X2 Ray Gun fires as fast as the normal Ray Gun (`fire_delay` 7, was 20). Existing servers: change `fire_delay` under "Porter's X2 Ray Gun" in `guns.json` too; only new installs get the new default.

Works with MZ-Movement 1.3.2.

# MinecraftZombies 1.4.9

## New
- Zombies shocked by the Wunderwaffe cry out as they're electrocuted: `mz:zombie_shock`, six variants, played at each zombie for everyone. The sounds go in the zombie-sounds resource pack (`assets/mz/sounds/zombie_shock_1..6.ogg` and a `zombie_shock` event in its `sounds.json`); they aren't in this repository.

Works with MZ-Movement 1.3.2.

# MinecraftZombies 1.4.8

## New
- **Wunderwaffe shocks:** zombies hit by the Wunderwaffe convulse for a moment (they can't move or attack) in one of three shock animations (`shock_1..3`), crackling with lightning, then drop. One in ten has its head pop (paid as an ordinary kill). Players without the mod see the same animations on the BetterModel zombies (needs TacticalMovementPlugin's update and the regenerated `mz_zombie_*.bbmodel` files from MZ-Movement's `tools/models`).
- **Ray Gun:** a glowing ringed bolt in the gun's colour (green, red when Pack-a-Punched), and **splash damage** where it lands, on a zombie, a wall or the floor; it now stops at the first thing it hits. New guns.json settings: `"splash_radius"`, `"splash_damage"` (the middle; a third at the edge) and `"tracer": "ray"`. No damage to players.
- `"particle_color"` accepts `"r,g,b"` as well as hex.

The guns resource pack is attached (`mzguns-pack.zip`, with the new `raygun.impact` sound). Works with MZ-Movement 1.3.2.

# MinecraftZombies 1.4.7

## New
- **Wunderwaffe DG-2** (Special, from the mystery box) and its Pack-a-Punched **DG-3 JZ**: chain lightning that kills the first zombie hit and jumps to the next one in sight (10 / 24 zombies, 7 / 9 block jumps). New guns.json settings `"chain"` and `"chain_range"`. Model and sounds in the guns pack.
- **The mystery box moves:** no teddy bear for the first `teddy_bear_safe_uses` (4) spins at a spot, then `teddy_bear_percent` (15) % a spin. The bear floats away, the move music plays (`mz:mysterybox_move`, in the zombie-sounds pack), and the box turns up at another spot when it ends. These replace the old `teddy_bear_chance`, which was 0 (never) on existing arenas.
- **Mystery box effects** (display entities, no mod needed): a soft glowing aura and floor glow, a glowing "?" over the box, and a beam to the sky that fades for each player as they get close. Box spots not in use look smashed (players are sent a barrier and a broken box model; the chest stays on the server). Replaces BoxBeacons.
- **`/z givegun <gun> [player]`** (`/z gg`, `/z gun`; zombies.debug): gives any gun from guns.json to a player in a game.

## Fixed
- `particle_color` written as `"r,g,b"` (the Ray Gun's) is read; it was ignored, so the shots were grey.

The guns resource pack is attached (`mzguns-pack.zip`). Works with MZ-Movement 1.3.1.

# MinecraftZombies 1.4.6

## New
- **Gun models** for all 45 guns (with their Pack-a-Punch camo), plus the grenade, monkey bomb and perk bottles. The resource pack is attached (`mzguns-pack.zip`); the TacticalMovementPlugin sends it from its `packs/` folder.
- **Gun sounds**: every gun has its own shot (`"sound": "mzguns:gun.<id>"` in guns.json).
- **Fire modes** in guns.json: `"fire_mode"`: `semi`, `auto` or `burst` (with `"burst"`), and real fire rates for automatic guns. Full auto works with the MZ-Movement mod (1.3.0); bursts work for every player.
- **Tracers**: shots are drawn as tracers by the mod; players without it keep the particle line.
- **Perk drinking**: the bottle is drunk before the perk takes effect, and nothing else can be done until it's finished.
- **G** throws a monkey bomb when you're out of grenades.
- A gun bought from a wall or taken from the box is switched to straight away.

`tools/gun_models` holds the generators for the models and sounds.

# MinecraftZombies 1.4.5

## Zombies at barriers spread out

- Zombies held at a barrier no longer all pile onto one point. Each takes its own spot beside the barrier (the one with
  the fewest zombies), the first stands at the barrier slightly to one side, and the rest line up behind it.

## Bigger hitboxes

- Shots hit a standing zombie anywhere in its drawn model: 0.9 wide (arms and shoulders) and 2.05 tall, where the
  vanilla box was 0.6 wide. Headshots line up with the model's head; crawlers keep their lying hitbox.

# MinecraftZombies 1.4.4

## The points record works

- The server's points record (and each player's best, `%comz_best_points%` / `%comz_top_points%`) never moved: the
  points were cleared before they were recorded, so every match saved the starting 500. It now records the **total
  points earned in the match** (spending doesn't lower it, the starting points don't count). Records from before stay
  at 500 until beaten.

# MinecraftZombies 1.4.3

## Zombies still come for you

- A zombie whose player can't be reached (flying above it, on an unreachable ledge, behind a wall) now walks to the
  closest spot it can reach and waits there, instead of standing still. It goes back to the real route as soon as one opens.

# MinecraftZombies 1.4.2

## Config that explains itself

- `config.yml` now describes every setting, grouped by topic (matches, points, zombies, barriers, weapons,
  teleporters, sound, revives, arena copies, prompts, signs).
- An existing `config.yml` (including one from the original COMZombies plugin) is put into that layout on startup
  and `/z reload`: **every value you set is kept**, new settings are added with their defaults, and settings this
  version doesn't know are kept at the end of their section with a note ("no longer used" for old ones). A copy of
  the file as it was goes to `config-backups/` first (the last 10 are kept). Nothing is rewritten when nothing changes.

## Settings are never overwritten

- A `config.yml` with a YAML mistake is left exactly as it is (the defaults are used until it is fixed). Before,
  the defaults were saved over the whole file, and saving players' points did the same.
- The door prompt radius (2 or 4) and the key label (E) are no longer put back to old defaults on every start.
  These updates now run once, for configs from before this version.
- Old-format files from the original plugin (`arenas.yml`, `guns.yml`, `kits.yml`, `signs.yml`, `stats.yml`)
  are only converted when the current `.json` file doesn't exist yet, so they can't replace arenas, guns or stats
  already in use. They are moved to `legacy_cache/` under a free name, so they are never converted twice.
- New `config.ReviveSettings.DownedWalkSpeed` (crawl speed while downed) is now in the default config.

## Upgrade

Replace the previous plugin JAR with **MinecraftZombies-1.4.2.jar** and restart.

# MinecraftZombies 1.4.1

## Fixes

- `/z access` teammate glow works on Minecraft 26.3: team colours use 26.3's `TeamColor` (the old
  `ChatFormatting.getByName` lookup no longer exists, so the glow was switched off at startup).

## Upgrade

Replace the previous plugin JAR with **MinecraftZombies-1.4.1.jar** and restart.

# MinecraftZombies 1.4.0

## Zombie AI

- Arena zombies and hellhounds run on MZ's own AI. Minecraft's goals are removed and every route
  comes from MZ's route planner ([BlockBlocker](https://github.com/TTG24/BlockBlocker) barriers count as solid, with standable tops;
  drops, stairs and slabs are handled), walked with Minecraft's movement control.
- Zombies spawn near players, pick barriers only past opened doors and keep breaking the one
  they started on. Only zombies held outside a barrier can break it.
- Doors link the barriers of their room (`adddoor` / `editdoor` "barriers").
- Zombies cannot hit through fences, walls, slabs or BlockBlocker barriers, and route around
  fences, walls and glass to a real opening.
- Idle zombies respawn after 30 s and die after 2 minutes. Zombies in a game take no fire or
  lava damage, and never ride other mobs (chicken jockeys are removed).

## Crawlers, grenades and gore

- A grenade that doesn't kill may blow a zombie's legs off (chance from the share of health
  taken). Crawlers are slower, with a ground-level hitbox and headshots, and are sent to
  [MZ-Movement](https://github.com/TTG24/MZ-Movement) clients.
- Players start with 4 grenades and get 2 back each round. **Q** throws them without the client
  mod (Q still reloads a gun), **G** with it. Grenade signs work like gun signs: press F nearby.
- Grenade hits carry the blast direction; players without the mod get flesh and blood particles.

## Players

- Clickable `/z` menu and `/z admin` staff menu, showing only the commands you may use. Commands
  with optional arguments fill the chat box instead of running.
- `/z access`: hold or toggle barrier repair, and a per-player teammate glow with a colour.
- COD kill points: knife kill 130, headshot kill 100, body kill 60 (configurable).
- 5-minute rejoin window with notices. Dead players come back at the next round again.
- Mystery box roll starts fast and slows down to the pick, with the item kept centred.
- Themed chat format, `[MZ]` prefix and help headers; best/top points and round placeholders.
- Leaving an arena returns players to spawn.

## Arena copies and server

- On-demand arena copies: 4 ready + 1 spare, pasted in slices over 3 seconds, without FAWE undo
  history. Copies take decoration entities only (no mobs or animals).
- Daily backups, reload announcements, mystery box and ammo crate feedback.
- `/z showall` also shows teleporter links and the mainframe.
- Fixes: sign permission, spawn freeze, ammo, downed state, PHD, grenades, points, pathing
  budget, solo copies, backups and setup cleanup.

## Upgrade

Stop the server, replace the previous plugin JAR with **MinecraftZombies-1.4.0.jar**, and
restart. Keep only one MinecraftZombies JAR installed. Use [BlockBlocker](https://github.com/TTG24/BlockBlocker) 1.1.0 for barrier
pathing, and [MZ-Movement](https://github.com/TTG24/MZ-Movement) 1.1.0 on clients for crawlers, gore and the G grenade key.

# MinecraftZombies 1.3.1

## Post-match game over

- When a match genuinely ends (everyone down), a `mz:game_over` stinger from the bundled
  resource pack now plays for everyone in the arena. Clients without the pack simply hear
  nothing; existing round stingers are unaffected.
- Every surviving player is then held in **spectator mode** at the arena's spectate warp for
  `config.gameSettings.gameOverSpectateSeconds` (default `30`), so the whole party can hear the
  ending together before being returned to the spot they were in when they joined. Setting the
  value to `0` disables the hold and sends players home immediately. The setting is re-read on
  `/zombies reload`.

## Game over leaderboard

- While players spectate after a match, a **Game Over** sidebar shows the final standings: the
  round reached plus one line per player with their points, kills, revives and deaths, sorted by
  kills (then points as a tiebreaker).
- Points, kills, revives and deaths are tracked **per match** and captured the moment the match
  ends, so they are independent of the lifetime `/zombies leaderboard` totals.
- `/zombies leave` (or `/zombies l`) skips the wait: a player watching the board is sent straight
  home, and the last one to leave tears the solo instance down immediately instead of waiting out
  the timer.

## Fixes

- Solo arenas no longer unload while a player is still on the post-match board; the instance now
  waits for the spectate window to finish (or the player to `/zombies leave`) before it is
  removed.

## Upgrade

Stop the server, replace the previous plugin JAR with **MinecraftZombies-1.3.1.jar**, and
restart. Keep only one MinecraftZombies JAR installed. Existing arena settings remain; the new
setting (`gameOverSpectateSeconds`) is added automatically. Servers using the 1.3 resource pack
should update to the republished pack for the new `mz:game_over` sound.

## Validation

The full Gradle build and automated checks pass. The game-over stinger, post-match spectate,
leaderboard, `/zombies leave` skip and solo instance teardown were verified in-game by the server
owner.

# MinecraftZombies 1.3

## Round music resource pack

- Two round stingers now play for everyone in the match: one when a round starts and one when
  a round ends. They are delivered through a server resource pack (the default pack source
  lives in the repository's `resourcepack/` folder; your server can force it via the
  `resource-pack` settings in `server.properties`, e.g. an mcpacks.net URL).
- The pack ships `mz:round_start.ogg` and `mz:round_end.ogg` under the `mz` namespace, mapped
  to the events `mz:round_start` and `mz:round_end` in `assets/mz/sounds.json`. Clients without
  the pack simply hear nothing; the built-in round sounds keep playing as before, so nothing
  breaks on servers that don't offer the pack.
- New `config.gameSettings.roundMusicVolume` (default `1.0`) sets the volume; `0` disables the
  music. The setting is re-read on `/zombies reload`.
- **Making your own stingers:** encode two audio files to `.ogg` (Vorbis), for example
  `ffmpeg -i my_start.mp3 -c:a libvorbis -ar 44100 round_start.ogg`, replace
  `resourcepack/assets/mz/sounds/round_start.ogg` and `round_end.ogg` (keep the file names, the
  event names are fixed), rebuild the zip with `tar -a -c -f MZ-RoundMusic-1.21.zip pack.mcmeta assets`
  (never Windows' Compress-Archive, which writes backslash zip entries Minecraft rejects), and
  re-upload the pack, updating the SHA1 in `server.properties`. See `resourcepack/README.md`
  for the full procedure, including the `sounds.json` namespace gotchas.

## Configurable barrier sounds

- New `config.gameSettings.barrierSounds` section replaces the hard-coded barrier sounds:
  - `zombieDamage` (list, cycled in order so consecutive hits don't sound identical),
  - `zombieBreak` (played once when the barrier breaks), and
  - `playerRepair` (played per repair stage, alternating between two pitches so it doesn't drone).
- Any valid Minecraft sound name works (for example `ENTITY_ZOMBIE_ATTACK_WOODEN_DOOR` or
  `BLOCK_BONE_BLOCK_BREAK`). An empty value mutes that sound, and an invalid name logs a
  warning on startup and falls back to the previous default. The setting is re-read on
  `/zombies reload`.

## Solo arenas

- New `/zombies solo <arena>` (alias `/zombies js <arena>`) spins up a **private, one-player
  copy** of any fully-configured arena, drops you straight in, and auto-starts the match.
- The copy is created on demand and is **removed the moment it empties** — when you die and
  leave, when you quit, or when the match ends on its own. The world is unloaded and its
  folder deleted, so nothing is left behind. Dying only drops you to the spectate area; the
  arena stays alive so you can `/zombies rejoin` or keep spectating.
- Solo copies reuse the same arena-copy machinery as the arena instance pools (FastAsyncWorldEdit
  or WorldEdit required). New `config.instances.soloInstances` (default `true`) can disable the
  command. Permission: `zombies.solo` (or `zombies.solo.<arena>`).

## Late joins for lobby-less arenas

- New `config.gameSettings.lateJoinRound` (default `5`) lets players join an instant-start
  (lobby-less) match after it has begun. While the running round is below that number,
  `/zombies join` and join signs drop new players into the match at the spawn point with a
  fresh 3-second spawn freeze and fading blindness, the same way the match start does.
- Once the limit is reached, new joiners become spectators as before. Arenas with a lobby are
  unaffected, and setting the value to `0` disables late joins entirely. The setting is
  re-read on `/zombies reload`.

## Fading blindness

- The spawn freeze of instant-start arenas (and the personal freeze of late joiners) is now
  paired with a blindness overlay that starts at full strength and fades away in steps, being
  removed exactly when the freeze ends, easing players into the match.

## Instance decorations

- Instance snapshots now copy decorative entities from the template — armor stands, paintings,
  item frames, boats, minecarts and passive mobs — so every instance looks like the original
  arena. Live zombies, projectiles, dropped items, XP orbs and players are excluded. Entities
  that WorldEdit/FAWE cannot serialize are skipped with a console warning instead of breaking
  the copy.
- Copied decorations are protected in instance worlds: damage to, and right-click interaction
  with, armor stands, paintings and item frames is cancelled, so they persist for the life of
  the instance.

## Internal

- Removed all remaining Java deprecation warnings against Paper 26.3 (WorldEdit/FAWE location
  accessors, `Sound.valueOf` lookups, legacy switch statements in the help command, test
  proxies), and the build now compiles warning-free.

## Upgrade

Stop the server, replace the previous plugin JAR with **MinecraftZombies-1.3.jar**, and restart.
Keep only one MinecraftZombies JAR installed. Existing arena settings remain; the new settings
(`roundMusicVolume`, `barrierSounds`, `lateJoinRound`, `soloInstances`) are added automatically.
For round music, install the bundled resource pack (see `resourcepack/README.md`) and point
`server.properties` at it. Apply instance counts and map edits with a restart or `/zombies reload`
between games; reload ends active games.

## Validation

The full Gradle build and automated checks pass with zero deprecation warnings. Solo arenas,
late joins, fading blindness, barrier sounds and the round music pack were verified in-game by
the server owner.

# MinecraftZombies 1.2.1

## Configurable starting armor

- New `config.gameSettings.startingArmor` (default `true`) controls whether players join
  wearing the default unbreakable leather armor. Set it to `false` so players start with no
  armor at all. Perks that grant armor, such as the Juggernog chainmail chestplate, are
  unaffected. The setting is re-read on `/zombies reload`, and applies when players join.

## Optional lobby warp

- The lobby warp (`lw`) is no longer required when setting up an arena. Only the game warp
  (`gw`) and spectator warp (`sw`) are mandatory; without a lobby, players wait at the game
  warp before the match.
- Type `rlw` during arena setup to remove a lobby from an existing arena; players then wait at
  the game warp. `/zombies info` shows "(using game spawn)" for the lobby line when none is set.
- Arena saves omit the lobby entry when unset, and remain compatible with existing saves.
- Arenas with a lobby keep their previous behavior exactly.

## Instant start with spawn freeze

- Arenas without a lobby have no pre-game holding spot, so they now start immediately once
  the minimum number of players have joined, skipping the configured start countdown.
- At the start, players are frozen in place for 3 seconds: they can still look around, but
  walking, sprinting and jumping snap them back to their spawn spot. Arenas with a lobby are
  unaffected.

## Internal

- Door/barrier proximity distance checks extracted into pure, unit-tested helpers with 9 new
  automated tests covering anchor distance, world filtering, radius boundaries and tie-breaks.

## Upgrade

Stop the server, replace the previous plugin JAR with **MinecraftZombies-1.2.1.jar**, and restart.
Keep only one MinecraftZombies JAR installed. Existing arena settings remain;
`startingArmor` defaults to `true`, so current behavior is unchanged unless you opt in.
Apply lobby changes with a restart or `/zombies reload` between games; reload ends active games.

## Validation

The full Gradle build and automated checks pass, including the new proximity geometry tests.
The spawn freeze was confirmed in-game by the server owner (players can look around but cannot
move or jump). Optional-lobby setup and instant start were verified against a lobby-less arena.

# MinecraftZombies 1.2

## Arena instances

- Configure one arena with `/zombies instances <arena> <0-16>` and host independent matches on
  reusable copies. Each has its own rounds, players, mobs, points, power and machines.
- `/zombies join <arena>` selects an available copy or queues the player; `/zombies leave`
  cancels the queue. The original arena becomes an editing template while instances are enabled.
- Copies contain only the inclusive two-corner arena box, at its original coordinates, in a
  blank void world. WorldEdit or FastAsyncWorldEdit snapshots blocks, block entities, entities
  and biomes once per template and pastes them into each slot at startup/reload.
- WorldGuard regions are independently copied, including polygons, parents, priorities,
  membership and flags. The linked region controls gameplay containment and protection;
  the two-corner box controls the map copy. Template-world teleport flags point to each copy.
- Setting the count to `0` deletes the arena's owned instance world folders on the next
  restart/reload after unloading, including legacy staging folders. The original arena is kept.
  Loaded worlds and folders without a matching ownership marker are preserved.

## Compatibility and configuration

- Supports legacy world folders and Paper/Purpur 26.x unified dimension storage, with independent
  world identities and runtime-compatible game rule lookup.
- Pooled arenas require WorldEdit or FAWE; ordinary arenas without instances do not.
  Linked WorldGuard arenas also require WorldGuard to remain enabled.
- Include all floors, walls, warps, spawns and machines inside the two corners. Configured arena
  locations outside the box fail preparation with a console explanation.
- `config.instances.maxCopyBlocks` defaults to 5,000,000 blocks, including air. Preparation runs
  on the server thread; large selections or many slots can pause startup/reload.
- Between matches, the existing door/barrier/mob/machine reset reuses the world. The selection
  is pasted again on startup/reload, rather than after every match.

## Upgrade

Stop the server, replace the previous plugin JAR with **MinecraftZombies-1.2.jar**, and restart.
Keep only one MinecraftZombies JAR installed. Existing arena settings remain; missing configuration
settings are added automatically. Apply instance counts and map edits with a restart or
`/zombies reload` between games; reload ends active games.

## Validation

The full Gradle build and automated checks pass for exact selection boundaries, negative
coordinates, external-location rejection, void generation, ownership and deletion guards,
legacy/unified storage, WorldGuard region copying and game rule compatibility.
Arena selection copies and WorldGuard gameplay were confirmed working in-game by the server owner.
The latest zero-count folder cleanup passes regression checks; live server verification remains.

# MinecraftZombies 1.1.2

## Fixed

- Arena zombies on Peaceful now follow and attack eligible players instead of relying on vanilla targeting, which refuses player targets on Peaceful. Arena damage and perk handling remain in use.
- Barrier navigation tries reachable positions beside the barrier. Zombies no longer leave their barrier early for a player hidden behind it.
- Game, lobby, and spectator warps now save facing direction and load exact coordinates, preventing south-facing teleports and coordinate truncation after a restart.
- Existing arena saves remain compatible. Disabled arenas remain editable; enabled arenas remain protected, including linked WorldGuard regions.

## Upgrade

Stop the server, replace the previous MinecraftZombies JAR with **MinecraftZombies-1.1.2.jar**, and restart. Keep only one MinecraftZombies JAR installed.

Existing warps did not save facing direction. After installing, use `/zombies edit <arena>` and re-set `gw`, `lw`, and `sw` while facing the desired direction at each location. Type `done`, then re-enable the arena with `/zombies enable <arena>`. Newly saved warps retain their position and direction across restarts.

Peaceful support requires Paper/Purpur with the per-mob Peaceful override and `config.gameSettings.zombiesInPeaceful` enabled. The world's difficulty stays unchanged.

## Validation

- Gradle build passed.
- Warp JSON save/load checks passed for fractional and negative coordinates, yaw, pitch, and legacy saves.
- Peaceful targeting and barrier behavior were confirmed in-game by the server owner. The warp persistence fix passed save/load checks; an in-game restart check is still recommended.
