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
	private static final int FALL_TICKS = 10, REPAIR_TICKS = 12, ATTACK_TICKS = 20, SPRINT_GRACE = 200;

	private final Bus bus;
	private final BusShape shape;
	/** Each window's boards still on; each board's ticks left falling off (0: on, or gone). */
	private final int[] boards;
	private final int[][] falling;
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
	private static final int ENTER_TICKS = 14;
	/** What each held zombie's renderers were last told ("hang", "walk", "idle"), and when (sent again now and then for
	 * players who come by later). */
	private final Map<UUID, String> told = new HashMap<>();
	/** Zombies that broke in: where they are in the bus (x, z). */
	private final Map<UUID, double[]> inside = new HashMap<>();
	private final Map<UUID, Integer> lastAttack = new HashMap<>(), lastRepair = new HashMap<>();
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
		latched = new UUID[n];
		nextTear = new int[n];
		plankAt = new int[n];
		java.util.Arrays.fill(plankAt, -1);
		for(int i = 0; i < n; i++)
		{
			boards[i] = shape.windows.get(i).boards().size();
			falling[i] = new int[boards[i]];
		}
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

	/** The boards on the windows (turned with the bus); one torn off falls away, spinning; one gone isn't drawn. */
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
				if(falling[i][k] > 0)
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

	// --------------------------------------------------------------------------------------------------------- tick

	void tick(int tick)
	{
		for(int[] f : falling)
			for(int k = 0; k < f.length; k++)
				if(f[k] > 0)
					f[k]--;
		keepOut();
		if(!inMatch())
			return;
		List<Player> aboard = new ArrayList<>();
		for(Player p : bus.riders())
			if(bus.game.isPlayerPlaying(p) && !bus.game.downedPlayerManager.isDownedPlayer(p))
				aboard.add(p);
		if(aboard.isEmpty())
			releaseAll();
		else
		{
			hangers(tick);
			climbingIn(tick);
			walkingIn(tick);
			climbers(tick, aboard);
			if(tick % 20 == 0)
				retell();
			if(setting("zombiesBoard", 1) > 0)
				latchOn(tick);
		}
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
			double x0 = hb[0] - half, x1 = hb[3] + half, z0 = hb[2] - half, z1 = hb[5] + half;
			if(q[0] <= x0 || q[0] >= x1 || q[2] <= z0 || q[2] >= z1 || q[1] > hb[4] || q[1] + e.getHeight() < 0.3)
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
	private void latchOn(int tick)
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
			if(p.getListeningPluginChannels().contains(SpecialZombies.CHANNEL) && p.getLocation().distanceSquared(mob.getLocation()) <= 96 * 96)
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
		java.util.Arrays.fill(plankAt, -1);
	}

	/** Whether this mob is hanging on the bus or inside it (moved by the bus alone). */
	boolean holds(Entity e)
	{
		UUID id = e.getUniqueId();
		if(inside.containsKey(id) || climbing.containsKey(id) || entering.containsKey(id))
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
	Location goalFor(Mob mob)
	{
		Location l = mob.getLocation();
		Vector best = null;
		double bestD = Double.MAX_VALUE;
		for(int pass = 0; pass < 2 && best == null; pass++)
			for(int i = 0; i < shape.windows.size(); i++)
			{
				if(pass == 0 && latched[i] != null)
					continue;
				Vector w = bus.world(shape.windows.get(i).latch());
				double d = (w.getX() - l.getX()) * (w.getX() - l.getX()) + (w.getZ() - l.getZ()) * (w.getZ() - l.getZ());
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
				double d = (w.getX() - l.getX()) * (w.getX() - l.getX()) + (w.getZ() - l.getZ()) * (w.getZ() - l.getZ());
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

	/** F by a window with boards off, inside: one back on (a barrier repair's points), now and then. Null: none near. */
	Bus.Prompt repairPrompt(Player p)
	{
		Location l = p.getLocation();
		int best = -1;
		double bestD = 1.9 * 1.9;
		for(int i = 0; i < shape.windows.size(); i++)
		{
			if(boards[i] >= shape.windows.get(i).boards().size())
				continue;
			BusShape.Window w = shape.windows.get(i);
			Vector at = bus.world(new Vector3f(w.side() * 1.0f, shape.floor, (float) ((w.z0() + w.z1()) / 2)));
			double d = (at.getX() - l.getX()) * (at.getX() - l.getX()) + (at.getZ() - l.getZ()) * (at.getZ() - l.getZ());
			if(d < bestD && Math.abs(l.getY() - at.getY()) < 1.5)
			{
				bestD = d;
				best = i;
			}
		}
		if(best < 0)
			return null;
		final int window = best;
		return new Bus.Prompt(Bus.message("repair", "&aPress {key} to board up the window"), 0, () -> repair(window, p));
	}

	private void repair(int i, Player p)
	{
		int tick = Bukkit.getCurrentTick();
		Integer last = lastRepair.get(p.getUniqueId());
		if(last != null && tick - last < REPAIR_TICKS)
			return;
		if(boards[i] >= shape.windows.get(i).boards().size())
			return;
		lastRepair.put(p.getUniqueId(), tick);
		falling[i][boards[i]] = 0;
		boards[i]++;
		BusShape.Window w = shape.windows.get(i);
		Vector at = bus.world(new Vector3f(w.side() * (Math.abs(w.latch().x) - 0.45f), 2.3f, (float) ((w.z0() + w.z1()) / 2)));
		bus.world.playSound(new Location(bus.world, at.getX(), at.getY(), at.getZ()), "mz:repair", SoundCategory.PLAYERS, 1f, 1f);
		if(inMatch())
		{
			int pay = Barrier.configReward() * (bus.game.isDoublePoints() ? 2 : 1);
			if(pay > 0)
			{
				PointManager.INSTANCE.addPoints(p, pay);
				PointManager.INSTANCE.notifyPlayer(p);
			}
		}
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
		return b.append(" climbing ").append(climbing.size()).append(" inside ").append(inside.size()).append(" sprinting ")
				.append(sprinting.size()).toString();
	}
}
