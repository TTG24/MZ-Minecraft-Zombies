package com.theprogrammingturkey.comz.game.bus;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Crawlers;
import com.theprogrammingturkey.comz.game.Denizens;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.SpecialZombies;
import com.theprogrammingturkey.comz.game.ZombieSounds;
import com.theprogrammingturkey.comz.game.features.Barrier;
import com.theprogrammingturkey.comz.economy.PointManager;
import com.theprogrammingturkey.comz.util.PeacefulArenaMobs;
import com.theprogrammingturkey.comz.util.RepairLoop;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Zombies against a bus with players on it.
 * <ul>
 * <li><b>Its hull.</b> No mob walks through the bus: one inside it (that didn't break in) is put out at its nearest side,
 * every tick, denizens too (only mobs: armour stands and other entities are left where they are).</li>
 * <li><b>Its windows.</b> Four windows (BusShape.windows) are boarded up, five boards each. While players are on the bus, the
 * zombies hunting them go for these windows (ZombieBrain asks {@link #goalFor}); one that gets to a window with no one
 * on it already hangs on there, carried along with the bus, and tears a board off every windowTearSeconds. With the
 * boards gone it climbs in, and goes for the players inside (they can't be clawed from outside). Players inside nail
 * boards back on with F, for the barrier repair's points. Denizens never hang on nor climb in.</li>
 * <li><b>The fog.</b> While the bus drives through fog at least sprintFogDensity thick (Ambience) with players on it, the
 * match's zombies sprint, some of them (chaserPercent) fast enough to catch it (chaserExtraSpeed blocks a second over its
 * top speed); ten seconds out of the fog they slow again.</li>
 * </ul>
 * Zombies hanging on or inside are moved by this alone (no gravity; ZombieBrain leaves them be): when no player is on the
 * bus any more, they let go (those inside get out at a door).
 */
final class BusSiege
{
	private static final int FALL_TICKS = 10, ATTACK_TICKS = 20, SPRINT_GRACE = 200;
	/** The Carpenter boarding a window up (CarpenterRepair): one of its boards a rise every this many ticks, each rise lasts
	 * this many, they are held this many once they have all risen, and then they snap into the window together over this
	 * many. */
	private static final int CARPENTER_EVERY = 3, CARPENTER_RISE = 6, CARPENTER_HOLD = 4, CARPENTER_SNAP = 5;
	/** Where one of its boards waits before it rises (this far below the window, this far out from it), and where it rises
	 * to (this far out in front of it, toward the players outside). */
	private static final float CARPENTER_BELOW = 1.5f, CARPENTER_OUT = 0.15f, CARPENTER_FRONT = 0.45f;

	private final Bus bus;
	private final BusShape shape;
	/** Each window's boards still on; each board's ticks left falling off (0: on, or gone). */
	private final int[] boards;
	private final int[][] falling;
	/** The Carpenter boarding a window up: the ticks its boards have left to rise (-1: not being boarded up), the boards the
	 * window had when it started, and how many boards it is putting back. */
	private final int[] carpenter, carpenterFrom, carpenterMissing;
	private final List<List<ItemDisplay>> boardDisplays = new ArrayList<>();
	/** The zombie hanging on at each window (or null), and when it next tears at the boards. */
	private final UUID[] latched;
	private final int[] nextTear;
	/** A plank being torn off at each window: the tick it comes away (its tear animation's yank), or -1. */
	private final int[] plankAt;
	/** Zombies climbing in: window and the tick they started (they move along BusShape.climbIn meanwhile). */
	private final Map<UUID, int[]> climbing = new HashMap<>();
	/** Zombies walking in at an open door: the doorway, the tick they started, and where they started (bus x, z). */
	private final Map<UUID, double[]> entering = new HashMap<>();
	/** Zombies leaping up onto the roof (side, z, start tick), and those up there (x, z). */
	private final Map<UUID, double[]> leaping = new HashMap<>(), roof = new HashMap<>();
	/** Zombies getting off at a door (the doorway, the tick they started), and how long those inside have waited for one. */
	private final Map<UUID, double[]> exiting = new HashMap<>();
	private final Map<UUID, Integer> waiting = new HashMap<>();
	private static final int ROOF_MAX = 4, WAIT_TICKS = 400;
	private static final int ENTER_TICKS = 14;
	/** What each held zombie's renderers were last told ("hang", "walk", "idle"), and when (sent again now and then for
	 * players who come by later). */
	private final Map<UUID, String> told = new HashMap<>();
	/** Zombies that broke in: where they are in the bus (x, z). */
	private final Map<UUID, double[]> inside = new HashMap<>();
	private final Map<UUID, Integer> lastAttack = new HashMap<>();
	/**
	 * Boarding up a window works as repairing a barrier does (DoorProximityManager): F starts it, a board goes back on a
	 * second later and then one a second, until the window is whole, the player moves off, or presses F again (with hold
	 * to repair: lets go of F). At most one board a second at each window, however many are at it. Before, each press put
	 * a board back, so pressing F fast boarded a window up at once.
	 */
	private record Repair(int window, long nextNanos, boolean hold, long lastHeldNanos)
	{
	}
	private final Map<UUID, Repair> repairs = new HashMap<>();
	/** One window of one bus, as RepairLoop's key for the hum it plays while it is boarded up. */
	private record Boarding(BusSiege siege, int window)
	{
	}
	/** These windows being boarded up, for the repair loop's hum (RepairLoop): watched while this bus is, unwatched when it
	 * goes. */
	private final Supplier<Map<Object, Location>> boarding = this::boardingWindows;
	/** When a board last went back on at each window (System.nanoTime; 0: not yet). */
	private final long[] lastBoard;
	private static final long BOARD_NANOS = 1_000_000_000L, HOLD_RELEASE_NANOS = 700_000_000L;
	/** Zombies the fog set sprinting: their speed before, and whether they were marked a sprinter by it (1) or already (0). */
	private final Map<UUID, double[]> sprinting = new HashMap<>();
	private int sprintUntil = -1;

	BusSiege(Bus bus)
	{
		this.bus = bus;
		this.shape = bus.shape;
		int n = shape.windows.size();
		boards = new int[n];
		falling = new int[n][];
		carpenter = new int[n];
		carpenterFrom = new int[n];
		carpenterMissing = new int[n];
		java.util.Arrays.fill(carpenter, -1);
		latched = new UUID[n];
		nextTear = new int[n];
		plankAt = new int[n];
		java.util.Arrays.fill(plankAt, -1);
		lastBoard = new long[n];
		for(int i = 0; i < n; i++)
		{
			boards[i] = shape.windows.get(i).boards().size();
			falling[i] = new int[boards[i]];
		}
		RepairLoop.watchExtra(boarding);
	}

	private static double setting(String name, double fallback)
	{
		return COMZombies.getPlugin().getConfig().getDouble("config.bus." + name, fallback);
	}

	private boolean inMatch()
	{
		return !bus.test && bus.game.getStatus() == Game.GameStatus.INGAME;
	}

	// -------------------------------------------------------------------------------------------------------- model

	void spawn(Location flat, ItemDisplay root)
	{
		boardDisplays.clear();
		for(BusShape.Window w : shape.windows)
		{
			List<ItemDisplay> list = new ArrayList<>();
			for(int k = 0; k < w.boards().size(); k++)
			{
				ItemDisplay d = bus.part(flat, shape.boardModel);
				list.add(d);
				root.addPassenger(d);
			}
			boardDisplays.add(list);
		}
	}

	List<ItemDisplay> displays()
	{
		List<ItemDisplay> all = new ArrayList<>();
		boardDisplays.forEach(all::addAll);
		return all;
	}

	void clearDisplays()
	{
		boardDisplays.clear();
	}

	/** The boards on the windows (turned with the bus); one torn off falls away, spinning; one going up under the Carpenter's
	 * hand waits below the window, rises out in front of it, then snaps in; one gone isn't drawn. */
	void pose(Quaternionf q)
	{
		for(int i = 0; i < boardDisplays.size() && i < shape.windows.size(); i++)
		{
			BusShape.Window w = shape.windows.get(i);
			List<ItemDisplay> list = boardDisplays.get(i);
			for(int k = 0; k < list.size(); k++)
			{
				float[] b = w.boards().get(k);
				float tilt = (float) Math.toRadians(b[3]);
				Vector3f at = new Vector3f(b[0], b[1], b[2]);
				float scale = 1;
				if(carpenter[i] >= 0 && k >= carpenterFrom[i])
				{
					// one of the Carpenter's boards: bus-relative, so it rides along with the bus as it moves
					float[] where = carpenterPose(k - carpenterFrom[i], carpenterMissing[i], carpenter[i]);
					at.add(w.side() * where[0], where[1], 0);
					scale = where[2];
				}
				else if(falling[i][k] > 0)
				{
					float p = 1 - falling[i][k] / (float) FALL_TICKS;
					at.add(w.side() * 0.5f * p, -1.8f * p * p, 0);
					tilt += w.side() * 1.4f * p;
				}
				else if(k >= boards[i])
					scale = 0;
				Bus.move(list.get(k), new Transformation(q.transform(at), new Quaternionf(q).rotateX(tilt), new Vector3f(scale, scale, scale),
						new Quaternionf()));
			}
		}
	}

	/**
	 * Where one of the Carpenter's boards j of a window is, relative to its spot: it waits below the window (a little out from
	 * it), rises out in front of it when its turn comes, is held there once they have all risen, and then snaps into its spot
	 * together with the rest. Returns how far out from its spot (x, to be turned by the window's side) and how far below it
	 * (y) the board is.
	 */
	private static float[] carpenterPose(int j, int missing, int left)
	{
		int e = carpenterTotal(missing) - left;
		int start = j * CARPENTER_EVERY;
		int snapAt = (missing - 1) * CARPENTER_EVERY + CARPENTER_RISE + CARPENTER_HOLD;
		if(e < start)
			return new float[]{CARPENTER_OUT, -CARPENTER_BELOW, 0}; // not its turn yet: not drawn
		if(e < start + CARPENTER_RISE)
		{
			float p = ease((e - start) / (float) CARPENTER_RISE);
			return new float[]{CARPENTER_OUT + (CARPENTER_FRONT - CARPENTER_OUT) * p, -CARPENTER_BELOW * (1 - p), p};
		}
		if(e < snapAt)
			return new float[]{CARPENTER_FRONT, 0, 1}; // risen: held in front of its spot until the rest have
		if(e < snapAt + CARPENTER_SNAP)
		{
			float p = ease((e - snapAt) / (float) CARPENTER_SNAP);
			return new float[]{CARPENTER_FRONT * (1 - p), 0, 1};
		}
		return new float[]{0, 0, 1};
	}

	/** How many ticks the Carpenter takes to board up this many boards (its last board rising, the hold, then the snap in),
	 * at least one. */
	private static int carpenterTotal(int missing)
	{
		return Math.max(1, missing - 1) * CARPENTER_EVERY + CARPENTER_RISE + CARPENTER_HOLD + CARPENTER_SNAP;
	}

	/** Eased 0..1 (slow at both ends), as a board's rise and snap in are. */
	private static float ease(float p)
	{
		p = Math.max(0, Math.min(1, p));
		return p * p * (3 - 2 * p);
	}

	// ------------------------------------------------------------------------------------------ the Carpenter's boarding

	/** The windows of this bus that aren't whole yet, in BusShape.windows order. */
	List<Integer> damagedWindows()
	{
		List<Integer> out = new ArrayList<>();
		for(int i = 0; i < boards.length; i++)
			if(boards[i] < shape.windows.get(i).boards().size())
				out.add(i);
		return out;
	}

	/**
	 * The Carpenter boards a window up (CarpenterRepair): its missing boards rise out in front of it one after another, are
	 * held a moment once they have all risen, then snap in together, relative to the bus (which moves); the window is whole by
	 * the tick this returns. 0: the window is whole already, or it is going up already.
	 */
	int carpenterRepair(int window)
	{
		int missing = shape.windows.get(window).boards().size() - boards[window];
		if(missing <= 0 || carpenter[window] >= 0)
			return 0;
		carpenterFrom[window] = boards[window];
		carpenterMissing[window] = missing;
		carpenter[window] = carpenterTotal(missing);
		return carpenter[window];
	}

	/** The match is over: a window going up under the Carpenter's hand is whole at once, nothing left rising. */
	void carpenterStop()
	{
		for(int i = 0; i < carpenter.length; i++)
			if(carpenter[i] >= 0)
			{
				carpenter[i] = -1;
				carpenterMissing[i] = 0;
				boards[i] = shape.windows.get(i).boards().size();
			}
	}

	/**
	 * One tick of the Carpenter's boarding at each window: the boards on its way, and the window whole once the last of them
	 * has snapped in. Runs whether or not the match is (the boards still go back on).
	 */
	private void carpenterTick()
	{
		for(int i = 0; i < carpenter.length; i++)
		{
			if(carpenter[i] < 0)
				continue;
			int missing = carpenterMissing[i];
			carpenter[i]--;
			int e = carpenterTotal(missing) - carpenter[i];
			// a board that has just risen out in front of the window: its own plank sound, as at a normal barrier
			int j = (e - CARPENTER_RISE) / CARPENTER_EVERY;
			if(j >= 0 && j < missing && (e - CARPENTER_RISE) % CARPENTER_EVERY == 0)
				bus.world.playSound(windowSpot(i), Barrier.PLANK_SOUND, SoundCategory.BLOCKS, 0.5f, 1f);
			if(carpenter[i] <= 0)
			{
				carpenter[i] = -1;
				carpenterMissing[i] = 0;
				boards[i] = shape.windows.get(i).boards().size();
			}
		}
	}

	// --------------------------------------------------------------------------------------------------------- tick

	void tick(int tick)
	{
		for(int[] f : falling)
			for(int k = 0; k < f.length; k++)
				if(f[k] > 0)
					f[k]--;
		carpenterTick();
		keepOut();
		repairs();
		if(!inMatch())
			return;
		List<Player> aboard = new ArrayList<>();
		for(Player p : bus.riders())
			if(bus.game.isPlayerPlaying(p) && !bus.game.downedPlayerManager.isDownedPlayer(p))
				aboard.add(p);
		if(aboard.isEmpty())
		{
			// no one left on it: those outside let go, those inside get off at a door
			dropOff();
			climbingIn(tick);
			walkingIn(tick);
			leaveBus(tick);
		}
		else
		{
			hangers(tick);
			climbingIn(tick);
			walkingIn(tick);
			leaping(tick);
			climbers(tick, aboard);
			roofers(tick, aboard);
			if(setting("zombiesBoard", 1) > 0)
				latchOn(tick, aboard);
		}
		exitingBus(tick);
		if(tick % 20 == 0)
			retell();
		if(tick % 10 == 0)
			fog(tick, !aboard.isEmpty());
	}

	/** Mobs that walked into the bus (or that it stopped on): out at its nearest side. */
	private void keepOut()
	{
		float[] hb = shape.hit;
		double[] here = bus.now();
		for(Entity e : bus.world.getNearbyEntities(bus.center(), 9, 5, 9))
		{
			if(!(e instanceof Mob le) || le.isDead() || holds(e) || Buses.isBusEntity(e) || Denizens.isLatched(le) || e.getVehicle() != null)
				continue;
			Location l = e.getLocation();
			double[] q = bus.local(l.getX(), l.getY(), l.getZ(), here);
			double half = e.getWidth() / 2;
			// the body's footprint, as the route planner has it (Bus.inFootprint)
			float[] in = shape.ride.get(0);
			double x0 = in[0] - half, x1 = in[3] + half, z0 = in[2] - 0.25 - half, z1 = in[5] + 0.55 + half;
			if(q[0] <= x0 || q[0] >= x1 || q[2] <= z0 || q[2] >= z1 || q[1] > shape.roofTop || q[1] + e.getHeight() < 0.3)
				continue;
			// the shortest way out
			double[][] ways = {{x0 - 0.02, q[2]}, {x1 + 0.02, q[2]}, {q[0], z0 - 0.02}, {q[0], z1 + 0.02}};
			double[] best = ways[0];
			for(double[] w : ways)
				if(Math.abs(w[0] - q[0]) + Math.abs(w[1] - q[2]) < Math.abs(best[0] - q[0]) + Math.abs(best[1] - q[2]))
					best = w;
			Vector to = bus.world(new Vector3f((float) best[0], 0, (float) best[1]));
			Location out = new Location(bus.world, to.getX(), l.getY(), to.getZ(), l.getYaw(), l.getPitch());
			if(!out.getBlock().isPassable())
				out.setY(Bus.groundAt(bus.world, out.getX(), out.getZ(), l.getY()));
			e.teleport(out);
			Vector v = e.getVelocity();
			e.setVelocity(new Vector(0, v.getY(), 0));
		}
	}

	/** Zombies near a free window, hanging on there. */
	private void latchOn(int tick, List<Player> aboard)
	{
		double reach = Math.abs(bus.speed()) > 1 ? 1.6 : 1.1;
		Location c = bus.center();
		for(Mob mob : bus.game.spawnManager.getEntities())
		{
			if(!mob.isValid() || mob.isDead() || holds(mob) || !mob.hasAI() || Denizens.is(mob) || Crawlers.isCrawler(mob)
					|| mob.getWorld() != bus.world
					|| mob.getLocation().distanceSquared(c) > 12 * 12)
				continue;
			Location l = mob.getLocation();
			// Only after a player it can't get at any other way: the one it hunts (its nearest) in the bus or on its roof. One
			// hunting a player outside (beside it, on its step or ladder) walks round to them, even past a window.
			Player target = bus.game.spawnManager.getNearestPlayer(mob);
			if(target == null || !behindWindows(target))
				continue;
			// its player up on the roof: from beside the bus, up it leaps (a few at a time)
			if(onRoof(target))
			{
				double[] q = bus.local(l.getX(), l.getY(), l.getZ(), bus.now());
				float[] area = shape.roofArea;
				if(roof.size() + leaping.size() < ROOF_MAX && Math.abs(Math.abs(q[0]) - (wall() + 0.6)) < reach
						&& q[2] > area[1] && q[2] < area[3] && Math.abs(q[1]) < 1.5)
				{
					leaping.put(mob.getUniqueId(), new double[]{q[0] >= 0 ? 1 : -1, q[2], tick});
					SpecialZombies.act(mob, 15, "bus_leap");
					mob.setGravity(false);
					mob.setVelocity(new Vector());
				}
				continue;
			}
			// at an open door of the stopped bus: up its step and in
			int door = doorFor(l, 1.3);
			if(door >= 0)
			{
				double[] q = bus.local(l.getX(), l.getY(), l.getZ(), bus.now());
				entering.put(mob.getUniqueId(), new double[]{door, tick, q[0], q[2]});
				mob.setGravity(false);
				mob.setVelocity(new Vector());
				tell(mob, "walk");
				continue;
			}
			for(int i = 0; i < latched.length; i++)
			{
				if(latched[i] != null)
					continue;
				Vector w = bus.world(shape.windows.get(i).latch());
				double dx = w.getX() - l.getX(), dz = w.getZ() - l.getZ();
				if(dx * dx + dz * dz > reach * reach || l.getY() < w.getY() - 2.5 || l.getY() > w.getY() + 1.5)
					continue;
				latched[i] = mob.getUniqueId();
				nextTear[i] = tick + 14;
				plankAt[i] = -1;
				tell(mob, "hang");
				mob.setGravity(false);
				mob.setVelocity(new Vector());
				bus.world.playSound(l, "minecraft:entity.zombie.attack_wooden_door", SoundCategory.HOSTILE, 0.8f, 1.1f);
				break;
			}
		}
	}

	/** Ticks from one plank to the next (never less than the tear animation takes, and a moment more). */
	private int tearTicks()
	{
		int anim = Math.round(shape.tearLength * 20) + 4;
		return Math.max(anim, (int) Math.round(setting("windowTearSeconds", 1.5) * 20));
	}

	/** Zombies hanging on: carried along, tearing a board off now and then; with none left, in they climb. */
	private void hangers(int tick)
	{
		for(int i = 0; i < latched.length; i++)
		{
			if(latched[i] == null)
				continue;
			Mob mob = mobOf(latched[i]);
			if(mob == null)
			{
				latched[i] = null;
				continue;
			}
			BusShape.Window w = shape.windows.get(i);
			put(mob, w.latch(), -w.side(), 0);
			Location at = mob.getLocation();
			// the plank it is tearing comes away as it yanks it (in step with its animation)
			if(plankAt[i] >= 0 && tick >= plankAt[i])
			{
				plankAt[i] = -1;
				if(boards[i] > 0)
				{
					boards[i]--;
					falling[i][boards[i]] = FALL_TICKS;
					bus.world.playSound(at, "minecraft:entity.zombie.attack_wooden_door", SoundCategory.HOSTILE, 1.0f, 0.9f + (float) Math.random() * 0.2f);
					bus.world.playSound(at, "minecraft:block.wood.break", SoundCategory.HOSTILE, 1.0f, 0.8f);
				}
			}
			if(tick < nextTear[i] || plankAt[i] >= 0)
				continue;
			bus.game.spawnManager.markActive(mob);
			if(boards[i] > 0)
			{
				// the top plank left: reaches up for it with its free hand (bus_tear_1 the lowest .. bus_tear_5 the top)
				int k = boards[i] - 1;
				SpecialZombies.act(mob, 7 + Math.min(4, k), "bus_tear_" + (Math.min(4, k) + 1));
				plankAt[i] = tick + Math.round(shape.tearFree * 20);
				nextTear[i] = tick + tearTicks();
			}
			else
			{
				// no boards left: in it climbs
				latched[i] = null;
				climbing.put(mob.getUniqueId(), new int[]{i, tick});
				SpecialZombies.act(mob, 12, "bus_climb");
				bus.world.playSound(at, "minecraft:entity.zombie.break_wooden_door", SoundCategory.HOSTILE, 0.7f, 1.2f);
			}
		}
	}

	/** Zombies climbing in: moved along the climb path as their animation plays; then in the bus, slowed to a shuffle. */
	private void climbingIn(int tick)
	{
		for(Iterator<Map.Entry<UUID, int[]>> it = climbing.entrySet().iterator(); it.hasNext(); )
		{
			Map.Entry<UUID, int[]> e = it.next();
			Mob mob = mobOf(e.getKey());
			if(mob == null)
			{
				it.remove();
				continue;
			}
			BusShape.Window w = shape.windows.get(e.getValue()[0]);
			double s = (tick - e.getValue()[1]) / 20.0;
			float[] at = shape.climbAt(s);
			float wall = Math.abs(w.latch().x) - 0.6f;
			put(mob, new Vector3f(w.side() * (wall + at[0]), at[1], w.latch().z), -w.side(), 0);
			if(s < shape.climbLength())
				continue;
			it.remove();
			inside.put(mob.getUniqueId(), new double[]{w.side() * (wall + at[0]), w.latch().z});
			unsprint(mob);
			tell(mob, "idle");
		}
	}

	/** An open doorway of the stopped bus within `reach` of this spot (by where one gets off there), or -1. */
	private int doorFor(Location l, double reach)
	{
		if(Math.abs(bus.speed()) > 0.5)
			return -1;
		for(int i = 0; i < shape.doors.size(); i++)
		{
			if(bus.doorOpenness(i) < 0.7)
				continue;
			Vector w = bus.world(shape.doors.get(i).exit());
			double dx = w.getX() - l.getX(), dz = w.getZ() - l.getZ();
			if(dx * dx + dz * dz <= reach * reach && Math.abs(l.getY() - w.getY()) < 1.5)
				return i;
		}
		return -1;
	}

	/** Zombies walking in at a door: up onto the step, then into the aisle; then in the bus like one that climbed in. */
	private void walkingIn(int tick)
	{
		for(Iterator<Map.Entry<UUID, double[]>> it = entering.entrySet().iterator(); it.hasNext(); )
		{
			Map.Entry<UUID, double[]> e = it.next();
			Mob mob = mobOf(e.getKey());
			if(mob == null)
			{
				it.remove();
				continue;
			}
			double[] v = e.getValue();
			BusShape.Door d = shape.doors.get((int) v[0]);
			double mid = (d.z0() + d.z1()) / 2;
			double t = (tick - v[1]) / ENTER_TICKS;
			float stepX = d.hingeX() + 0.25f, inX = -0.6f;
			double x, y, z;
			if(t < 0.5)
			{
				double k = t / 0.5;
				x = v[2] + (stepX - v[2]) * k;
				z = v[3] + (mid - v[3]) * k;
				y = (d.bottom() - 0.03) * Math.min(1, k * 1.6);
			}
			else
			{
				double k = Math.min(1, (t - 0.5) / 0.5);
				x = stepX + (inX - stepX) * k;
				z = mid;
				y = (d.bottom() - 0.03) + (shape.floor - (d.bottom() - 0.03)) * Math.min(1, k * 1.6);
			}
			put(mob, new Vector3f((float) x, (float) y, (float) z), inX - stepX, 0);
			if(t < 1)
				continue;
			it.remove();
			inside.put(mob.getUniqueId(), new double[]{inX, mid});
			unsprint(mob);
		}
	}

	/**
	 * How far a mob at `l` walks to a spot beside the bus (bus space): straight there on its own side, or round the nearer
	 * end of the bus to the other side.
	 */
	private double walkRound(Location l, Vector3f spot)
	{
		double[] q = bus.local(l.getX(), l.getY(), l.getZ(), bus.now());
		if(Math.signum(q[0]) == Math.signum(spot.x) || Math.abs(q[2]) > 6.5)
			return Math.hypot(spot.x - q[0], spot.z - q[2]);
		float[] in = shape.ride.get(0);
		double best = Double.MAX_VALUE;
		for(double cz : new double[]{in[2] - 1.2, in[5] + 1.5})
			best = Math.min(best, Math.hypot(q[0], cz - q[2]) + Math.abs(q[0]) + Math.abs(spot.x) + Math.abs(spot.z - cz));
		return best;
	}

	/** The side's distance from the middle of the bus (its skin). */
	private float wall()
	{
		return Math.abs(shape.windows.get(0).latch().x) - 0.6f;
	}

	/** Whether a player is up on the roof. */
	/**
	 * Whether zombies have to come through the bus to get at this player: they're on it, and in its body (between its walls)
	 * or up on its roof; not on its step, its ladder or clinging to its side, where they can be got at from outside.
	 */
	boolean behindWindows(Player p)
	{
		return bus.recentlyAboard(p) && (bus.shields(p) || onRoof(p));
	}

	private boolean onRoof(Player p)
	{
		Location l = p.getLocation();
		return bus.local(l.getX(), l.getY(), l.getZ(), bus.now())[1] >= shape.roofTop - 0.4;
	}

	/** Zombies leaping onto the roof: moved along the leap's path as their animation plays; then up there. */
	private void leaping(int tick)
	{
		for(Iterator<Map.Entry<UUID, double[]>> it = leaping.entrySet().iterator(); it.hasNext(); )
		{
			Map.Entry<UUID, double[]> e = it.next();
			Mob mob = mobOf(e.getKey());
			if(mob == null)
			{
				it.remove();
				continue;
			}
			double[] v = e.getValue();
			double s = (tick - v[2]) / 20.0;
			float[] at = shape.leapAt(s);
			float x = (float) (v[0] * (wall() + at[0]));
			put(mob, new Vector3f(x, at[1], (float) v[1]), -v[0], 0);
			if(s < shape.leapLength())
				continue;
			it.remove();
			roof.put(mob.getUniqueId(), new double[]{x, v[1]});
			unsprint(mob);
			tell(mob, "idle");
		}
	}

	/** Zombies on the roof: after the nearest player up there, at the same shuffle as inside; none up there, off they jump. */
	private void roofers(int tick, List<Player> aboard)
	{
		double[] here = bus.now();
		float[] area = shape.roofArea;
		List<Player> up = new ArrayList<>();
		for(Player p : aboard)
			if(onRoof(p))
				up.add(p);
		for(Iterator<Map.Entry<UUID, double[]>> it = roof.entrySet().iterator(); it.hasNext(); )
		{
			Map.Entry<UUID, double[]> e = it.next();
			Mob mob = mobOf(e.getKey());
			if(mob == null)
			{
				it.remove();
				continue;
			}
			double[] pos = e.getValue();
			if(up.isEmpty())
			{
				it.remove();
				offSide(mob, pos[0], pos[1]);
				continue;
			}
			Player target = null;
			double best = Double.MAX_VALUE, tx = pos[0], tz = pos[1], ty = shape.roofTop;
			for(Player p : up)
			{
				Location l = p.getLocation();
				double[] q = bus.local(l.getX(), l.getY(), l.getZ(), here);
				double d = (q[0] - pos[0]) * (q[0] - pos[0]) + (q[2] - pos[1]) * (q[2] - pos[1]);
				if(d < best)
				{
					best = d;
					target = p;
					tx = q[0];
					tz = q[2];
					ty = q[1];
				}
			}
			double dx = tx - pos[0], dz = tz - pos[1], dist = Math.sqrt(dx * dx + dz * dz);
			boolean walking = dist > 0.9;
			if(walking)
			{
				double step = Math.min(dist - 0.85, setting("insideSpeed", 1.85) / 20);
				pos[0] += dx / dist * step;
				pos[1] += dz / dist * step;
			}
			pos[0] = Math.max(area[0], Math.min(area[2], pos[0]));
			pos[1] = Math.max(area[1], Math.min(area[3], pos[1]));
			put(mob, new Vector3f((float) pos[0], shape.roofTop, (float) pos[1]), dx, dz);
			tell(mob, walking ? "walk" : "idle");
			if(target != null && dist < 1.4 && Math.abs(ty - shape.roofTop) < 2)
			{
				Integer last = lastAttack.get(mob.getUniqueId());
				if(last == null || tick - last >= ATTACK_TICKS)
				{
					lastAttack.put(mob.getUniqueId(), tick);
					bus.game.spawnManager.markActive(mob);
					PeacefulArenaMobs.attackPlayer(mob, target);
				}
			}
		}
	}

	/** A zombie off the bus over its side (from the roof, or letting go of a window): on the ground beside it. */
	private void offSide(Mob mob, double x, double z)
	{
		double side = x >= 0 ? 1 : -1;
		Vector w = bus.world(new Vector3f((float) (side * (wall() + 0.7)), 0, (float) z));
		untell(mob);
		mob.setGravity(true);
		mob.teleport(new Location(bus.world, w.getX(), Bus.groundAt(bus.world, w.getX(), w.getZ(), bus.heave()) + 0.01, w.getZ(),
				mob.getLocation().getYaw(), 0));
	}

	/** No one on the bus: those hanging on, leaping up or on the roof get down beside it. */
	private void dropOff()
	{
		for(int i = 0; i < latched.length; i++)
		{
			if(latched[i] == null)
				continue;
			Mob mob = mobOf(latched[i]);
			latched[i] = null;
			plankAt[i] = -1;
			if(mob != null)
				offSide(mob, shape.windows.get(i).latch().x, shape.windows.get(i).latch().z);
		}
		for(Map.Entry<UUID, double[]> e : leaping.entrySet())
		{
			Mob mob = mobOf(e.getKey());
			if(mob != null)
				offSide(mob, e.getValue()[0], e.getValue()[1]);
		}
		leaping.clear();
		for(Map.Entry<UUID, double[]> e : roof.entrySet())
		{
			Mob mob = mobOf(e.getKey());
			if(mob != null)
				offSide(mob, e.getValue()[0], e.getValue()[1]);
		}
		roof.clear();
	}

	/**
	 * No one on the bus: the zombies inside walk to the nearest open door of the stopped bus and get off there (down its
	 * step). While it drives or its doors are shut they wait inside; after WAIT_TICKS they are put out at a door anyway.
	 */
	private void leaveBus(int tick)
	{
		float[] aisle = shape.aisle;
		for(Iterator<Map.Entry<UUID, double[]>> it = inside.entrySet().iterator(); it.hasNext(); )
		{
			Map.Entry<UUID, double[]> e = it.next();
			Mob mob = mobOf(e.getKey());
			if(mob == null)
			{
				it.remove();
				waiting.remove(e.getKey());
				continue;
			}
			double[] pos = e.getValue();
			int door = -1;
			double best = Double.MAX_VALUE;
			if(Math.abs(bus.speed()) <= 0.5)
				for(int i = 0; i < shape.doors.size(); i++)
				{
					if(bus.doorOpenness(i) < 0.7)
						continue;
					double mid = (shape.doors.get(i).z0() + shape.doors.get(i).z1()) / 2;
					double d = Math.abs(mid - pos[1]);
					if(d < best)
					{
						best = d;
						door = i;
					}
				}
			if(door < 0)
			{
				int since = waiting.merge(e.getKey(), 1, Integer::sum);
				put(mob, new Vector3f((float) pos[0], shape.floor, (float) pos[1]), 0, 0);
				tell(mob, "idle");
				if(since >= WAIT_TICKS)
				{
					it.remove();
					waiting.remove(e.getKey());
					untell(mob);
					mob.setGravity(true);
					mob.teleport(bus.exitFor(mob.getLocation()));
				}
				continue;
			}
			waiting.remove(e.getKey());
			BusShape.Door d = shape.doors.get(door);
			double tx = -0.6, tz = (d.z0() + d.z1()) / 2;
			double dx = tx - pos[0], dz = tz - pos[1], dist = Math.sqrt(dx * dx + dz * dz);
			if(dist > 0.12)
			{
				double step = Math.min(dist, setting("insideSpeed", 1.85) / 20);
				pos[0] += dx / dist * step;
				pos[1] += dz / dist * step;
				pos[0] = Math.max(aisle[0], Math.min(aisle[2], pos[0]));
				pos[1] = Math.max(aisle[1], Math.min(aisle[3], pos[1]));
				put(mob, new Vector3f((float) pos[0], shape.floor, (float) pos[1]), dx, dz);
				tell(mob, "walk");
				continue;
			}
			it.remove();
			exiting.put(e.getKey(), new double[]{door, tick});
		}
	}

	/** Zombies getting off at a door: onto the step, down onto the ground outside; then off the bus. */
	private void exitingBus(int tick)
	{
		for(Iterator<Map.Entry<UUID, double[]>> it = exiting.entrySet().iterator(); it.hasNext(); )
		{
			Map.Entry<UUID, double[]> e = it.next();
			Mob mob = mobOf(e.getKey());
			if(mob == null)
			{
				it.remove();
				continue;
			}
			double[] v = e.getValue();
			BusShape.Door d = shape.doors.get((int) v[0]);
			double mid = (d.z0() + d.z1()) / 2;
			double t = (tick - v[1]) / ENTER_TICKS;
			float stepX = d.hingeX() + 0.25f, inX = -0.6f, outX = d.exit().x;
			float stepY = d.bottom() - 0.03f;
			double x, y;
			if(t < 0.5)
			{
				double k = t / 0.5;
				x = inX + (stepX - inX) * k;
				y = shape.floor + (stepY - shape.floor) * Math.min(1, k * 1.6);
			}
			else
			{
				double k = Math.min(1, (t - 0.5) / 0.5);
				x = stepX + (outX - stepX) * k;
				y = stepY * (1 - Math.min(1, k * 1.6));
			}
			put(mob, new Vector3f((float) x, (float) y, (float) mid), outX - inX, 0);
			tell(mob, "walk");
			if(t < 1)
				continue;
			it.remove();
			Vector w = bus.world(new Vector3f(outX, 0, (float) mid));
			untell(mob);
			mob.setGravity(true);
			mob.teleport(new Location(bus.world, w.getX(), Bus.groundAt(bus.world, w.getX(), w.getZ(), bus.heave()) + 0.01, w.getZ(),
					mob.getLocation().getYaw(), 0));
		}
	}

	/** A zombie the fog set sprinting back to its own speed (it is in the bus now). */
	private void unsprint(Mob mob)
	{
		double[] was = sprinting.remove(mob.getUniqueId());
		if(was == null)
			return;
		AttributeInstance a = mob.getAttribute(com.theprogrammingturkey.comz.util.ApiCompat.MOVEMENT_SPEED);
		if(a != null)
			a.setBaseValue(was[0]);
		if(was[1] > 0)
			mob.removeMetadata(ZombieSounds.SPRINTER, COMZombies.getPlugin());
	}

	/**
	 * Tells both renderers what a held zombie is doing: MZMovementPlugin's model hook reads "mz_bus" (hang / walk / idle),
	 * the client mod is sent it (ZombieActPayload: 5 hanging on, 13 walking in the bus, 14 standing in it, 6 none of
	 * these). Walking and standing in the bus are told, as the bus carrying it would look like running.
	 */
	private void tell(Mob mob, String what)
	{
		String before = told.get(mob.getUniqueId());
		if(what.equals(before))
			return;
		told.put(mob.getUniqueId(), what);
		send(mob, what);
	}

	private void send(Mob mob, String what)
	{
		if(what == null)
			mob.removeMetadata("mz_bus", COMZombies.getPlugin());
		else
			mob.setMetadata("mz_bus", new org.bukkit.metadata.FixedMetadataValue(COMZombies.getPlugin(), what));
		int action = what == null ? 6 : what.equals("hang") ? 5 : what.equals("walk") ? 13 : 14;
		byte[] data = java.nio.ByteBuffer.allocate(5).putInt(mob.getEntityId()).put((byte) action).array();
		for(Player p : bus.world.getPlayers())
			if(com.theprogrammingturkey.comz.util.ModChannels.has(p, SpecialZombies.CHANNEL) && p.getLocation().distanceSquared(mob.getLocation()) <= 96 * 96)
				p.sendPluginMessage(COMZombies.getPlugin(), SpecialZombies.CHANNEL, data);
	}

	/** The held zombies' states again, for players who have come near since. */
	private void retell()
	{
		for(Map.Entry<UUID, String> e : new ArrayList<>(told.entrySet()))
		{
			Mob mob = mobOf(e.getKey());
			if(mob == null)
				told.remove(e.getKey());
			else if(!climbing.containsKey(e.getKey()))
				send(mob, e.getValue());
		}
	}

	/** A zombie the bus lets go of: drawn as any zombie again. */
	private void untell(Mob mob)
	{
		if(told.remove(mob.getUniqueId()) != null)
			send(mob, null);
	}

	/** Zombies that broke in: after the nearest player on the bus, clawing them. */
	private void climbers(int tick, List<Player> aboard)
	{
		double[] here = bus.now();
		float[] aisle = shape.aisle;
		for(Iterator<Map.Entry<UUID, double[]>> it = inside.entrySet().iterator(); it.hasNext(); )
		{
			Map.Entry<UUID, double[]> e = it.next();
			Mob mob = mobOf(e.getKey());
			if(mob == null)
			{
				it.remove();
				continue;
			}
			double[] pos = e.getValue();
			Player target = null;
			double best = Double.MAX_VALUE, tx = pos[0], tz = pos[1];
			for(Player p : aboard)
			{
				Location l = p.getLocation();
				double[] q = bus.local(l.getX(), l.getY(), l.getZ(), here);
				double d = (q[0] - pos[0]) * (q[0] - pos[0]) + (q[2] - pos[1]) * (q[2] - pos[1]);
				if(d < best)
				{
					best = d;
					target = p;
					tx = q[0];
					tz = q[2];
				}
			}
			double dx = tx - pos[0], dz = tz - pos[1], dist = Math.sqrt(dx * dx + dz * dz);
			boolean walking = target != null && dist > 0.9;
			if(walking)
			{
				// a shuffle (insideSpeed blocks a second, an ordinary zombie's walk less a fifth), however fast it ran here
				double step = Math.min(dist - 0.85, setting("insideSpeed", 1.85) / 20);
				pos[0] += dx / dist * step;
				pos[1] += dz / dist * step;
			}
			tell(mob, walking ? "walk" : "idle");
			pos[0] = Math.max(aisle[0], Math.min(aisle[2], pos[0]));
			pos[1] = Math.max(aisle[1], Math.min(aisle[3], pos[1]));
			put(mob, new Vector3f((float) pos[0], shape.floor, (float) pos[1]), dx, dz);
			if(target != null && dist < 1.4)
			{
				Integer last = lastAttack.get(mob.getUniqueId());
				if(last == null || tick - last >= ATTACK_TICKS)
				{
					lastAttack.put(mob.getUniqueId(), tick);
					bus.game.spawnManager.markActive(mob);
					PeacefulArenaMobs.attackPlayer(mob, target);
				}
			}
		}
	}

	/** A held zombie at a bus-space point, facing (fx, fz) in bus space. */
	private void put(Mob mob, Vector3f at, double fx, double fz)
	{
		Vector w = bus.world(at);
		double[] h = {Math.sin(bus.yaw()), Math.cos(bus.yaw())};
		// bus space to world: x along the bus's left (cos yaw, -sin yaw), z along its heading
		double wx = h[1] * fx + h[0] * fz, wz = -h[0] * fx + h[1] * fz;
		float yaw = (float) Math.toDegrees(Math.atan2(-wx, wz));
		if(fx == 0 && fz == 0)
			yaw = mob.getLocation().getYaw();
		mob.teleport(new Location(bus.world, w.getX(), w.getY(), w.getZ(), yaw, 0));
		mob.setBodyYaw(yaw);
		mob.setVelocity(new Vector());
		mob.setFallDistance(0);
		if(mob.hasGravity())
			mob.setGravity(false);
	}

	private Mob mobOf(UUID id)
	{
		Entity e = Bukkit.getEntity(id);
		return e instanceof Mob m && m.isValid() && !m.isDead() && m.getWorld() == bus.world ? m : null;
	}

	/** Every zombie hanging on or inside lets go: back on the ground beside the bus (inside: out at a door). */
	void releaseAll()
	{
		for(int i = 0; i < latched.length; i++)
		{
			if(latched[i] == null)
				continue;
			Mob mob = mobOf(latched[i]);
			latched[i] = null;
			if(mob == null)
				continue;
			Vector3f l = shape.windows.get(i).latch();
			Vector w = bus.world(new Vector3f(l.x * 1.15f, 0, l.z));
			untell(mob);
			mob.setGravity(true);
			mob.teleport(new Location(bus.world, w.getX(), Bus.groundAt(bus.world, w.getX(), w.getZ(), bus.heave()) + 0.01, w.getZ()));
		}
		List<UUID> in = new ArrayList<>(inside.keySet());
		in.addAll(climbing.keySet());
		in.addAll(entering.keySet());
		in.addAll(exiting.keySet());
		for(UUID id : in)
		{
			Mob mob = mobOf(id);
			if(mob == null)
				continue;
			untell(mob);
			mob.setGravity(true);
			mob.teleport(bus.exitFor(mob.getLocation()));
		}
		inside.clear();
		climbing.clear();
		entering.clear();
		exiting.clear();
		waiting.clear();
		dropOff();
		java.util.Arrays.fill(plankAt, -1);
		// the bus is gone: the hum at its windows fades out where it last played (nothing of this bus is watched now)
		RepairLoop.unwatchExtra(boarding);
	}

	/** Whether this mob is hanging on the bus or inside it (moved by the bus alone). */
	boolean holds(Entity e)
	{
		UUID id = e.getUniqueId();
		if(inside.containsKey(id) || climbing.containsKey(id) || entering.containsKey(id) || leaping.containsKey(id)
				|| roof.containsKey(id) || exiting.containsKey(id))
			return true;
		for(UUID l : latched)
			if(id.equals(l))
				return true;
		return false;
	}

	boolean isInside(Entity e)
	{
		return inside.containsKey(e.getUniqueId());
	}

	/** Where a zombie after a player on the bus goes: outside the nearest window no one hangs on at (on the ground). */
	Location goalFor(Mob mob, Player player)
	{
		Location l = mob.getLocation();
		// its player up on the roof: beside the bus, under them (it leaps up from there)
		if(onRoof(player))
		{
			double[] q = bus.local(l.getX(), l.getY(), l.getZ(), bus.now());
			double[] p = bus.local(player.getLocation().getX(), player.getLocation().getY(), player.getLocation().getZ(), bus.now());
			float[] area = shape.roofArea;
			double z = Math.max(area[1] + 0.5, Math.min(area[3] - 0.5, (q[2] + p[2]) / 2));
			Vector w = bus.world(new Vector3f((float) ((q[0] >= 0 ? 1 : -1) * (wall() + 0.6)), 0, (float) z));
			return new Location(bus.world, w.getX(), Bus.groundAt(bus.world, w.getX(), w.getZ(), bus.heave()), w.getZ());
		}
		Vector best = null;
		double bestD = Double.MAX_VALUE;
		for(int pass = 0; pass < 2 && best == null; pass++)
			for(int i = 0; i < shape.windows.size(); i++)
			{
				if(pass == 0 && latched[i] != null)
					continue;
				Vector w = bus.world(shape.windows.get(i).latch());
				double d = walkRound(l, shape.windows.get(i).latch());
				if(d < bestD)
				{
					bestD = d;
					best = w;
				}
			}
		// the stopped bus's open doors are a way in too (shut them to keep zombies out)
		if(Math.abs(bus.speed()) <= 0.5)
			for(int i = 0; i < shape.doors.size(); i++)
			{
				if(bus.doorOpenness(i) < 0.7)
					continue;
				Vector w = bus.world(shape.doors.get(i).exit());
				double d = walkRound(l, shape.doors.get(i).exit());
				if(d < bestD)
				{
					bestD = d;
					best = w;
				}
			}
		if(best == null)
			return null;
		return new Location(bus.world, best.getX(), Bus.groundAt(bus.world, best.getX(), best.getZ(), bus.heave()), best.getZ());
	}

	// ------------------------------------------------------------------------------------------------------- repair

	/**
	 * F by a window with boards off, inside: start boarding it up (see {@link Repair}); while at it, F stops (or, holding
	 * F to repair, keeps it going). Null: no window to board up near.
	 */
	Bus.Prompt repairPrompt(Player p)
	{
		var prompts = com.theprogrammingturkey.comz.game.managers.DoorProximityManager.INSTANCE;
		Repair r = repairs.get(p.getUniqueId());
		if(r != null && canKeepRepairing(p, r.window()))
			return new Bus.Prompt(prompts.repairTooltip(false, true, r.hold()), 0, () -> press(p, r.window()));
		int window = windowBy(p);
		if(window < 0)
			return null;
		boolean hold = com.theprogrammingturkey.comz.util.Accessibility.get(p.getUniqueId()).holdRepair();
		String text = hold ? prompts.repairTooltip(false, false, true) : Bus.message("repair", "&aPress {key} to board up the window");
		return new Bus.Prompt(text, 0, () -> press(p, window));
	}

	/** The nearest window with boards off that the player is inside the bus by, or -1. */
	private int windowBy(Player p)
	{
		Location l = p.getLocation();
		int best = -1;
		double bestD = 1.9 * 1.9;
		for(int i = 0; i < shape.windows.size(); i++)
		{
			if(boards[i] >= shape.windows.get(i).boards().size())
				continue;
			double d = gapSquared(l, i);
			if(d < bestD)
			{
				bestD = d;
				best = i;
			}
		}
		return best;
	}

	/** Squared distance (across the floor) from the spot to where one stands to board up the window; infinite when on another level. */
	private double gapSquared(Location l, int i)
	{
		BusShape.Window w = shape.windows.get(i);
		Vector at = bus.world(new Vector3f(w.side() * 1.0f, shape.floor, (float) ((w.z0() + w.z1()) / 2)));
		if(Math.abs(l.getY() - at.getY()) >= 1.5)
			return Double.POSITIVE_INFINITY;
		return (at.getX() - l.getX()) * (at.getX() - l.getX()) + (at.getZ() - l.getZ()) * (at.getZ() - l.getZ());
	}

	private boolean canKeepRepairing(Player p, int window)
	{
		return p.isOnline() && p.isValid() && !p.isDead() && p.getWorld().equals(bus.world)
				&& !bus.game.downedPlayerManager.isDownedPlayer(p)
				&& boards[window] < shape.windows.get(window).boards().size() && gapSquared(p.getLocation(), window) < 1.9 * 1.9;
	}

	/** F at a window: start boarding it up, or, already at it, stop (holding F to repair: still holding). */
	private void press(Player p, int window)
	{
		long now = System.nanoTime();
		Repair r = repairs.get(p.getUniqueId());
		if(r != null)
		{
			if(r.hold())
				repairs.put(p.getUniqueId(), new Repair(r.window(), r.nextNanos(), true, now));
			else
				repairs.remove(p.getUniqueId());
			return;
		}
		if(!canKeepRepairing(p, window))
			return;
		boolean hold = com.theprogrammingturkey.comz.util.Accessibility.get(p.getUniqueId()).holdRepair();
		repairs.put(p.getUniqueId(), new Repair(window, now + BOARD_NANOS, hold, now));
		// the barrier repair's hum starts under the planks (it fades out of itself once nobody is at the window)
		RepairLoop.wake();
	}

	/** Every tick: those boarding up put a board back when it's due, and stop when they can't go on. */
	private void repairs()
	{
		if(repairs.isEmpty())
			return;
		long now = System.nanoTime();
		for(Iterator<Map.Entry<UUID, Repair>> it = repairs.entrySet().iterator(); it.hasNext(); )
		{
			Map.Entry<UUID, Repair> e = it.next();
			Repair r = e.getValue();
			Player p = Bukkit.getPlayer(e.getKey());
			if(p == null || !canKeepRepairing(p, r.window()) || (r.hold() && now - r.lastHeldNanos() > HOLD_RELEASE_NANOS))
			{
				it.remove();
				continue;
			}
			if(now - r.nextNanos() >= 0)
			{
				if(board(r.window(), p))
					it.remove();
				else
					e.setValue(new Repair(r.window(), now + BOARD_NANOS, r.hold(), r.lastHeldNanos()));
			}
		}
	}

	/**
	 * The windows being boarded up right now, and where each one is on the bus (the hum RepairLoop plays follows the bus with
	 * them). A window is named only while someone is at it and it is not whole yet.
	 */
	private Map<Object, Location> boardingWindows()
	{
		Map<Object, Location> out = new HashMap<>();
		for(Repair r : repairs.values())
		{
			int i = r.window();
			if(boards[i] >= shape.windows.get(i).boards().size())
				continue;
			out.put(new Boarding(this, i), windowSpot(i));
		}
		return out;
	}

	/** Where a board goes on at the window, in the world: the window's own spot turned with the bus. */
	private Location windowSpot(int i)
	{
		BusShape.Window w = shape.windows.get(i);
		Vector at = bus.world(new Vector3f(w.side() * (Math.abs(w.latch().x) - 0.45f), 2.3f, (float) ((w.z0() + w.z1()) / 2)));
		return new Location(bus.world, at.getX(), at.getY(), at.getZ());
	}

	/**
	 * One board back on at the window, if none went on there in the last second (as Barrier.repair): its sound, and a
	 * barrier repair's points in a match. True once the window is whole.
	 */
	private boolean board(int i, Player p)
	{
		int size = shape.windows.get(i).boards().size();
		if(boards[i] >= size)
			return true;
		long now = System.nanoTime();
		if(lastBoard[i] != 0 && now - lastBoard[i] < BOARD_NANOS)
			return false;
		lastBoard[i] = now;
		falling[i][boards[i]] = 0;
		boards[i]++;
		Location spot = windowSpot(i);
		// only the plank's own sound plays, as with normal barriers (since 1.14.17); the repair loop's hum (RepairLoop) plays
		// meanwhile, at this window, while it is being boarded up
		bus.world.playSound(spot, Barrier.PLANK_SOUND, SoundCategory.BLOCKS, 1f, 1f);
		if(inMatch())
		{
			int pay = Barrier.configReward() * (bus.game.isDoublePoints() ? 2 : 1);
			if(pay > 0)
			{
				PointManager.INSTANCE.addPoints(p, pay);
				PointManager.INSTANCE.notifyPlayer(p);
			}
		}
		return boards[i] >= size;
	}

	// ---------------------------------------------------------------------------------------------------------- fog

	/** Driving through thick fog with players on it: the zombies sprint (some fast enough to catch it); after, they calm. */
	private void fog(int tick, boolean anyAboard)
	{
		if(anyAboard && bus.getState() == Bus.State.DRIVING && Denizens.fog(bus.center()) >= setting("sprintFogDensity", 5))
			sprintUntil = tick + SPRINT_GRACE;
		if(tick < sprintUntil)
		{
			double chaser = setting("chaserPercent", 25) / 100.0;
			double perTick = (setting("speed", 7) + setting("chaserExtraSpeed", 1.0)) / 20;
			double chaserSpeed = Math.sqrt(perTick * 0.454);
			for(Mob mob : bus.game.spawnManager.getEntities())
			{
				if(!(mob instanceof Zombie z) || !mob.isValid() || sprinting.containsKey(mob.getUniqueId()) || !SpecialZombies.maySprint(mob)
						|| Crawlers.isCrawler(mob) || Denizens.is(mob))
					continue;
				AttributeInstance a = mob.getAttribute(com.theprogrammingturkey.comz.util.ApiCompat.MOVEMENT_SPEED);
				if(a == null)
					continue;
				boolean was = mob.hasMetadata(ZombieSounds.SPRINTER);
				sprinting.put(mob.getUniqueId(), new double[]{a.getBaseValue(), was ? 0 : 1});
				double to = Math.random() < chaser ? Math.max(chaserSpeed, a.getBaseValue()) : was ? a.getBaseValue() : a.getBaseValue() * 1.25;
				a.setBaseValue(to);
				if(!was)
					ZombieSounds.markSprinter(z);
			}
		}
		else if(!sprinting.isEmpty())
			calm();
	}

	/** The zombies the fog set sprinting back to how they were. */
	void calm()
	{
		for(Map.Entry<UUID, double[]> e : sprinting.entrySet())
		{
			if(!(Bukkit.getEntity(e.getKey()) instanceof Mob mob) || !mob.isValid())
				continue;
			AttributeInstance a = mob.getAttribute(com.theprogrammingturkey.comz.util.ApiCompat.MOVEMENT_SPEED);
			if(a != null)
				a.setBaseValue(e.getValue()[0]);
			if(e.getValue()[1] > 0)
				mob.removeMetadata(ZombieSounds.SPRINTER, COMZombies.getPlugin());
		}
		sprinting.clear();
	}

	String status()
	{
		StringBuilder b = new StringBuilder("windows");
		for(int i = 0; i < boards.length; i++)
			b.append(' ').append(boards[i]).append(latched[i] != null ? "*" : "");
		return b.append(" climbing ").append(climbing.size()).append(" entering ").append(entering.size()).append(" inside ")
				.append(inside.size()).append(" leaping ").append(leaping.size()).append(" roof ").append(roof.size()).append(" exiting ")
				.append(exiting.size()).append(" sprinting ").append(sprinting.size()).toString();
	}
}
