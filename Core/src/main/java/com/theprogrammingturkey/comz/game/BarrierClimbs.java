package com.theprogrammingturkey.comz.game;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.features.Barrier;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Zombies getting in over a broken barrier's fence ({@link BarrierFences#keepsFence}: the fence stays, only the boards
 * over it come off). A zombie held to the barrier that comes up to the fence on its side climbs over it side on, one of
 * three ways (barrier_climb_1..3): a hand on the rail, leaning away, a leg swung over sideways; ducking under the window's
 * top as its weight goes over; the other leg carried round as it turns to face in, and off at the players. A
 * sprinter still running in when it gets there dives over it instead, hands on the rail, and lands running
 * (barrier_vault). The server moves it along the animation's path as it plays (the client mod plays it from act 16 / 17,
 * MZMovementPlugin from "mz_act"); then it is in, and goes for the players.
 * <p>
 * The paths are BARRIER_CLIMB_PATH and BARRIER_VAULT_PATH of the zombie model's animations (MZ-Movement's
 * tools/models/zombie_anims.py): (seconds, blocks out from the middle of the fence on the zombies' side, the feet's
 * height above the floor). Keep the two in step.
 */
public final class BarrierClimbs implements Listener
{
	/** 1 and 2 (2 is 1 mirrored, the other leg leading) and 3 (quicker): barrier_climb_1..3. */
	static final double[][] CLIMB = {{0.0, 0.85, 0.0}, {0.3, 0.68, 0.33}, {0.45, 0.6, 0.39}, {0.6, 0.5, 0.4},
			{0.9, 0.08, 0.39}, {1.05, -0.08, 0.37}, {1.2, -0.3, 0.35}, {1.35, -0.55, 0.3}, {1.5, -0.68, 0.12},
			{1.7, -0.92, 0.0}};
	static final double[][] CLIMB3 = {{0.0, 0.85, 0.0}, {0.246, 0.68, 0.33}, {0.369, 0.6, 0.39}, {0.492, 0.5, 0.4},
			{0.738, 0.08, 0.39}, {0.861, -0.08, 0.37}, {0.984, -0.3, 0.35}, {1.107, -0.55, 0.3}, {1.23, -0.68, 0.12},
			{1.394, -0.92, 0.0}};
	static final double[][] VAULT = {{0.0, 1.9, 0.0}, {0.15, 1.25, 0.12}, {0.32, 0.5, 0.55}, {0.48, -0.3, 0.6},
			{0.65, -1.05, 0.05}, {0.8, -1.6, 0.0}};
	/** How near the fence (blocks out from its middle) a zombie climbs, and a sprinter running in dives (no nearer than VAULT_MIN). */
	private static final double CLIMB_FROM = 1.35, VAULT_FROM = 2.4, VAULT_MIN = 1.4;
	/** Two zombies climb over side by side only this far apart (blocks along the fence). */
	private static final double LANE = 0.65;
	/** The client mod's acts: climbing over one of three ways (barrier_climb_1, _2, _3), and the sprinter's dive. */
	private static final int[] ACT_CLIMB = {16, 18, 19};
	private static final int ACT_VAULT = 17;

	/** One zombie on its way over: the fence's frame (way out, its middle's coordinate along it), where along it, and how it started. */
	private record Climb(Barrier barrier, double[][] path, long start, int nx, int nz, double plane, double lane, double lat0,
						 double out0, double y0, double dy0, double inside)
	{
	}

	private static final Map<UUID, Climb> CLIMBS = new HashMap<>();
	private static long tick;

	/**
	 * A zombie at its broken window that the checks below keep from starting over (when it first was, in ticks, and why):
	 * walking to a spot never lands exactly on it, and one that stopped a little beside the opening, or a little high or
	 * already in the fence, stood there for good, its brain sure it had arrived and this sure it hadn't. After NUDGE_AFTER
	 * it is started over anyway, from where it is (the climb's first stretch brings it into place), and that is logged.
	 */
	private record Waiting(long since, String why)
	{
	}

	private static final Map<UUID, Waiting> WAITING = new HashMap<>();
	private static final int NUDGE_AFTER = 30;
	/** How near the window a zombie counts as at it, for that (along the fence beyond the opening; up or down). */
	private static final double AT_BESIDE = 0.8, AT_HEIGHT = 1.3;
	/** How far beside the opening a zombie's middle may be and still start over normally: its body is still in front of it. */
	private static final double BODY_HALF = 0.3;

	/** Why this zombie, at its broken window, has not started over (for /zombies debug zombies), or null. */
	public static String waitingWhy(Entity e)
	{
		Waiting w = WAITING.get(e.getUniqueId());
		return w == null ? null : w.why();
	}

	private BarrierClimbs()
	{
	}

	public static void start(Plugin plugin)
	{
		Bukkit.getPluginManager().registerEvents(new BarrierClimbs(), plugin);
		COMZombies.scheduleTask(1, 1, BarrierClimbs::tick);
	}

	/** Is this zombie on its way over a fence (moved by this, not by its brain)? */
	public static boolean holds(Entity e)
	{
		return CLIMBS.containsKey(e.getUniqueId());
	}

	public static void clearAll()
	{
		WAITING.clear();
		for(UUID id : CLIMBS.keySet())
			if(Bukkit.getEntity(id) instanceof Mob m && m.isValid())
				m.setGravity(true);
		CLIMBS.clear();
	}

	private static void tick()
	{
		tick++;
		for(Iterator<Map.Entry<UUID, Climb>> it = CLIMBS.entrySet().iterator(); it.hasNext(); )
		{
			Map.Entry<UUID, Climb> e = it.next();
			Climb c = e.getValue();
			if(!(Bukkit.getEntity(e.getKey()) instanceof Mob mob) || !mob.isValid() || mob.isDead()
					|| c.barrier().getGame().getStatus() != Game.GameStatus.INGAME)
			{
				if(Bukkit.getEntity(e.getKey()) instanceof Mob m)
					m.setGravity(true);
				it.remove();
				continue;
			}
			WAITING.remove(e.getKey());
			if(move(mob, c))
			{
				it.remove();
				mob.setGravity(true);
				mob.setFallDistance(0);
				// on in, at the players: a sprinter's dive keeps its speed, one that climbed sets off
				double push = c.path() == VAULT ? 0.3 : 0.15;
				mob.setVelocity(new Vector(-c.nx() * push, 0, -c.nz() * push));
				c.barrier().climbedIn(mob);
			}
		}
		java.util.Set<UUID> seen = new java.util.HashSet<>();
		for(Game game : GameManager.INSTANCE.getGames())
		{
			if(game.getStatus() != Game.GameStatus.INGAME)
				continue;
			for(Mob mob : game.spawnManager.getEntities())
			{
				if(!mob.isValid() || mob.isDead() || CLIMBS.containsKey(mob.getUniqueId()) || !mob.hasAI())
					continue;
				Barrier b = game.barrierManager.heldBy(mob);
				if(b != null && b.getStage() >= 5 && BarrierFences.keepsFence(b))
				{
					seen.add(mob.getUniqueId());
					tryStart(mob, b);
				}
			}
		}
		// gone, released, climbing, or its window repaired: no longer waiting
		WAITING.keySet().retainAll(seen);
	}

	private static double keyed(double[][] path, int column, double s)
	{
		if(s <= path[0][0])
			return path[0][column];
		for(int i = 1; i < path.length; i++)
			if(s <= path[i][0])
			{
				double t = (s - path[i - 1][0]) / (path[i][0] - path[i - 1][0]);
				return path[i - 1][column] + (path[i][column] - path[i - 1][column]) * smooth(t);
			}
		return path[path.length - 1][column];
	}

	private static double smooth(double x)
	{
		x = Math.max(0, Math.min(1, x));
		return x * x * (3 - 2 * x);
	}

	/** Starts the zombie over the fence if it has come up to it on its side (and there is room beside any already on it). */
	private static void tryStart(Mob mob, Barrier b)
	{
		BlockFace side = b.getZombieSide();
		int nx = side.getModX(), nz = side.getModZ();
		if(nx == 0 && nz == 0)
			return;
		double lo0 = Double.MAX_VALUE, hi0 = -Double.MAX_VALUE, lo1 = Double.MAX_VALUE, hi1 = -Double.MAX_VALUE;
		int y0 = Integer.MAX_VALUE;
		for(Block k : b.getBlocks())
		{
			double n = nx != 0 ? k.getX() : k.getZ(), l = nx != 0 ? k.getZ() : k.getX();
			lo0 = Math.min(lo0, n);
			hi0 = Math.max(hi0, n + 1);
			lo1 = Math.min(lo1, l);
			hi1 = Math.max(hi1, l + 1);
			y0 = Math.min(y0, k.getY());
		}
		Location at = mob.getLocation();
		double plane = (lo0 + hi0) / 2, sign = nx != 0 ? nx : nz;
		double out = ((nx != 0 ? at.getX() : at.getZ()) - plane) * sign;
		double lat = nx != 0 ? at.getZ() : at.getX();
		double dy = at.getY() - y0;
		double beside = Math.max(lo1 - lat, lat - hi1);          // how far its middle is past the opening's end (< 0: in front of it)
		boolean running = mob.hasMetadata(ZombieSounds.SPRINTER) && !Crawlers.isCrawler(mob) && !Denizens.is(mob);
		boolean vault = running && out >= VAULT_MIN && out <= VAULT_FROM;
		// (Its middle may be a little beside the opening, as long as its body is in front of it: the climb slides it into
		// its lane over the first stretch. Up to the edge only, it stopped just beside a window open on its side and waited
		// there for good.)
		String why = Math.abs(dy) > 0.6 ? "too high or low" : beside > BODY_HALF ? "beside the window" : out <= 0 ? "already in the fence"
				: null;
		if(!vault && out > CLIMB_FROM)
		{
			WAITING.remove(mob.getUniqueId());                   // still on its way, or waiting its turn behind another
			return;
		}
		double lane = Math.max(lo1 + 0.35, Math.min(hi1 - 0.35, lat));
		for(Climb c : CLIMBS.values())
			if(c.barrier() == b && Math.abs(c.lane() - lane) < LANE)
			{
				WAITING.remove(mob.getUniqueId());               // waiting for the one going over beside it
				return;
			}
		if(why != null)
		{
			// Kept from starting: at the window and still so after NUDGE_AFTER, it goes over anyway; not at it, it walks on
			if(out < -0.6 || beside > AT_BESIDE || Math.abs(dy) > AT_HEIGHT)
			{
				WAITING.remove(mob.getUniqueId());
				return;
			}
			Waiting w = WAITING.computeIfAbsent(mob.getUniqueId(), id -> new Waiting(tick, why));
			if(tick - w.since() < NUDGE_AFTER)
				return;
			WAITING.remove(mob.getUniqueId());
			COMZombies.log.info(String.format("[BarrierClimbs] %s at barrier %s did not start over (%s: %.2f out, %.2f beside, %.2f up) for %ds: started it",
					mob.getType().name().toLowerCase(), b.getID(), why, out, beside, dy, NUDGE_AFTER / 20));
			vault = false;
			out = Math.max(0.2, Math.min(CLIMB_FROM, out));     // from just its side of the fence (one in it is put back out)
			dy = Math.max(-0.6, Math.min(0.6, dy));
		}
		WAITING.remove(mob.getUniqueId());
		// the floor inside, where it ends up (a step or a slab there)
		World world = mob.getWorld();
		double insideN = plane - sign;
		int cx = (int) Math.floor(nx != 0 ? insideN : lane), cz = (int) Math.floor(nx != 0 ? lane : insideN);
		double inside = ZombiePathing.floorAt(world, cx, y0, cz, new HashMap<>());
		if(Double.isNaN(inside) || Math.abs(inside - y0) > 1.0)
			inside = y0;
		// a way over of its own: 1, 2 (the other leg leading) or 3 (quicker, wilder)
		int way = java.util.concurrent.ThreadLocalRandom.current().nextInt(3);
		double[][] path = vault ? VAULT : way == 2 ? CLIMB3 : CLIMB;
		CLIMBS.put(mob.getUniqueId(), new Climb(b, path, tick, nx, nz, plane, lane, lat, out, y0, dy, inside));
		if(ZombieDuck.isDucking(mob))
			ZombieDuck.stand(mob);
		mob.getPathfinder().stopPathfinding();
		if(mob instanceof Zombie && !Crawlers.isCrawler(mob) && !Denizens.is(mob))
			SpecialZombies.act(mob, vault ? ACT_VAULT : ACT_CLIMB[way], vault ? "barrier_vault" : "barrier_climb_" + (way + 1));
		Location fence = new Location(world, nx != 0 ? plane : lane, y0 + 0.5, nx != 0 ? lane : plane);
		world.playSound(fence, "minecraft:block.wood.step", SoundCategory.HOSTILE, 0.8f, vault ? 1.2f : 0.8f);
		move(mob, CLIMBS.get(mob.getUniqueId()));
	}

	/** Puts the zombie where its path has it now; true once it is over (inside, at the end of it). */
	private static boolean move(Mob mob, Climb c)
	{
		double[][] path = c.path();
		double s = (tick - c.start()) / 20.0;
		double length = path[path.length - 1][0];
		// from where it really was to the path's start, over its first stretch
		double settle = 1 - smooth(s / path[1][0]);
		double out = keyed(path, 1, s) + (c.out0() - path[0][1]) * settle;
		double lat = c.lane() + (c.lat0() - c.lane()) * settle;
		double y = c.y0() + keyed(path, 2, s) + c.dy0() * settle + (c.inside() - c.y0()) * smooth(-out / 0.85);
		double sign = c.nx() != 0 ? c.nx() : c.nz();
		double n = c.plane() + out * sign;
		double x = c.nx() != 0 ? n : lat, z = c.nx() != 0 ? lat : n;
		// facing the inside
		float yaw = (float) Math.toDegrees(Math.atan2(c.nx(), -c.nz()));
		mob.teleport(new Location(mob.getWorld(), x, y, z, yaw, 0));
		mob.setBodyYaw(yaw);
		mob.setVelocity(new Vector());
		mob.setFallDistance(0);
		if(mob.hasGravity())
			mob.setGravity(false);
		return s >= length;
	}

	/** Half way through the window its head is in the lintel's block for a moment: no choking on it. */
	@EventHandler(ignoreCancelled = true)
	public void onDamage(EntityDamageEvent event)
	{
		if(event.getCause() == EntityDamageEvent.DamageCause.SUFFOCATION && holds(event.getEntity()))
			event.setCancelled(true);
	}
}
