package com.theprogrammingturkey.comz.spawning;

import com.theprogrammingturkey.comz.game.features.Barrier;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.config.ConfigManager;
import com.theprogrammingturkey.comz.config.CustomConfig;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.Game.GameStatus;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.game.features.Door;
import com.theprogrammingturkey.comz.util.BlockUtils;
import com.theprogrammingturkey.comz.util.Util;
import org.bukkit.Bukkit;
import com.theprogrammingturkey.comz.util.Colors;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

public class SpawnManager
{
	private static final Map<RoundSpawnType, RoundSpawner> roundSpawnerMap = new HashMap<>();

	static
	{
		roundSpawnerMap.put(RoundSpawnType.REGULAR, new ZombieSpawner());
		roundSpawnerMap.put(RoundSpawnType.HELL_HOUNDS, new HellHoundSpawner());
	}

	/** The match's mobs: an ordered list that also keeps a set, so {@code contains} (asked per mob, per shot) is O(1). */
	private static final class MobList extends ArrayList<Mob>
	{
		private final java.util.Set<Mob> members = new java.util.HashSet<>();

		@Override
		public boolean add(Mob mob)
		{
			members.add(mob);
			return super.add(mob);
		}

		@Override
		public boolean remove(Object o)
		{
			boolean removed = super.remove(o);
			if(removed && !super.contains(o))
				members.remove(o);
			return removed;
		}

		@Override
		public Mob remove(int index)
		{
			Mob mob = super.remove(index);
			if(!super.contains(mob))
				members.remove(mob);
			return mob;
		}

		@Override
		public void clear()
		{
			members.clear();
			super.clear();
		}

		@Override
		public boolean contains(Object o)
		{
			return members.contains(o);
		}
	}

	private final Game game;
	private final List<SpawnPoint> points = new ArrayList<>();
	private final List<Mob> mobs = new MobList();
	// Idle zombies: when each last hit a player (or a barrier, or was close to a player), and when it was last respawned
	private final Map<Mob, Long> lastActive = new HashMap<>();
	private final Map<Mob, Long> lastRespawn = new HashMap<>();
	// Strays: since when each zombie has been far from every player (see checkStray)
	private final Map<Mob, Long> farSince = new HashMap<>();
	private int updatesSinceCrackRefresh;
	// Mobs counted but not in the world, and for how many updates (see checkLost)
	private final Map<Mob, Integer> lost = new HashMap<>();
	private static final int LOST_UPDATES = 10;
	private RoundSpawner roundSpawner = new ZombieSpawner();
	private boolean canSpawn = false;
	private double spawnInterval;
	private final double spawnDelayFactor;
	private int mobsSpawned = 0;
	private int mobsToSpawn = 0;
	/** An extraction fight: zombies keep coming this often (ticks), whatever the round's count; 0 = the round as usual. */
	private long extractionDelay = 0;

	public SpawnManager(Game game)
	{
		this.game = game;
		spawnInterval = COMZombies.getPlugin().getConfig().getDouble("config.gameSettings.zombieSpawnDelay");
		spawnDelayFactor = COMZombies.getPlugin().getConfig().getDouble("config.gameSettings.zombieSpawnDelayFactor");
	}

	public void loadAllSpawnsToGame(JsonArray spawnsSaveJson)
	{
		points.clear();

		for(JsonElement spawnElem : spawnsSaveJson)
		{
			if(!spawnElem.isJsonObject())
				continue;
			Location loc = CustomConfig.getLocationWithWorld(spawnElem.getAsJsonObject(), "", game.getWorld());
			String id = CustomConfig.getString(spawnElem.getAsJsonObject(), "id", "MISSING");
			if(loc != null && !id.equals("MISSING"))
			{
				SpawnPoint point = new SpawnPoint(loc, game, loc.getBlock().getType(), id);
				JsonObject spawnJson = spawnElem.getAsJsonObject();
				point.setAlwaysActive(spawnJson.has("always_active") && spawnJson.get("always_active").getAsBoolean());
				points.add(point);
			}
			else
				COMZombies.log.log(Level.WARNING, "Failed to load zombie spawn! ID: {0} w/ Loc: {1}", new Object[]{id, loc});
		}
	}

	public JsonArray save()
	{
		JsonArray spawnsSaveJson = new JsonArray();
		for(SpawnPoint spawn : points)
		{
			JsonObject spawnJson = CustomConfig.locationToJson(spawn.getLocation());
			spawnJson.addProperty("id", spawn.getID());
			if(spawn.isAlwaysActive())
				spawnJson.addProperty("always_active", true);
			spawnsSaveJson.add(spawnJson);
		}

		return spawnsSaveJson;
	}

	public SpawnPoint getSpawnPoint(String id)
	{
		for(SpawnPoint p : points)
			if(id.equalsIgnoreCase(p.getID()))
				return p;
		return null;
	}

	public SpawnPoint getSpawnPoint(Location loc)
	{
		for(SpawnPoint point : points)
			if(point.getLocation().equals(loc))
				return point;
		return null;
	}

	public void removePoint(SpawnPoint point)
	{
		if(points.contains(point))
		{
			BlockUtils.setBlockToAir(point.getLocation());
			points.remove(point);
		}
		GameManager.INSTANCE.saveAllGames();
	}

	public List<SpawnPoint> getPoints()
	{
		return points;
	}

	public void killMob(Entity entity)
	{
		if(entity == null || entity instanceof Player)
			return;

		// Once: remove() on an entity that is already gone does not make it "dead", so a loop here could spin forever
		entity.remove();

		this.removeEntity(entity);
	}

	/**
	 * The Nuke: every zombie now out dies (no points for them: the power-up pays its own). They die as killed zombies do,
	 * not just vanish: the client mod is told each was killed (it leaves a body), and each is marked for the death
	 * animation players without the mod see (MZMovementPlugin reads mz_killed as it is removed).
	 */
	public void nuke()
	{
		int killed = 0;
		for(Mob mob : new java.util.ArrayList<>(mobs))
		{
			if(!(mob instanceof org.bukkit.entity.Zombie) || !mob.isValid())
				continue;
			com.theprogrammingturkey.comz.util.BloodMessages.hit(mob, true);
			mob.setMetadata("mz_killed", new org.bukkit.metadata.FixedMetadataValue(com.theprogrammingturkey.comz.COMZombies.getPlugin(), "body"));
			killed++;
		}
		killAll(false);
		game.extractionManager.zombiesNuked(killed);
	}

	/**
	 * An extraction fight starts: ordinary zombies come every {@code seconds} for as long as it lasts, up to the usual
	 * number alive at once. The round's own count is left alone.
	 */
	public void startExtraction(double seconds)
	{
		spawnGen++; // the round's own spawn loop stops
		extractionDelay = Math.max(5L, Math.round(seconds * 20));
		roundSpawner = roundSpawnerMap.get(RoundSpawnType.REGULAR);
		canSpawn = true;
		smartSpawn(game.getWave());
	}

	/** No zombies come for now (the extraction's accept time). */
	public void pauseExtraction()
	{
		spawnGen++;
		canSpawn = false;
	}

	/** The extraction is over, and with it the round: nothing of it is left to spawn. */
	public void endExtraction()
	{
		spawnGen++;
		extractionDelay = 0;
		canSpawn = false;
		mobsSpawned = 0;
		mobsToSpawn = 0;
	}

	public void killAll(boolean nextWave)
	{
		for(int i = mobs.size() - 1; i >= 0; i--)
			killMob(this.mobs.get(i));

		mobs.clear();
		// (removeEntity already moves on when the round is done; only force it when asked and it has not happened yet)
		if(nextWave)
			game.nextWave();
	}

	public List<Mob> getEntities()
	{
		return mobs;
	}

	public void removeEntity(Entity entity)
	{
		if(!(entity instanceof Mob mob))
			return;

		mobs.remove(mob);
		MobCollision.remove(mob);
		lastActive.remove(mob);
		lastRespawn.remove(mob);
		farSince.remove(mob);
		lost.remove(mob);

		if(getZombiesAlive() == 0 && mobsSpawned >= mobsToSpawn)
			game.nextWave();

		game.scoreboard.update();
	}

	public boolean addPoint(SpawnPoint point)
	{
		if(game.getStatus() == GameStatus.DISABLED)
			return points.add(point);
		return false;
	}

	// Finds the closest locations to point loc, it results numToGet amount of
	// spawn points

	public int getTotalSpawns()
	{
		return points.size();
	}

	public Game getGame()
	{
		return game;
	}

	/**
	 * How far a spawn is from a spot, squared, for picking spawns: a different floor counts three times as far (a spawn right
	 * above or below is not "close").
	 */
	private static double spawnDistanceSquared(Location spawn, Location at)
	{
		double dx = spawn.getX() - at.getX(), dz = spawn.getZ() - at.getZ(), dy = (spawn.getY() - at.getY()) * 3;
		return dx * dx + dy * dy + dz * dz;
	}

	/** config.gameSettings.spawnMaxDistance squared; 0 = no limit. */
	private static double spawnMaxDistanceSquared()
	{
		double max = COMZombies.getPlugin().getConfig().getDouble("config.gameSettings.spawnMaxDistance", 48);
		return max > 0 ? max * max : 0;
	}

	/**
	 * A random spawn among the open ones closest to the location, a different floor counting three times as far (a spawn
	 * right above or below is not "close"). Closer ones are picked a bit more often. Of those, only the ones within
	 * config.gameSettings.spawnMaxDistance (on a big map the nearest few can still be far off); if none is, the closest.
	 *
	 * @param allowed the spawns that may be used (see {@link #allowedFor}), null = any
	 * @return null if no spawn is open
	 */
	private SpawnPoint nearOpenSpawn(Location at, java.util.Set<SpawnPoint> allowed)
	{
		int count = Math.max(1, COMZombies.getPlugin().getConfig().getInt("config.gameSettings.spawnNearestCount", 4));
		List<SpawnPoint> open = new ArrayList<>();
		for(SpawnPoint sp : points)
			if((allowed == null || allowed.contains(sp)) && canSpawn(sp) && sp.getLocation().getWorld() != null && sp.getLocation().getWorld().equals(at.getWorld()))
				open.add(sp);
		if(open.isEmpty())
			return null;
		java.util.function.ToDoubleFunction<SpawnPoint> dist = sp -> spawnDistanceSquared(sp.getLocation(), at);
		open.sort(java.util.Comparator.comparingDouble(dist));
		List<SpawnPoint> closest = open.subList(0, Math.min(count, open.size()));
		double maxSq = spawnMaxDistanceSquared();
		if(maxSq > 0)
		{
			int within = 0;
			while(within < closest.size() && dist.applyAsDouble(closest.get(within)) <= maxSq)
				within++;
			closest = closest.subList(0, Math.max(1, within));
		}
		// Weighted: the closest is the likeliest (weights count, count-1, ... 1)
		int total = 0;
		for(int i = 0; i < closest.size(); i++)
			total += closest.size() - i;
		int roll = COMZombies.rand.nextInt(total);
		for(int i = 0; i < closest.size(); i++)
		{
			roll -= closest.size() - i;
			if(roll < 0)
				return closest.get(i);
		}
		return closest.get(0);
	}

	/** Bumped whenever a round is (re)started, so spawn loops left over from an earlier round stop themselves. */
	private int spawnGen = 0;

	/** Debug: drops the current round's mobs and spawn counters so a new round can be started right away. */
	public void resetForForcedRound(int round)
	{
		// The spawn delay shrinks a little every round that is played, so jumping ahead has to shrink it as well, otherwise a
		// forced round 50 spawns at the speed of round 2. nextWave() divides once more, so this is the value before that.
		double base = COMZombies.getPlugin().getConfig().getDouble("config.gameSettings.zombieSpawnDelay");
		spawnInterval = Math.max(0.5, base / Math.pow(spawnDelayFactor, Math.max(0, round - 1)));
		spawnGen++;
		extractionDelay = 0;
		canSpawn = false;
		mobsSpawned = 0;
		mobsToSpawn = 0;
	}

	/**
	 * Ticks between two spawns. Whole seconds as before, but never 0: below one second the old (int) cast gave 0 ticks, so
	 * the spawn loop re-ran inside the same server tick, and froze the server once the zombie cap was reached.
	 */
	private long spawnDelayTicks()
	{
		if(extractionDelay > 0)
			return extractionDelay;
		if(spawnInterval >= 1)
			return (int) spawnInterval * 20L;
		return Math.max(1L, (long) (spawnInterval * 20));
	}

	private boolean noOpenSpawnWarned;

	private void smartSpawn(final int wave)
	{
		final int gen = spawnGen;
		if(!this.canSpawn || wave != game.getWave())
			return;
		if(game.getStatus() != GameStatus.INGAME)
			return;
		if(extractionDelay == 0 && this.mobsSpawned >= this.mobsToSpawn)
			return;

		if(getZombiesAlive() >= ConfigManager.getMainConfig().maxZombies)
		{
			// Waiting for room: check back at most twice a second, never in the same tick (that would spin the server)
			game.scheduleMatchTask(Math.max(10L, spawnDelayTicks()), () ->
			{
				if(gen == spawnGen)
					smartSpawn(wave);
			});
			return;
		}

		int playersSize = game.getPlayersInGame().size();
		if(playersSize == 0)
			return;

		SpawnPoint selectPoint = null;
		Player player = game.getPlayersInGame().get(COMZombies.rand.nextInt(playersSize));
		// With rooms set up (/z roomadd): only the spawns of the rooms this player can walk to (null = any spawn)
		game.roomManager.refresh();
		java.util.Set<SpawnPoint> allowed = allowedFor(player);
		// Only the spawns nearest to a player are normally used, which in early rounds never includes a spawn that is far
		// from everyone. So some of the time any open spawn is picked, whatever its distance: any within twice
		// config.gameSettings.spawnMaxDistance of the player (on a map as big as Tranzit, "anywhere" was mostly so far off
		// that those zombies never turned up).
		double farChance = COMZombies.getPlugin().getConfig().getDouble("config.gameSettings.farSpawnChance", 0.25);
		if(farChance > 0 && COMZombies.rand.nextDouble() < farChance)
		{
			double farSq = spawnMaxDistanceSquared() * 4;
			List<SpawnPoint> open = new ArrayList<>();
			for(SpawnPoint sp : game.spawnManager.getPoints())
				if((allowed == null || allowed.contains(sp)) && canSpawn(sp) && (farSq <= 0
						|| (sp.getLocation().getWorld() != null && sp.getLocation().getWorld().equals(player.getWorld())
						&& spawnDistanceSquared(sp.getLocation(), player.getLocation()) <= farSq)))
					open.add(sp);
			if(!open.isEmpty())
				selectPoint = open.get(COMZombies.rand.nextInt(open.size()));
		}
		// Normally: one of the few open spawns closest to the player (config.gameSettings.spawnNearestCount). "Nearest" used
		// to mean as many spawns as the round has zombies, which from round ~5 on was every spawn of the map.
		if(selectPoint == null)
			selectPoint = nearOpenSpawn(player.getLocation(), allowed);
		// Any other player (one in another spot may have open spawns near them)
		for(int i = 0; selectPoint == null && i < playersSize; i++)
		{
			Player other = game.getPlayersInGame().get(i);
			selectPoint = nearOpenSpawn(other.getLocation(), allowedFor(other));
		}
		if(selectPoint == null)
		{
			// No spawn is open right now (e.g. every spawn is behind a closed door): try again in 2 seconds. This used to
			// loop on the spot until it found one, which froze the whole server when there was none.
			if(!noOpenSpawnWarned)
			{
				noOpenSpawnWarned = true;
				COMZombies.log.log(java.util.logging.Level.WARNING, "No open zombie spawn in {0}; check that a spawn is linked outside the doors", new Object[]{game.getName()});
			}
			game.scheduleMatchTask(40L, () ->
			{
				if(gen == spawnGen)
					smartSpawn(wave);
			});
			return;
		}

		final SpawnPoint finalPoint = selectPoint;
		game.scheduleMatchTask(spawnDelayTicks(), () ->
		{
			if(gen != spawnGen || !this.canSpawn || wave != game.getWave())
				return;

			Mob ent = roundSpawner.spawnEntity(game, finalPoint, wave);
			if(ent == null)
				return; // (nothing was spawned: a null in the list would fail the update every tick and the round could never end)
			mobs.add(ent);
			MobCollision.add(ent);

			if(extractionDelay == 0)
				mobsSpawned++;
			smartSpawn(wave);
		});
	}

	public void update()
	{
		game.scheduleMatchTask(10, () ->
		{
			if(game.getStatus() != GameStatus.INGAME)
				return;

			// Which room each player is in (a player crossing a doorway gap keeps the room they came from until the next one)
			game.roomManager.refresh();

			for(int i = mobs.size() - 1; i >= 0; i--)
			{
				Mob mob = mobs.get(i);
				if(mob.isDead())
					removeEntity(mob);
				else if(!mob.isValid())
					checkLost(mob);
				else
				{
					lost.remove(mob);
					if(!checkStray(mob))
						checkIdle(mob); // (ZombieBrain walks it and does its hitting)
				}
				if(game.getStatus() != GameStatus.INGAME)
					return;
			}

			// Runs every 5 seconds, well inside the 20 seconds before clients forget barrier cracks
			if(++updatesSinceCrackRefresh >= 10)
			{
				updatesSinceCrackRefresh = 0;
				game.barrierManager.refreshDamage();
			}

			update();
		});
	}

	/**
	 * A mob that is counted but is not in the world (and not dead either) can't be found, shot or finished off, so the round
	 * would never end. Its chunk is loaded, which usually brings it in; if it still is not there after about 5 seconds, it is
	 * dropped and the round spawns another in its place.
	 */
	private void checkLost(Mob mob)
	{
		Location at = mob.getLocation();
		int checks = lost.merge(mob, 1, Integer::sum);
		if(checks < LOST_UPDATES)
		{
			if(checks == 1)
				COMZombies.log.log(Level.INFO, "[MZ] {0}: a {1} at {2} is not in the world; loading its chunk", new Object[]{game.getName(), mob.getType().name().toLowerCase(), spot(at)});
			com.theprogrammingturkey.comz.game.ZombieAwake.load(at);
			return;
		}
		COMZombies.log.log(Level.WARNING, "[MZ] {0}: the {1} at {2} never got into the world; spawning another in its place", new Object[]{game.getName(), mob.getType().name().toLowerCase(), spot(at)});
		lost.remove(mob);
		mobs.remove(mob);
		MobCollision.remove(mob);
		lastActive.remove(mob);
		lastRespawn.remove(mob);
		farSince.remove(mob);
		for(Barrier b : game.barrierManager.getBarriers())
			b.forget(mob);
		com.theprogrammingturkey.comz.game.ZombieBrain.forget(mob);
		mob.remove();
		// An extraction's zombies keep coming anyway; in a round, one more is owed
		if(extractionDelay == 0)
		{
			mobsSpawned = Math.max(0, mobsSpawned - 1);
			spawnGen++; // (one spawn loop only)
			smartSpawn(game.getWave());
		}
		game.scoreboard.update();
	}

	private static String spot(Location at)
	{
		return at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ();
	}

	/**
	 * A zombie that has been further than config.gameSettings.strayDistance (64) blocks from every player for
	 * config.gameSettings.straySeconds (8) is moved to a spawn near the nearest player, where it rises again: on a big map
	 * (Tranzit) zombies left behind (the players rode the bus away, or ran off) would otherwise take minutes to catch up, or
	 * never. Only to a spawn nearer that player than the zombie is. Not denizens (they go back into their fog anyway).
	 * strayDistance 0 = off.
	 *
	 * @return true if it was moved
	 */
	private boolean checkStray(Mob mob)
	{
		var config = COMZombies.getPlugin().getConfig();
		double stray = config.getDouble("config.gameSettings.strayDistance", 64);
		if(stray <= 0 || com.theprogrammingturkey.comz.game.Denizens.is(mob)
				|| (mob instanceof org.bukkit.entity.Zombie z && com.theprogrammingturkey.comz.game.ZombieRise.isRising(z)))
		{
			farSince.remove(mob);
			return false;
		}
		Player nearest = null;
		double nearestSq = Double.MAX_VALUE;
		for(Player p : game.getPlayersInGame())
		{
			if(!p.getWorld().equals(mob.getWorld()))
				continue;
			double d = p.getLocation().distanceSquared(mob.getLocation());
			if(d < nearestSq)
			{
				nearestSq = d;
				nearest = p;
			}
		}
		long now = System.currentTimeMillis();
		if(nearest == null || nearestSq <= stray * stray)
		{
			farSince.remove(mob);
			return false;
		}
		long since = farSince.computeIfAbsent(mob, m -> now);
		if(now - since < (long) (config.getDouble("config.gameSettings.straySeconds", 8) * 1000))
			return false;
		farSince.put(mob, now); // (tried: wait as long again before the next try, moved or not)
		SpawnPoint point = nearOpenSpawn(nearest.getLocation(), allowedFor(nearest));
		if(point == null || point.getLocation().getWorld() == null || !point.getLocation().getWorld().equals(nearest.getWorld())
				|| point.getLocation().distanceSquared(nearest.getLocation()) >= nearestSq)
			return false;
		Location from = mob.getLocation();
		if(!respawnAt(mob, point, nearest))
			return false;
		farSince.remove(mob);
		lastActive.put(mob, now);
		COMZombies.log.log(Level.FINE, "[MZ] {0}: a {1} {2} blocks from everyone at {3} rose again near {4}",
				new Object[]{game.getName(), mob.getType().name().toLowerCase(), (int) Math.sqrt(nearestSq), spot(from), nearest.getName()});
		return true;
	}

	/** The zombie hit a player (or a barrier): it is not idle. */
	public void markActive(Mob mob)
	{
		if(mobs.contains(mob))
			lastActive.put(mob, System.currentTimeMillis());
	}

	// A zombie this close to a player is in the fight (e.g. chasing a player who runs), not stuck
	private static final double ENGAGED_RANGE_SQUARED = 8 * 8;

	/**
	 * A zombie that has not hit anyone for config.gameSettings.idleRespawnSeconds (30) is respawned at a spawn near a
	 * player (it rises again there, same health); one that has not hit anyone for config.gameSettings.idleKillSeconds
	 * (120) despite that is removed, and counts as gone for the round. Hitting a barrier or being close to a player counts
	 * as fighting.
	 *
	 * @return true if the zombie was removed
	 */
	private boolean checkIdle(Mob mob)
	{
		long now = System.currentTimeMillis();
		if(mob instanceof org.bukkit.entity.Zombie z && com.theprogrammingturkey.comz.game.ZombieRise.isRising(z))
		{
			lastActive.putIfAbsent(mob, now);
			return false;
		}
		// Counted as fighting in the last 2 seconds: no need to check again yet (the line-of-sight check is costly, and the
		// idle timers are tens of seconds long)
		Long active = lastActive.get(mob);
		if(active != null && now - active < 2000)
			return false;
		// Close to a player with nothing between them (a zombie stuck behind a fence or wall next to a player is not fighting)
		for(Player p : game.getPlayersInGame())
			if(p.getWorld().equals(mob.getWorld()) && p.getLocation().distanceSquared(mob.getLocation()) <= ENGAGED_RANGE_SQUARED
					&& com.theprogrammingturkey.comz.game.ZombiePathing.canHit(mob, p, null))
			{
				lastActive.put(mob, now);
				return false;
			}
		var config = COMZombies.getPlugin().getConfig();
		long respawnMs = (long) (config.getDouble("config.gameSettings.idleRespawnSeconds", 30) * 1000);
		long killMs = (long) (config.getDouble("config.gameSettings.idleKillSeconds", 120) * 1000);
		long idle = now - lastActive.computeIfAbsent(mob, m -> now);
		if(killMs > 0 && idle >= killMs)
		{
			killMob(mob);
			return true;
		}
		long sinceRespawn = now - lastRespawn.getOrDefault(mob, 0L);
		if(respawnMs > 0 && idle >= respawnMs && com.theprogrammingturkey.comz.game.Denizens.is(mob))
		{
			killMob(mob); // a denizen that found no one goes back into the fog (it isn't owed to the round)
			return true;
		}
		if(respawnMs > 0 && idle >= respawnMs && sinceRespawn >= respawnMs)
		{
			lastRespawn.put(mob, now);
			respawnNearPlayer(mob);
		}
		return false;
	}

	/** Moves the zombie to a spawn near a player, where it rises again and picks its barrier afresh. */
	private void respawnNearPlayer(Mob mob)
	{
		List<Player> players = game.getPlayersInGame();
		if(players.isEmpty())
			return;
		respawnTowards(mob, players.get(COMZombies.rand.nextInt(players.size())));
	}

	/**
	 * Moves the zombie to a spawn near this player (one that feeds the rooms the player can walk to), where it rises again
	 * and picks its barrier afresh: for a zombie that has no way at all to the player from where it is.
	 *
	 * @return whether it was moved
	 */
	public boolean respawnTowards(Mob mob, Player player)
	{
		SpawnPoint point = nearOpenSpawn(player.getLocation(), allowedFor(player));
		return respawnAt(mob, point, player);
	}

	/** Moves the zombie to this spawn, where it rises again (facing towards the player) and picks its barrier afresh. */
	private boolean respawnAt(Mob mob, SpawnPoint point, Player player)
	{
		if(point == null || point.getLocation().getWorld() == null)
			return false;
		lastRespawn.put(mob, System.currentTimeMillis());
		Barrier held = game.barrierManager.heldBy(mob);
		if(held != null)
			held.forget(mob);
		for(Barrier b : game.barrierManager.getBarriers())
			b.forget(mob);
		Location at = point.getLocation().getBlock().getLocation().add(0.5, 0, 0.5);
		mob.setTarget(null);
		com.theprogrammingturkey.comz.game.ZombieAwake.load(at);
		mob.teleport(at);
		com.theprogrammingturkey.comz.game.ZombieBrain.forget(mob);
		Barrier b = game.barrierManager.chooseBarrierFor(mob, point);
		if(b != null)
			b.initBarrier(mob);
		if(mob instanceof org.bukkit.entity.Zombie z)
			com.theprogrammingturkey.comz.game.ZombieRise.start(z, getNearestPlayer(mob));
		return true;
	}

	/**
	 * /z debug zombie: a zombie (of this kind, "" for an ordinary one) right here, rising out of the ground like any other.
	 * It is extra: the round's counts are left as they are (the round still waits for it to die).
	 */
	public Mob spawnDebug(Location at, String kind)
	{
		com.theprogrammingturkey.comz.game.SpecialZombies.forceNext = kind;
		Mob ent = new ZombieSpawner().spawnEntity(game, new SpawnPoint(at, game, org.bukkit.Material.AIR, "debug"), Math.max(1, game.getWave()));
		com.theprogrammingturkey.comz.game.SpecialZombies.forceNext = null;
		if(ent != null)
		{
			mobs.add(ent);
			MobCollision.add(ent);
		}
		return ent;
	}

	/** A mob that is extra to the round (a denizen): one of the match's mobs, but never counted in it. */
	public void addExtra(Mob mob)
	{
		mobs.add(mob);
		MobCollision.add(mob);
		game.scoreboard.update();
	}

	// The players a zombie can go for, worked out once a tick (every zombie asks every tick)
	private int huntableTick = -1;
	private final List<Player> huntable = new ArrayList<>();

	private List<Player> huntable()
	{
		int now = org.bukkit.Bukkit.getCurrentTick();
		if(now != huntableTick)
		{
			huntableTick = now;
			huntable.clear();
			for(Player pl : game.getPlayersInGame())
			{
				if(!pl.isOnline() || pl.isDead() || pl.getGameMode() == GameMode.CREATIVE || pl.getGameMode() == GameMode.SPECTATOR)
					continue;
				if(game.downedPlayerManager.isDownedPlayer(pl))
					continue;
				huntable.add(pl);
			}
		}
		return huntable;
	}

	public Player getNearestPlayer(Entity e)
	{
		Player closestPlayer = null;
		double dist = Double.MAX_VALUE;
		Location at = e.getLocation();
		for(Player pl : huntable())
		{
			if(!pl.getWorld().equals(at.getWorld()))
				continue;
			double dist2 = pl.getLocation().distanceSquared(at); // (squared: same order, no square root)
			if(dist > dist2)
			{
				closestPlayer = pl;
				dist = dist2;
			}
		}
		return closestPlayer;
	}

	public void setSpawnInterval(double interval)
	{
		this.spawnInterval = interval;
	}

	/** Is the spawn in use: always active, in no door's room, or in the room of a door that is open? */
	public boolean isSpawnActive(SpawnPoint point)
	{
		return canSpawn(point);
	}

	/** Spawns whose zombies found no way to any window or player: not used until this server tick. */
	private final java.util.Map<SpawnPoint, Integer> deadEnds = new java.util.HashMap<>();
	private static final int DEAD_END_TICKS = 1200;

	/**
	 * A zombie from this spawn has no way to any open window or to a player (walled in, or its window is in a room that is
	 * still shut): the spawn is not used for a minute (rooms open meanwhile), and it is logged once each time.
	 */
	public void markDeadEnd(SpawnPoint point, String why)
	{
		int now = org.bukkit.Bukkit.getCurrentTick();
		Integer until = deadEnds.get(point);
		if(until == null || until <= now)
			COMZombies.log.info("[MZ] " + game.getName() + ": spawn " + point.getID() + " not used for a minute: " + why);
		deadEnds.put(point, now + DEAD_END_TICKS);
	}

	/**
	 * The spawns zombies for this player may come from: with rooms set up, those of the rooms the player can walk to (see
	 * RoomManager); null = any spawn (no rooms, or the player is in none).
	 */
	private java.util.Set<SpawnPoint> allowedFor(Player player)
	{
		return game.roomManager.allowedSpawnsFor(player);
	}

	private boolean canSpawn(SpawnPoint point)
	{
		if(point == null)
			return false;
		Integer deadUntil = deadEnds.get(point);
		if(deadUntil != null && deadUntil > org.bukkit.Bukkit.getCurrentTick())
			return false;
		if(point.isAlwaysActive())
			return true;
		// In a room some player can walk to: in use even when a door lists it as behind it (a second start behind that door)
		if(game.roomManager.isSpawnInOccupiedArea(point))
			return true;
		boolean isContained = false;
		boolean maySpawn = false;
		for(Door door : game.doorManager.getDoors())
		{
			for(SpawnPoint p : door.getSpawnsInRoomDoorLeadsTo())
			{
				if(p.getLocation().equals(point.getLocation()))
				{
					if(door.isOpened())
						maySpawn = true;
					isContained = true;
				}
			}
		}
		if(!isContained)
			return true;
		return maySpawn;
	}

	public RoundSpawnType nextWave(int wave, final List<Player> players)
	{
		canSpawn = false;
		mobsSpawned = 0;

		if(game.getDogRoundEveryX() != -1 && game.getDogRoundEveryX() != 0 && wave % game.getDogRoundEveryX() == 0)
		{
			mobsToSpawn = 10;
			roundSpawner = roundSpawnerMap.get(RoundSpawnType.HELL_HOUNDS);
			setSpawnInterval(spawnInterval / spawnDelayFactor);
			if(spawnInterval < 0.5)
				spawnInterval = 0.5;
			return RoundSpawnType.HELL_HOUNDS;
		}
		else
		{
			mobsToSpawn = (int) ((wave * 0.15) * 30) + (2 * players.size());
			roundSpawner = roundSpawnerMap.get(RoundSpawnType.REGULAR);
			setSpawnInterval(spawnInterval / spawnDelayFactor);
			if(spawnInterval < 0.5)
				spawnInterval = 0.5;
			return RoundSpawnType.REGULAR;
		}
	}

	public void startWave(int wave)
	{
		canSpawn = true;

		if(game.getPlayersInGame().isEmpty() && game.getStatus() == GameStatus.INGAME)
		{
			this.game.endGame();
			Bukkit.broadcast(Colors.legacy(COMZombies.PREFIX + "SmartSpawn was sent a players list with no players in it! Game was ended"));
			return;
		}
		else if(game.getStatus() != GameStatus.INGAME)
		{
			return;
		}

		this.smartSpawn(wave);
	}

	public int getMobsToSpawn()
	{
		return this.mobsToSpawn;
	}

	public int getMobsSpawned()
	{
		return this.mobsSpawned;
	}

	/** The round's zombies alive (the denizens, extra to the round, are not counted). */
	public int getZombiesAlive()
	{
		int n = 0;
		for(Mob mob : mobs)
			if(!com.theprogrammingturkey.comz.game.Denizens.is(mob))
				n++;
		return n;
	}

	public int getSpawnInterval()
	{
		return (int) this.spawnInterval;
	}

	public boolean isEntitySpawned(Mob ent)
	{
		return this.mobs.contains(ent);
	}

	public void reset()
	{
		this.mobs.clear();
		deadEnds.clear();
		// Per-zombie timers: a zombie that left the list another way would otherwise stay here (and keep its world loaded)
		lastActive.clear();
		farSince.clear();
		lastRespawn.clear();
		lost.clear();
		noOpenSpawnWarned = false;
		extractionDelay = 0;
		this.canSpawn = false;
		this.mobsSpawned = 0;
		this.mobsToSpawn = 0;
		this.spawnInterval = COMZombies.getPlugin().getConfig().getDouble("config.gameSettings.zombieSpawnDelay");
	}

	public String getNewSpawnPointNum()
	{
		return Util.genRandId();
	}
}
