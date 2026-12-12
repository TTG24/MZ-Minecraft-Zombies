package com.theprogrammingturkey.comz.game;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.features.Barrier;
import com.theprogrammingturkey.comz.spawning.RoundSpawner;
import com.theprogrammingturkey.comz.util.ApiCompat;
import com.theprogrammingturkey.comz.util.BloodMessages;
import com.theprogrammingturkey.comz.util.PeacefulArenaMobs;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Denizens: small, fast fog creatures that come out of thick fog at players in a match (config.gameSettings.denizens).
 * They only come where an Ambience fog area is at least minFogDensity thick (5 by default), and only at a player standing
 * in such fog. <b>The retreat:</b> once the player it is after (its nearest) is out of that fog, one runs off away from
 * them (towards thick fog, if there is any about) for a moment and digs itself back into the ground, dirt flying, and is
 * gone (no points, no body). So does one that has itself been out of the thick fog for leaveSeconds, and one whose
 * player went down. Not one on a player's head: it rides them wherever they go.
 *
 * A denizen is a special zombie of kind "denizen" (SpecialZombies: its head marker and "mz_kind", so the client mod and
 * MZMovementPlugin draw it with the mz_denizen model, big head and all) that is a crawler from birth ("mz_crawler", set
 * without the leg-loss gore or fall): it crawls, is shot against its crawling body, and plays the denizen's own crawl
 * animations, at speed times an ordinary zombie's speed. It is one of the match's mobs (the zombie brain hunts with it,
 * shots, knives, nukes and the Wunderwaffe hit it), but it is extra to the round: it is not counted in the zombies left,
 * never holds a round open, takes no place under the zombie cap, drops no power-ups and pays no points.
 *
 * <b>The latch.</b> A denizen never claws: when it reaches a player it leaps up onto their head (LEAP_TICKS, the
 * "latch_leap" act) and clings there ("mz_latched"; the client mod is told on {@link #LATCH_CHANNEL} which player, and
 * draws it on their head), scratching at their face every scratchSeconds for scratchHearts hearts. Only one
 * denizen at a time may be on anyone in a match, and no more come out of the fog while one is. Shots and other players'
 * knives pass it by; the player it is on knocks it off with knifeHits swings of the knife (each lands on it wherever they
 * aim; always that many, whatever the round). If they go down (or leave), it lets go and goes back into the fog.
 *
 * Where the fog is thick is asked of the Ambience plugin (its public densityAt(Location, String), found by reflection, so
 * neither plugin needs the other): without Ambience there are no denizens.
 */
public final class Denizens
{
	public static final String KIND = SpecialZombies.DENIZEN;
	/** On a player's head (the leap is over): MZMovementPlugin plays "latch" for it. */
	public static final String LATCH_META = "mz_latched";
	/** To players with the client mod: the denizen's entity id (int), the player it is on (int, -1 when it let go). */
	public static final String LATCH_CHANNEL = "tacticalmovement:denizen_latch";
	private static final long EVERY = 10;
	/** How far a spot is from the player it comes for (blocks), and how high above or below. */
	private static final int UP_DOWN = 3;
	/** The leap up onto the head (the model's latch_leap is as long), and how far above the straight line it arcs. */
	private static final int LEAP_TICKS = 8;
	private static final double LEAP_ARC = 0.9;
	/** The first scratch, this long after it lands. */
	private static final int FIRST_SCRATCH = 6;
	private static final double SEND_RANGE = 96;

	private static Plugin ambience;
	private static Method densityAt;
	/** Ticks each denizen has been out of thick fog. */
	private static final Map<UUID, Long> outside = new HashMap<>();
	/** When each game (by name) may next get a denizen. */
	private static final Map<String, Long> nextSpawn = new HashMap<>();

	/** A denizen leaping onto, or on, a player. */
	private static final class Latch
	{
		final Game game;
		final Mob mob;
		final Player player;
		final long since;
		final Location from;
		boolean on;
		long nextScratch;

		Latch(Game game, Mob mob, Player player, long since)
		{
			this.game = game;
			this.mob = mob;
			this.player = player;
			this.since = since;
			this.from = mob.getLocation();
		}
	}

	/** By the denizen's id. */
	private static final Map<UUID, Latch> LATCHES = new HashMap<>();

	/** A denizen going back into the ground: running off, then digging in. */
	private static final class Retreat
	{
		final Game game;
		final Mob mob;
		final long since;
		final Location goal;
		/** When it started digging in (-1: still running), where, and what it digs through. */
		long digSince = -1;
		Location hole;
		org.bukkit.block.data.BlockData dirt;

		Retreat(Game game, Mob mob, long since, Location goal)
		{
			this.game = game;
			this.mob = mob;
			this.since = since;
			this.goal = goal;
		}
	}

	/** By the denizen's id. */
	private static final Map<UUID, Retreat> RETREATS = new HashMap<>();
	/** How long it runs before digging in (ticks; sooner when it gets where it was going), how far away it runs (blocks),
	 * and how long digging in takes. */
	private static final int RUN_TICKS = 30, RUN_DISTANCE = 8, DIG_TICKS = 24;
	/** True while a scratch's damage is being dealt (EntityListener: scratchHearts hearts). */
	public static boolean scratching;

	private Denizens()
	{
	}

	public static void start(Plugin plugin)
	{
		plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, LATCH_CHANNEL);
		plugin.getServer().getPluginManager().registerEvents(new Listener()
		{
			/**
			 * A denizen's health is only taken by hurt() (knife swings, shots...), which gives it its death: the client mod leaves
			 * its body, and players without the mod see its death animation. Anything else that would hurt a 3-health mob (a
			 * wall it is pressed into, cramming, a stray blast...) would kill it Minecraft's way, tipping over as an ordinary
			 * zombie, so it doesn't land. (The void, /kill and plugin-made damage still do.)
			 */
			@EventHandler(priority = org.bukkit.event.EventPriority.HIGH, ignoreCancelled = true)
			public void onDamage(org.bukkit.event.entity.EntityDamageEvent event)
			{
				if(!is(event.getEntity()))
					return;
				switch(event.getCause())
				{
					case VOID, KILL, SUICIDE, CUSTOM, WORLD_BORDER ->
					{
					}
					default -> event.setCancelled(true);
				}
			}

			/** A player starting to see a denizen that is on someone: their client is told too, once it has the denizen. */
			@EventHandler
			public void onTrack(io.papermc.paper.event.player.PlayerTrackEntityEvent event)
			{
				if(is(event.getEntity()))
					tellKind(event.getPlayer(), event.getEntity()); // whoever starts to see one is told what it is
				Latch l = LATCHES.get(event.getEntity().getUniqueId());
				if(l == null || !l.on)
					return;
				Player p = event.getPlayer();
				Bukkit.getScheduler().runTask(plugin, () ->
				{
					if(p.isOnline() && l.mob.isValid() && LATCHES.get(l.mob.getUniqueId()) == l)
						sendLatch(p, l.mob, l.player);
				});
			}
		}, plugin);
		Bukkit.getScheduler().runTaskTimer(plugin, Denizens::tick, 40L, EVERY);
		Bukkit.getScheduler().runTaskTimer(plugin, Denizens::follow, 1L, 1L);
		Bukkit.getScheduler().runTaskTimer(plugin, Denizens::retreats, 1L, 1L);
	}

	/** SpecialZombies' zombie_act action 4: "this entity is a denizen" (the client can't count on reading its head marker). */
	private static final byte ACT_IS_DENIZEN = 4;

	/** Tells one player's client (with the mod) that this entity is a denizen, so a body it leaves keeps the look. */
	private static void tellKind(Player to, Entity denizen)
	{
		if(!com.theprogrammingturkey.comz.util.ModChannels.has(to, SpecialZombies.CHANNEL))
			return;
		to.sendPluginMessage(COMZombies.getPlugin(), SpecialZombies.CHANNEL,
				ByteBuffer.allocate(5).putInt(denizen.getEntityId()).put(ACT_IS_DENIZEN).array());
	}

	/** Is this one of the denizens? */
	public static boolean is(Entity e)
	{
		return e != null && KIND.equals(SpecialZombies.kindOf(e));
	}

	/** Is this denizen leaping onto, or on, a player? (Shots and other players' knives pass it by; it walks nowhere.) */
	public static boolean isLatched(Entity e)
	{
		return e != null && LATCHES.containsKey(e.getUniqueId());
	}

	/** Is this denizen running off to dig back into the ground (Denizens moves it: the zombie brain leaves it be)? */
	public static boolean isRetreating(Entity e)
	{
		return e != null && RETREATS.containsKey(e.getUniqueId());
	}

	/** The player this denizen is leaping onto or on, or null. */
	public static Player latchedTo(Entity e)
	{
		Latch l = e == null ? null : LATCHES.get(e.getUniqueId());
		return l == null ? null : l.player;
	}

	/** The denizen leaping onto, or on, this player, or null. */
	public static Mob on(Player player)
	{
		Latch l = latchOn(player);
		return l == null ? null : l.mob;
	}

	private static Latch latchOn(Player player)
	{
		for(Latch l : LATCHES.values())
			if(l.player.equals(player))
				return l;
		return null;
	}

	private static boolean anyLatchIn(Game game)
	{
		for(Latch l : LATCHES.values())
			if(l.game == game)
				return true;
		return false;
	}

	// ---------------------------------------------------------------------------------------------------- settings

	private static ConfigurationSection settings()
	{
		return COMZombies.getPlugin().getConfig().getConfigurationSection("config.gameSettings.denizens");
	}

	private static double setting(String key, double def)
	{
		ConfigurationSection s = settings();
		return s == null ? def : s.getDouble(key, def);
	}

	private static boolean enabled()
	{
		ConfigurationSection s = settings();
		return s == null || s.getBoolean("enabled", true);
	}

	/** A scratch's damage in health points: scratchHearts hearts, whatever the round or perks. */
	public static double scratchDamage()
	{
		return Math.max(0, setting("scratchHearts", 1) * 2);
	}

	/** Its health: one knife swing takes one off. */
	private static int knifeHits()
	{
		return Math.max(1, (int) Math.round(setting("knifeHits", 3)));
	}

	// --------------------------------------------------------------------------------------------------------- fog

	/** How thick the Ambience fog is at this block (0 when none), or -1 when the Ambience plugin isn't there to ask. */
	public static double fog(Location at)
	{
		Plugin p = Bukkit.getPluginManager().getPlugin("Ambience");
		if(p == null || !p.isEnabled())
			return -1;
		try
		{
			if(p != ambience)
			{
				densityAt = p.getClass().getMethod("densityAt", Location.class, String.class);
				ambience = p;
			}
			return ((Number) densityAt.invoke(p, at, "fog")).doubleValue();
		}
		catch(ReflectiveOperationException | RuntimeException e)
		{
			if(p != ambience || densityAt != null)
				COMZombies.log.warning("[MZ] Cannot ask Ambience how thick its fog is (an Ambience older than 1.8.0?): " + e);
			ambience = p;
			densityAt = null;
			return -1;
		}
	}

	private static boolean thick(Location at)
	{
		return fog(at) >= setting("minFogDensity", 5);
	}

	// ------------------------------------------------------------------------------------------------------ ticking

	private static void tick()
	{
		long now = Bukkit.getCurrentTick();
		Set<UUID> alive = new HashSet<>();
		boolean on = enabled();
		for(Game game : GameManager.INSTANCE.getGames())
		{
			if(game.getStatus() != Game.GameStatus.INGAME)
				continue;
			List<Mob> mine = new ArrayList<>();
			for(Mob mob : new ArrayList<>(game.spawnManager.getEntities()))
				if(is(mob) && mob.isValid())
					mine.add(mob);
			// Its player out of the thick fog, or itself out of it too long: back into the ground (not one on a player: it
			// rides them wherever they go)
			long leave = (long) (setting("leaveSeconds", 6) * 20);
			for(Mob d : mine)
			{
				alive.add(d.getUniqueId());
				if(isRetreating(d) || isLatched(d) || com.theprogrammingturkey.comz.game.features.ZombieBurn.isBurning(d))
				{
					outside.remove(d.getUniqueId());
					continue;
				}
				Player hunted = game.spawnManager.getNearestPlayer(d);
				if(hunted == null || !(thick(hunted.getLocation()) || thick(hunted.getLocation().add(0, 1, 0))))
				{
					retreat(game, d, hunted);
					continue;
				}
				if(thick(d.getLocation()) || thick(d.getLocation().add(0, 1, 0)))
					outside.remove(d.getUniqueId());
				else if(outside.merge(d.getUniqueId(), EVERY, Long::sum) >= leave)
					retreat(game, d, hunted);
			}
			// None come out while one is on someone
			if(!on || game.getWave() < setting("fromRound", 1) || now < nextSpawn.getOrDefault(game.getName(), 0L) || anyLatchIn(game))
				continue;
			int players = game.getPlayersInGame().size();
			int cap = (int) (setting("maxAlive", 3) + setting("perExtraPlayer", 1) * Math.max(0, players - 1));
			if(mine.size() >= cap)
				continue;
			double seconds = setting("spawnSeconds", 4);
			nextSpawn.put(game.getName(), now + Math.max(EVERY, (long) (seconds * 20 * (0.75 + COMZombies.rand.nextDouble() * 0.5))));
			List<Player> in = new ArrayList<>();
			for(Player p : game.getPlayersInGame())
				if(p.isOnline() && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR && !game.downedPlayerManager.isDownedPlayer(p)
						&& thick(p.getLocation()))
					in.add(p);
			Collections.shuffle(in, COMZombies.rand);
			for(Player p : in)
			{
				Location spot = findSpot(game, p);
				if(spot != null)
				{
					spawn(game, spot, p);
					break;
				}
			}
		}
		outside.keySet().retainAll(alive);
		if(now % 1200 == 0)
			nextSpawn.keySet().removeIf(name -> GameManager.INSTANCE.getGame(name) == null);
	}

	/**
	 * Somewhere in the thick fog a little way from the player that they can walk to from where they stand (so it can walk
	 * to them: not behind a window or a closed door), preferably out of their sight; or null.
	 */
	static Location findSpot(Game game, Player player)
	{
		Location at = player.getLocation();
		World world = at.getWorld();
		int near = (int) setting("minDistance", 6), far = Math.max(near + 1, (int) setting("maxDistance", 14));
		Set<Block> walls = new HashSet<>();
		for(Barrier b : game.barrierManager.getBarriers())
			for(Block block : b.getBlocks())
				walls.add(world.getBlockAt(block.getX(), block.getY(), block.getZ()));
		int maxDrop = Math.max(3, Math.min(32, COMZombies.getPlugin().getConfig().getInt("config.gameSettings.zombieSafeFallDistance", 16)));
		Set<Long> cells = ZombiePathing.reachable(world, List.of(at), at.clone().add(-far, -UP_DOWN, -far), at.clone().add(far, UP_DOWN, far),
				walls, null, maxDrop);
		Vector facing = at.getDirection().setY(0);
		if(facing.lengthSquared() > 1.0E-4)
			facing.normalize();
		Map<Long, Double> floors = new HashMap<>();
		Location fallback = null;
		for(int attempt = 0; attempt < 60; attempt++)
		{
			double angle = COMZombies.rand.nextDouble() * Math.PI * 2;
			double dist = near + COMZombies.rand.nextDouble() * (far - near);
			int x = (int) Math.floor(at.getX() + Math.cos(angle) * dist), z = (int) Math.floor(at.getZ() + Math.sin(angle) * dist);
			for(int dy = 0; dy <= UP_DOWN * 2; dy++)
			{
				int y = at.getBlockY() + (dy % 2 == 0 ? dy / 2 : -(dy + 1) / 2);
				if(!cells.contains(ZombiePathing.cellKey(x, y, z)))
					continue;
				double floor = ZombiePathing.floorAt(world, x, y, z, floors);
				if(Double.isNaN(floor))
					continue;
				Location spot = new Location(world, x + 0.5, floor, z + 0.5);
				if(!thick(spot))
					continue;
				// Best out of sight: behind them, or where something is in the way
				Vector to = spot.toVector().subtract(at.toVector()).setY(0).normalize();
				boolean seen = to.dot(facing) > 0.3 && player.hasLineOfSight(spot.clone().add(0, 0.5, 0));
				if(!seen)
					return spot;
				if(fallback == null)
					fallback = spot;
			}
		}
		return fallback;
	}

	/** A denizen comes up out of the fog here, after this player (or the nearest one when null). */
	public static Mob spawn(Game game, Location spot, Player at)
	{
		Zombie z = RoundSpawner.ownSpawn(() -> spot.getWorld().spawn(spot, Zombie.class, false, d ->
		{
			PeacefulArenaMobs.prepare(d);
			d.setRemoveWhenFarAway(false);
			d.setAdult();
			d.setMetadata("mz_zombie", new FixedMetadataValue(COMZombies.getPlugin(), true));
			d.setMetadata(SpecialZombies.META, new FixedMetadataValue(COMZombies.getPlugin(), KIND));
			// A crawler from birth: no gore, no fall (Crawlers.make is for legs blown off)
			d.setMetadata(Crawlers.META, new FixedMetadataValue(COMZombies.getPlugin(), true));
			if(d.getEquipment() != null)
				d.getEquipment().clear();
			SpecialZombies.mark(d);
		}));
		// knifeHits health, whatever the round: each knife swing takes one (hurt)
		float health = knifeHits();
		AttributeInstance max = z.getAttribute(ApiCompat.MAX_HEALTH);
		if(max != null)
			max.setBaseValue(health);
		z.setHealth(health);
		AttributeInstance speed = z.getAttribute(ApiCompat.MOVEMENT_SPEED);
		if(speed != null)
			speed.setBaseValue(speed.getBaseValue() * setting("speed", 1.6));
		if(ApiCompat.SAFE_FALL_DISTANCE != null)
		{
			AttributeInstance fall = z.getAttribute(ApiCompat.SAFE_FALL_DISTANCE);
			if(fall != null)
				fall.setBaseValue(COMZombies.getPlugin().getConfig().getDouble("config.gameSettings.zombieSafeFallDistance", 16));
		}
		if(ApiCompat.FALL_DAMAGE_MULTIPLIER != null)
		{
			AttributeInstance fall = z.getAttribute(ApiCompat.FALL_DAMAGE_MULTIPLIER);
			if(fall != null)
				fall.setBaseValue(0);
		}
		game.spawnManager.addExtra(z);
		for(Player viewer : z.getWorld().getPlayers())
			if(viewer.getLocation().distanceSquared(z.getLocation()) <= SEND_RANGE * SEND_RANGE)
				tellKind(viewer, z);
		Player target = at != null ? at : game.spawnManager.getNearestPlayer(z);
		if(target != null)
			z.lookAt(target);
		// Out of the fog: a burst of it, and its screech
		Location c = spot.clone().add(0, 0.4, 0);
		spot.getWorld().spawnParticle(Particle.LARGE_SMOKE, c, 30, 0.5, 0.3, 0.5, 0.02);
		spot.getWorld().spawnParticle(Particle.ASH, c, 40, 0.6, 0.4, 0.6, 0);
		spot.getWorld().playSound(spot, "mz:denizen_screech", SoundCategory.HOSTILE, 1.6f, 0.95f + COMZombies.rand.nextFloat() * 0.1f);
		return z;
	}

	/** Gone from the match (no points, no body). */
	static void dissolve(Game game, Mob mob)
	{
		outside.remove(mob.getUniqueId());
		RETREATS.remove(mob.getUniqueId());
		ZombieBrain.forget(mob);
		SpecialZombies.forget(mob);
		game.spawnManager.killMob(mob);
	}

	/**
	 * It goes back into the ground: a screech, then it runs off away from `from` (the player it was after; null: any way),
	 * towards thick fog if there is some that way, and digs in ({@link #retreats}).
	 */
	static void retreat(Game game, Mob mob, Player from)
	{
		if(isRetreating(mob) || isLatched(mob) || !mob.isValid())
			return;
		outside.remove(mob.getUniqueId());
		Location at = mob.getLocation();
		Vector away = from != null && from.getWorld() == at.getWorld() ? at.toVector().subtract(from.getLocation().toVector()).setY(0) : new Vector();
		if(away.lengthSquared() < 1.0E-4)
			away = new Vector(COMZombies.rand.nextDouble() - 0.5, 0, COMZombies.rand.nextDouble() - 0.5);
		away.normalize();
		// of a few ways roughly away from them, one into thick fog if there is one
		Location goal = null;
		for(int i = 0; i < 7 && goal == null; i++)
		{
			double turn = (i == 0 ? 0 : (i % 2 == 0 ? 1 : -1) * ((i + 1) / 2) * 0.45);
			Vector dir = away.clone().rotateAroundY(turn);
			Location spot = at.clone().add(dir.multiply(RUN_DISTANCE));
			if(thick(spot) || thick(spot.clone().add(0, 1, 0)))
				goal = spot;
		}
		if(goal == null)
			goal = at.clone().add(away.clone().multiply(RUN_DISTANCE));
		RETREATS.put(mob.getUniqueId(), new Retreat(game, mob, Bukkit.getCurrentTick(), goal));
		// (not ZombieBrain.forget: a brain starting afresh stops the mob's pathfinding before it sees it is retreating)
		mob.getPathfinder().moveTo(goal, 1.25);
		mob.getWorld().playSound(at, "mz:denizen_screech", SoundCategory.HOSTILE, 1.2f, 0.75f + COMZombies.rand.nextFloat() * 0.1f);
	}

	/** Every tick: the denizens going back into the ground run off, then dig in, sinking out of sight with dirt flying. */
	private static void retreats()
	{
		if(RETREATS.isEmpty())
			return;
		long now = Bukkit.getCurrentTick();
		for(Retreat r : new ArrayList<>(RETREATS.values()))
		{
			Mob d = r.mob;
			if(!d.isValid() || d.isDead() || r.game.getStatus() != Game.GameStatus.INGAME)
			{
				RETREATS.remove(d.getUniqueId());
				continue;
			}
			if(r.digSince < 0)
			{
				long ran = now - r.since;
				boolean there = d.getLocation().distanceSquared(r.goal) < 2.0;
				if(ran < RUN_TICKS && !there && (ran < 6 || d.getPathfinder().hasPath()))
				{
					if(ran % 10 == 0)
						d.getPathfinder().moveTo(r.goal, 1.25);
					continue;
				}
				// digging in, where it stands (on the ground: it drops first if it's in the air)
				if(!d.isOnGround() && ran < RUN_TICKS + 20)
					continue;
				d.getPathfinder().stopPathfinding();
				d.setAI(false);
				d.setGravity(false);
				d.setVelocity(new Vector());
				r.digSince = now;
				r.hole = d.getLocation();
				Block ground = r.hole.clone().subtract(0, 0.2, 0).getBlock();
				r.dirt = ground.getType().isSolid() ? ground.getBlockData() : Material.DIRT.createBlockData();
				d.getWorld().playSound(r.hole, r.dirt.getSoundGroup().getBreakSound(), SoundCategory.HOSTILE, 1.0f, 0.8f);
				continue;
			}
			long t = now - r.digSince;
			if(t >= DIG_TICKS)
			{
				d.getWorld().spawnParticle(Particle.BLOCK, r.hole.clone().add(0, 0.1, 0), 18, 0.3, 0.05, 0.3, 0.1, r.dirt);
				dissolve(r.game, d);
				continue;
			}
			// down into the ground, head first (it's a crawler: low already), quicker as it goes, wriggling a little
			double k = (t + 1) / (double) DIG_TICKS;
			Location at = r.hole.clone().subtract(0, 1.1 * k * k, 0);
			at.setYaw(r.hole.getYaw() + (float) Math.sin(t * 1.3) * 12f);
			at.setPitch(0);
			d.teleport(at);
			d.setFallDistance(0);
			if(t % 2 == 0)
				d.getWorld().spawnParticle(Particle.BLOCK, r.hole.clone().add(0, 0.1, 0), 10, 0.3, 0.05, 0.3, 0.15, r.dirt);
			if(t % 5 == 0)
				d.getWorld().playSound(r.hole, r.dirt.getSoundGroup().getHitSound(), SoundCategory.HOSTILE, 0.9f, 0.6f + COMZombies.rand.nextFloat() * 0.3f);
		}
	}

	// ------------------------------------------------------------------------------------------------------- latching

	/**
	 * A denizen within reach of a player (ZombieBrain, where a zombie would claw): it leaps onto their head, unless one is
	 * already on someone in the match (it waits about them then) or they are down.
	 */
	public static void attack(Game game, Mob mob, Player player)
	{
		if(isLatched(mob) || anyLatchIn(game) || game.downedPlayerManager.isDownedPlayer(player) || !player.isOnline()
				|| player.getGameMode() == GameMode.SPECTATOR)
			return;
		long now = Bukkit.getCurrentTick();
		Latch l = new Latch(game, mob, player, now);
		LATCHES.put(mob.getUniqueId(), l);
		mob.getPathfinder().stopPathfinding();
		mob.setGravity(false);
		mob.setCollidable(false);
		// (its health is only taken by hurt: no suffocating in a low ceiling over the player's head)
		mob.setInvulnerable(true);
		outside.remove(mob.getUniqueId());
		game.spawnManager.markActive(mob);
		SpecialZombies.act(mob, 3, "latch_leap");
		mob.getWorld().playSound(mob.getLocation(), "mz:denizen_screech", SoundCategory.HOSTILE, 1.3f, 1.15f + COMZombies.rand.nextFloat() * 0.1f);
	}

	/** Every tick: each latched denizen leaps / rides along on its player's head, and scratches. */
	private static void follow()
	{
		if(LATCHES.isEmpty())
			return;
		long now = Bukkit.getCurrentTick();
		for(Latch l : new ArrayList<>(LATCHES.values()))
		{
			Mob d = l.mob;
			Player p = l.player;
			if(!d.isValid() || d.isDead())
			{
				release(l, false);
				continue;
			}
			if(l.game.getStatus() != Game.GameStatus.INGAME || !p.isOnline() || p.isDead() || p.getWorld() != d.getWorld()
					|| !l.game.getPlayersInGame().contains(p) || l.game.downedPlayerManager.isDownedPlayer(p)
					|| p.getGameMode() == GameMode.SPECTATOR)
			{
				// They went down (or left): it lets go, drops off them and goes back into the ground
				release(l, true);
				place(d, landing(p));
				retreat(l.game, d, p);
				continue;
			}
			Location head = headOf(p);
			long t = now - l.since;
			if(t < LEAP_TICKS)
			{
				// The leap: an arc from where it was up onto their head, facing them
				double k = (t + 1) / (double) LEAP_TICKS;
				Vector line = head.toVector().subtract(l.from.toVector());
				Location at = l.from.clone().add(line.clone().multiply(k)).add(0, Math.sin(k * Math.PI) * LEAP_ARC, 0);
				Vector flat = line.clone().setY(0);
				if(flat.lengthSquared() > 1.0E-4)
					at.setDirection(flat);
				at.setPitch(0);
				place(d, at);
				continue;
			}
			place(d, head);
			if(!l.on)
			{
				l.on = true;
				l.nextScratch = now + FIRST_SCRATCH;
				d.setMetadata(LATCH_META, new FixedMetadataValue(COMZombies.getPlugin(), p.getUniqueId().toString()));
				for(Player viewer : d.getWorld().getPlayers())
					if(viewer.getLocation().distanceSquared(d.getLocation()) <= SEND_RANGE * SEND_RANGE)
						sendLatch(viewer, d, p);
			}
			if(now >= l.nextScratch)
			{
				l.nextScratch = now + Math.max(4, Math.round(setting("scratchSeconds", 1) * 20));
				scratch(l);
			}
		}
	}

	/** Where a denizen on this player is: on top of their head, facing their way. */
	private static Location headOf(Player p)
	{
		Location at = p.getLocation().add(0, p.getHeight(), 0);
		at.setYaw(p.getBodyYaw());
		at.setPitch(0);
		return at;
	}

	private static void place(Mob d, Location at)
	{
		d.teleport(at);
		d.setBodyYaw(at.getYaw());
		d.setVelocity(new Vector());
		d.setFallDistance(0);
	}

	/** It rakes their face: scratchHearts hearts (EntityListener), with the claw's growl. */
	private static void scratch(Latch l)
	{
		Player p = l.player;
		DamageSource source = DamageSource.builder(DamageType.MOB_ATTACK).withDirectEntity(l.mob).build();
		scratching = true;
		PeacefulArenaMobs.dealingCheckedHit = true;
		try
		{
			p.damage(1, source); // EntityListener sets it to scratchHearts hearts and handles downing
		}
		finally
		{
			scratching = false;
			PeacefulArenaMobs.dealingCheckedHit = false;
		}
		l.game.spawnManager.markActive(l.mob);
		Location face = p.getEyeLocation().add(p.getEyeLocation().getDirection().multiply(0.3));
		p.getWorld().spawnParticle(Particle.BLOCK, face, 8, 0.15, 0.15, 0.15, 0, Material.REDSTONE_BLOCK.createBlockData());
	}

	/** It is off them (knocked off, or letting go): back to an ordinary mob. */
	private static void release(Latch l, boolean alive)
	{
		LATCHES.remove(l.mob.getUniqueId());
		if(l.on)
		{
			l.mob.removeMetadata(LATCH_META, COMZombies.getPlugin());
			for(Player viewer : l.mob.getWorld().getPlayers())
				sendLatch(viewer, l.mob, null);
		}
		if(alive && l.mob.isValid())
		{
			l.mob.setGravity(true);
			l.mob.setCollidable(true);
			l.mob.setInvulnerable(false);
		}
	}

	private static void sendLatch(Player to, Mob denizen, Player on)
	{
		if(!com.theprogrammingturkey.comz.util.ModChannels.has(to, LATCH_CHANNEL))
			return;
		byte[] data = ByteBuffer.allocate(8).putInt(denizen.getEntityId()).putInt(on == null ? -1 : on.getEntityId()).array();
		to.sendPluginMessage(COMZombies.getPlugin(), LATCH_CHANNEL, data);
	}

	// ------------------------------------------------------------------------------------------------------- knives

	/**
	 * A knife swing by a player a denizen is on (or leaping onto): it lands on that denizen, wherever they aimed. True when it
	 * did (KnifeListener does nothing more with the swing).
	 */
	public static boolean knife(Player player, Game game)
	{
		Latch l = latchOn(player);
		if(l == null || l.game != game || !l.mob.isValid())
			return false;
		Location eye = player.getEyeLocation();
		Vector dir = eye.getDirection().normalize();
		BloodMessages.nextHit(eye.toVector().add(new Vector(0, 0.45, 0)).add(dir.clone().multiply(0.2)), dir, BloodMessages.SLASH);
		game.damageMob(l.mob, player, 1f, false, true);
		player.getWorld().playSound(player.getLocation(), "mz:knife_slash", SoundCategory.PLAYERS, 1.0F, 1.0F);
		player.setMetadata("mz_melee_hit", new FixedMetadataValue(COMZombies.getPlugin(), Bukkit.getCurrentTick()));
		return true;
	}

	/**
	 * Game.damageMob, for a denizen: a knife swing takes exactly one of its knifeHits, anything else its damage (no
	 * Insta-Kill: always the same number of swings). No points either way. True when that killed it (the caller plays the
	 * death and removes it); one on a player is knocked off onto the ground in front of them first.
	 */
	public static boolean hurt(Game game, Mob mob, float damage, boolean knife)
	{
		double left = mob.getHealth() - (knife ? 1 : damage);
		BloodMessages.hit(mob, left < 0.5);
		if(left >= 0.5)
		{
			mob.setHealth(left);
			mob.getWorld().playSound(mob.getLocation(), org.bukkit.Sound.ENTITY_ZOMBIE_HURT, SoundCategory.HOSTILE, 1f, 1.7f);
			return false;
		}
		Latch l = LATCHES.get(mob.getUniqueId());
		if(l != null)
		{
			release(l, false);
			place(mob, landing(l.player));
		}
		outside.remove(mob.getUniqueId());
		RETREATS.remove(mob.getUniqueId());
		ZombieBrain.forget(mob);
		SpecialZombies.forget(mob);
		return true;
	}

	/** If it is a denizen on someone's head (or leaping at them), it lets go, onto the ground in front of them (the Nuke). */
	public static void letGo(Mob mob)
	{
		Latch l = LATCHES.get(mob.getUniqueId());
		if(l == null)
			return;
		release(l, true);
		place(mob, landing(l.player));
	}

	/** Where a knocked-off denizen lands: on the ground just in front of the player, or at their feet if that's in a wall. */
	private static Location landing(Player p)
	{
		Location at = p.getLocation();
		Vector ahead = at.getDirection().setY(0);
		if(ahead.lengthSquared() > 1.0E-4)
		{
			Location front = at.clone().add(ahead.normalize().multiply(0.9));
			if(front.getBlock().isPassable() && front.clone().add(0, 0.5, 0).getBlock().isPassable())
				at = front;
		}
		at.setYaw(p.getBodyYaw() + 180);
		at.setPitch(0);
		return at;
	}
}
