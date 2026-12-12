package com.theprogrammingturkey.comz.game.bus;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.util.Colors;
import io.papermc.paper.entity.TeleportFlag;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A bus on its route in a world: the model (item displays riding one invisible root that it moves every tick), where it
 * is along the route and how fast it goes, its body on its springs, its wheels, the players in its seats.
 * <p>
 * It waits at a stop until a player starts it (or calls it to another stop), then pulls away, speeds up to its top speed,
 * slows for bends and stops at the next stop, its front door at the stop's point. The body follows the ground under each
 * wheel and rides on springs: it pitches as it brakes and pulls away, leans out on bends, bounces over bumps, shakes as
 * it idles. Zombies in its way are run down; players are shoved aside.
 * <p>
 * Players without the client mod ride in its seats (press F at a door; sneak to get off at the nearest door). The mod is
 * sent the bus's floor, walls and seats (Buses), so its players walk about in it, on its roof and up its ladder while it
 * drives, carried along with it.
 */
public final class Bus
{
	public enum State
	{
		/** At a stop, waiting for a player to start it. */
		WAITING,
		/** Started: honking, about to pull away. */
		LEAVING,
		DRIVING
	}

	/** The prompt for a player near the bus or one of its stops, and what F does there. */
	public record Prompt(String text, double distanceSquared, Runnable action, Runnable sneak)
	{
		public Prompt(String text, double distanceSquared, Runnable action)
		{
			this(text, distanceSquared, action, null);
		}

		/** F: the action, or sneaking (and there is one), the sneak action (the bus's doors). */
		public void run(Player p)
		{
			(p.isSneaking() && sneak != null ? sneak : action).run();
		}
	}

	/** Ticks over which every client smooths each move of the model and the seats (they are moved every tick). */
	static final int SMOOTH = 2;
	private static final int HISTORY = 24;
	/** A player counts as on the bus this long after they last were (ticks): a moment of lag never takes them off it. */
	private static final int ABOARD_GRACE = 40;
	private static final double DT = 0.05;
	private static final double ENGINE_SECONDS = 2.0;
	/** The doors: ticks to open or shut, ticks after pulling in before they open, ticks before pulling away they start to
	 * shut (so they're shut a moment before it goes). */
	private static final int DOOR_TICKS = 14, DOOR_OPEN_AFTER = 10, DOOR_SHUT_BEFORE = 22;

	final Game game;
	final World world;
	final BusRoute route;
	final BusPath path;
	final BusShape shape = BusShape.get();
	/** An admin's test drive in the arena itself (/z bus test), not a match's bus. */
	final boolean test;
	/** Where the middle of the bus stops for each stop: its front door at the stop's point. */
	private final double[] stopS;
	private final double[][] stopPoints;

	private State state = State.WAITING;
	private int stateTicks, tick;
	private int at, target, called = -1;
	private double remaining;
	private double s, v, accel;
	private UUID starter;

	// the body on its springs (heave: the height of the ground under the bus's middle, plus the bounce)
	private double heave, heaveV, pitch, pitchV, roll, rollV;
	private boolean settled;
	private double spin, steer, yaw;
	private double ox, oz;
	private final double[] wheelGround;
	/** The last positions (x, y, z, yaw, pitch): players with the mod are where the bus was a moment ago, for them. */
	private final ArrayDeque<double[]> history = new ArrayDeque<>();

	/**
	 * The root the model rides: moved every tick, never turned. (A vehicle teleported turns its passengers by as much as it
	 * turned: turned to the bus's heading, it turned the model's parts too, on top of their own turning with the bus.)
	 */
	private ItemDisplay root;
	/** Where the bus is and which way it faces, for the client mod (an invisible display, moved with the root, turned). */
	private ItemDisplay beacon;
	private final List<ItemDisplay> parts = new ArrayList<>(), wheels = new ArrayList<>();
	private final Map<UUID, Integer> seated = new HashMap<>();
	private final Map<Integer, ItemDisplay> seatEntities = new HashMap<>();
	private final Map<UUID, Integer> lastHit = new HashMap<>();
	private final Set<Long> tickets = new HashSet<>();
	private final List<ItemDisplay> doorPanels = new ArrayList<>();
	/** Zombies against it: its windows' boards, the zombies hanging on and inside, the fog's sprinters (in a match). */
	final BusSiege siege;
	/** Each doorway's doors: how far open (0 shut, 1 open), whether opening (else shutting), whether shut (solid, for
	 * the mod). They open at a stop and shut before it pulls away; players open and shut them while it waits. */
	private final double[] doorOpen;
	private final boolean[] doorWant, doorShut;
	/** Ticks counted down at this stop towards leaving by itself (the route's timer; only once a linked door is open). */
	private int waited;
	private int nextEngine, nextAmbience, nextHorn = -1;
	private boolean removingSeat;

	Bus(Game game, World world, BusRoute route, boolean test)
	{
		this.game = game;
		this.world = world;
		this.route = route;
		this.path = route.path();
		this.test = test;
		int[] nodes = route.stopNodes();
		stopS = new double[nodes.length];
		stopPoints = new double[nodes.length][];
		double door = frontDoorZ();
		for(int i = 0; i < nodes.length; i++)
		{
			stopS[i] = path.wrap(path.nodeS(nodes[i]) - door);
			BusRoute.Node n = route.nodes.get(nodes[i]);
			stopPoints[i] = new double[]{n.x, n.y, n.z};
		}
		wheelGround = new double[shape.wheels.size()];
		doorOpen = new double[shape.doors.size()];
		doorWant = new boolean[shape.doors.size()];
		doorShut = new boolean[shape.doors.size()];
		java.util.Arrays.fill(doorOpen, 1);
		java.util.Arrays.fill(doorWant, true);
		siege = new BusSiege(this);
		at = target = 0;
		s = stopS[0];
		try
		{
			place();
			spawn();
		} catch(RuntimeException e)
		{
			// Whatever was already put in the world would stay there for good (the bus never starts, so nothing removes it)
			try
			{
				remove();
			} catch(RuntimeException ignored)
			{
			}
			throw e;
		}
	}

	private double frontDoorZ()
	{
		BusShape.Door best = null;
		for(BusShape.Door d : shape.doors)
			if(best == null || d.z0() > best.z0())
				best = d;
		return best == null ? 0 : (best.z0() + best.z1()) / 2;
	}

	// ------------------------------------------------------------------------------------------------------ settings

	private static double setting(String name, double fallback)
	{
		return COMZombies.getPlugin().getConfig().getDouble("config.bus." + name, fallback);
	}

	static String message(String name, String fallback)
	{
		String key = com.theprogrammingturkey.comz.game.managers.DoorProximityManager.INSTANCE.getKeyLabel();
		return Colors.translateAlternateColorCodes('&',
				COMZombies.getPlugin().getConfig().getString("config.bus.messages." + name, fallback).replace("{key}", key));
	}

	// ------------------------------------------------------------------------------------------------------- queries

	/** For the console: where it is and how it sits, and its entities. */
	public String status()
	{
		int riding = root == null ? 0 : root.getPassengers().size();
		ItemDisplay b = beacon;
		return String.format(java.util.Locale.ROOT,
				"%s doors %s wait %d/%d stop %d->%d s=%.2f/%.1f v=%.2f a=%.2f left=%.1f | at %.2f %.3f %.2f yaw %.1f pitch %.2f roll %.2f | root %s %s passengers %d/%d seated %d parts' yaw %s",
				state, java.util.Arrays.toString(doorOpen), waited, timerTicks(), at, target, s, path.length(), v, accel, remaining, ox, heave, oz, Math.toDegrees(yaw), Math.toDegrees(pitch),
				Math.toDegrees(roll), root == null ? "none" : root.isValid() ? "ok" : "gone",
				b == null ? "" : String.format(java.util.Locale.ROOT, "%.2f %.3f %.2f yaw %.1f (root %.1f)", b.getLocation().getX(), b.getLocation().getY(),
						b.getLocation().getZ(), b.getLocation().getYaw(), root == null ? 0f : root.getLocation().getYaw()), riding, parts.size() + wheels.size(), seated.size(),
				parts.isEmpty() ? "-" : String.format(java.util.Locale.ROOT, "%.1f/%.1f", parts.get(0).getLocation().getYaw(), parts.get(0).getLocation().getPitch()))
				+ " | " + siege.status();
	}

	public String worldName()
	{
		return world.getName();
	}

	public State getState()
	{
		return state;
	}

	public double speed()
	{
		return v;
	}

	public boolean isOurs(Entity e)
	{
		return e == root || e == beacon || parts.contains(e) || wheels.contains(e) || doorPanels.contains(e)
				|| siege.displays().contains(e) || seatEntities.containsValue(e);
	}

	public boolean isSeated(Player p)
	{
		return seated.containsKey(p.getUniqueId());
	}

	/** Whether a doorway's doors are shut (for the mod: then they're solid, the doorway closed). */
	boolean doorShut(int door)
	{
		return doorShut[door];
	}

	int rootId()
	{
		return beacon == null ? -1 : beacon.getEntityId();
	}

	double yaw()
	{
		return yaw;
	}

	double heave()
	{
		return heave;
	}

	Location center()
	{
		return new Location(world, ox, heave + 1.5, oz);
	}

	private double[] heading()
	{
		return new double[]{Math.sin(yaw), Math.cos(yaw)};
	}

	/** A world point in bus space as the bus is now: x (left), y (up, the floor's slope taken off), z (forwards). */
	double[] local(double x, double y, double z, double[] at)
	{
		double sy = Math.sin(at[3]), cy = Math.cos(at[3]);
		double dx = x - at[0], dz = z - at[2];
		double lx = dx * cy - dz * sy;
		double lz = dx * sy + dz * cy;
		double ly = y - at[1] - lz * Math.tan(at[4]);
		return new double[]{lx, ly, lz};
	}

	double[] now()
	{
		return new double[]{ox, heave, oz, yaw, pitch};
	}

	/** A bus-space point in the world as the bus is now (turned, tilted and rolled with the body). */
	Vector world(Vector3f p)
	{
		Vector3f w = orientation().transform(new Vector3f(p));
		return new Vector(ox + w.x, heave + w.y, oz + w.z);
	}

	private Quaternionf orientation()
	{
		return new Quaternionf().rotateY((float) yaw).rotateX((float) -pitch).rotateZ((float) roll);
	}

	/**
	 * Whether a player (with the mod: walking on the bus) is on it: in it, on its roof, on a step or its ladder. Players
	 * see the bus where it was a moment ago, so its last few places all count.
	 */
	public boolean aboard(Player p)
	{
		if(isSeated(p))
			return true;
		if(!p.getWorld().equals(world))
			return false;
		Location l = p.getLocation();
		if(Math.abs(l.getX() - ox) > 16 || Math.abs(l.getZ() - oz) > 16)
			return false;
		for(double[] h : history)
		{
			double[] q = local(l.getX(), l.getY(), l.getZ(), h);
			if(shape.riding(q[0], q[1], q[2], 0.35))
				return true;
		}
		return false;
	}

	/**
	 * Whether a player is in the bus (in a seat, or inside its body: between its walls, from under its floor to its roof),
	 * at any of its last few places: shielded from fire and lava there, even where the bus sits in a lava pool. Not
	 * outside it (clinging to its side, its ladder, its roof).
	 */
	public boolean shields(Player p)
	{
		if(isSeated(p))
			return true;
		if(!p.getWorld().equals(world))
			return false;
		Location l = p.getLocation();
		if(Math.abs(l.getX() - ox) > 16 || Math.abs(l.getZ() - oz) > 16)
			return false;
		// inside its body: between its walls, its front and back, from under its floor (sunk, or on a step) to its roof;
		// not hanging on outside, on the ladder or on the roof
		float[] in = shape.ride.get(0);
		int n = 0;
		for(double[] h : history)
		{
			if(n++ >= 8)
				break;
			double[] q = local(l.getX(), l.getY(), l.getZ(), h);
			if(q[0] >= in[0] && q[0] <= in[3] && q[2] >= in[2] && q[2] <= in[5] && q[1] >= -1.0 && q[1] <= in[4])
				return true;
		}
		return false;
	}

	/**
	 * Whether the bus stands on this spot (a mob's feet at x, floor, z): ZombiePathing's planner walks round it, not through
	 * it (it is no blocks to the server). Its body's own outline, so the spots beside it (its windows', its doors') stay
	 * free.
	 */
	public boolean blocksSpot(double x, double floor, double z)
	{
		if(Math.abs(x - ox) > 8 || Math.abs(z - oz) > 8)
			return false;
		double[] q = local(x, floor, z, now());
		return inFootprint(q, 0.25) && q[1] > -1.0 && q[1] < shape.roofTop;
	}

	/**
	 * Whether a bus-space point (x, z) is on the bus's footprint (its body: between its sides, from its back bumper to its
	 * plough), grown by `grow`. The zombies' route planner and the push that keeps mobs out of it both go by this, so a
	 * route along its side is never one the push undoes.
	 */
	boolean inFootprint(double[] q, double grow)
	{
		float[] in = shape.ride.get(0);
		return q[0] > in[0] - grow && q[0] < in[3] + grow && q[2] > in[2] - 0.25 - grow && q[2] < in[5] + 0.55 + grow;
	}

	/**
	 * Whether the bus stands in the way from `from` to `to`: the straight line between them (on the ground, up to the bus's
	 * roof) crosses its body, a little grown.
	 */
	public boolean between(Location from, Location to)
	{
		if(from.getWorld() != world || to.getWorld() != world)
			return false;
		double[] here = now();
		double[] a = local(from.getX(), from.getY(), from.getZ(), here), b = local(to.getX(), to.getY(), to.getZ(), here);
		double len = Math.hypot(b[0] - a[0], b[2] - a[2]);
		int steps = Math.max(1, (int) Math.ceil(len / 0.25));
		for(int i = 0; i <= steps; i++)
		{
			double k = i / (double) steps;
			double[] q = {a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k};
			if(inFootprint(q, 0.4) && q[1] > -1.5 && q[1] < shape.roofTop)
				return true;
		}
		return false;
	}

	/**
	 * A way round the bus for a mob at `from` stuck getting to `to` (it is between them): the corner of the bus (a little
	 * out from it, on the ground) that makes the shortest walk from one to the other.
	 */
	public Location cornerToward(Location from, Location to)
	{
		double[] a = local(from.getX(), from.getY(), from.getZ(), now()), b = local(to.getX(), to.getY(), to.getZ(), now());
		float[] in = shape.ride.get(0);
		double best = Double.MAX_VALUE;
		double[] pick = null;
		for(double cx : new double[]{in[0] - 1.0, in[3] + 1.0})
			for(double cz : new double[]{in[2] - 1.2, in[5] + 1.5})
			{
				double d = Math.hypot(cx - a[0], cz - a[2]) + Math.hypot(b[0] - cx, b[2] - cz);
				// (not the corner it is already at)
				if(Math.hypot(cx - a[0], cz - a[2]) < 1.0)
					continue;
				if(d < best)
				{
					best = d;
					pick = new double[]{cx, cz};
				}
			}
		if(pick == null)
			return null;
		Vector w = world(new Vector3f((float) pick[0], 0, (float) pick[1]));
		return new Location(world, w.getX(), groundAt(world, w.getX(), w.getZ(), heave), w.getZ());
	}

	/** Whether a spot is near this bus (within `r` blocks of its middle). */
	public boolean near(Location l, double r)
	{
		return l.getWorld() == world && Math.abs(l.getX() - ox) < r && Math.abs(l.getZ() - oz) < r;
	}

	/** How far open a doorway's doors are (0 shut, 1 open). */
	double doorOpenness(int door)
	{
		return doorOpen[door];
	}

	/** For the log: where a player is in this bus's space now (x, y, z). */
	public String localOf(Player p)
	{
		Location l = p.getLocation();
		double[] q = local(l.getX(), l.getY(), l.getZ(), now());
		return String.format(java.util.Locale.ROOT, "%.2f %.2f %.2f (bus at %.2f %.2f %.2f, %s, seated %s)", q[0], q[1], q[2], ox, heave, oz, state,
				isSeated(p));
	}

	// -------------------------------------------------------------------------------------------------------- model

	private static ItemStack modelItem(String model)
	{
		ItemStack stack = new ItemStack(Material.PAPER);
		ItemMeta meta = stack.getItemMeta();
		meta.setItemModel(new NamespacedKey("mzguns", model));
		stack.setItemMeta(meta);
		return stack;
	}

	/** Where the bus is, facing its way (the beacon's place). */
	private Location rootLocation()
	{
		Location l = new Location(world, ox, heave, oz);
		l.setYaw((float) -Math.toDegrees(yaw));
		l.setPitch((float) -Math.toDegrees(pitch));
		return l;
	}

	private void spawn()
	{
		if(beacon != null)
			Buses.gone(this);
		removeModel();
		Location at = rootLocation();
		// The root and the parts unturned: a display also turns its model by its own yaw and pitch, on top of its
		// transformation (which turns them with the bus)
		Location flat = at.clone();
		flat.setYaw(0);
		flat.setPitch(0);
		root = world.spawn(flat, ItemDisplay.class, d ->
		{
			d.setPersistent(false);
			d.setTeleportDuration(SMOOTH);
		});
		Buses.track(root);
		beacon = world.spawn(at, ItemDisplay.class, d ->
		{
			d.setPersistent(false);
			d.setTeleportDuration(SMOOTH);
		});
		Buses.track(beacon);
		for(BusShape.Part part : shape.parts)
		{
			ItemDisplay d = part(flat, part.model());
			parts.add(d);
			root.addPassenger(d);
		}
		for(BusShape.Wheel w : shape.wheels)
		{
			ItemDisplay d = part(flat, w.model());
			wheels.add(d);
			root.addPassenger(d);
		}
		for(BusShape.Door ignored : shape.doors)
			for(int k = 0; k < 4; k++)
			{
				ItemDisplay d = part(flat, k < 2 ? shape.doorModel : shape.doorModelBack);
				doorPanels.add(d);
				root.addPassenger(d);
			}
		siege.spawn(flat, root);
		light();
		pose();
		Buses.announce(this);
	}

	ItemDisplay part(Location at, String model)
	{
		ItemDisplay d = world.spawn(at, ItemDisplay.class, e ->
		{
			e.setPersistent(false);
			e.setItemStack(modelItem(model));
			e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
			e.setViewRange(4f);
			e.setInterpolationDuration(SMOOTH);
		});
		Buses.track(d);
		return d;
	}

	private boolean valid()
	{
		if(root == null || !root.isValid() || beacon == null || !beacon.isValid())
			return false;
		for(ItemDisplay d : parts)
			if(!d.isValid())
				return false;
		for(ItemDisplay d : wheels)
			if(!d.isValid())
				return false;
		for(ItemDisplay d : doorPanels)
			if(!d.isValid())
				return false;
		for(ItemDisplay d : siege.displays())
			if(!d.isValid())
				return false;
		return true;
	}

	private void removeModel()
	{
		if(root != null)
		{
			Buses.untrack(root);
			root.eject();
			root.remove();
		}
		if(beacon != null)
		{
			Buses.untrack(beacon);
			beacon.remove();
		}
		beacon = null;
		for(ItemDisplay d : parts)
		{
			Buses.untrack(d);
			d.remove();
		}
		for(ItemDisplay d : wheels)
		{
			Buses.untrack(d);
			d.remove();
		}
		for(ItemDisplay d : doorPanels)
		{
			Buses.untrack(d);
			d.remove();
		}
		for(ItemDisplay d : siege.displays())
		{
			Buses.untrack(d);
			d.remove();
		}
		siege.clearDisplays();
		root = null;
		parts.clear();
		wheels.clear();
		doorPanels.clear();
	}

	/** Takes the bus away: its riders off at the doors, the model gone, the chunks let go. */
	void remove()
	{
		for(UUID id : new ArrayList<>(seated.keySet()))
		{
			Player p = Bukkit.getPlayer(id);
			if(p != null)
				unseat(p, true);
			else
				seated.remove(id);
		}
		for(ItemDisplay seat : seatEntities.values())
		{
			Buses.untrack(seat);
			seat.remove();
		}
		seatEntities.clear();
		siege.releaseAll();
		siege.calm();
		Buses.gone(this);
		removeModel();
		for(long key : tickets)
			world.removePluginChunkTicket((int) (key >> 32), (int) key, COMZombies.getPlugin());
		tickets.clear();
	}

	// --------------------------------------------------------------------------------------------------------- tick

	void tick()
	{
		tick++;
		if(!valid())
			spawn();
		drive();
		doors();
		place();
		pose();
		if(Math.abs(v) > 1.0)
			hits();
		siege.tick(tick);
		noteAboard();
		engine();
		horn();
		checkRiders();
		if(tick % 20 == 0)
			light();
		if(tick % 100 == 0)
			Buses.announce(this);
		holdChunks();
	}

	private void drive()
	{
		stateTicks++;
		switch(state)
		{
			case WAITING ->
			{
				v = 0;
				accel = 0;
				if(called == at)
					called = -1;
				int auto = timerTicks();
				if(auto > 0 && armed())
					waited++;
				if(called >= 0 && stateTicks >= 60)
					leave(null);
				else if(auto > 0 && waited >= auto)
					leave(null);
			}
			case LEAVING ->
			{
				v = 0;
				accel = 0;
				if(stateTicks >= departTicks())
				{
					state = State.DRIVING;
					stateTicks = 0;
				}
			}
			case DRIVING ->
			{
				double vmax = setting("speed", 7), a = setting("acceleration", 1.8), b = setting("braking", 2.5);
				double allowed = path.speedLimit(s, vmax, setting("cornering", 2.2), b);
				allowed = Math.min(allowed, Math.sqrt(2 * b * Math.max(0, remaining - 0.05)));
				double nv = Math.min(v + a * DT, allowed);
				nv = Math.max(nv, v - 1.6 * b * DT);
				if(remaining > 0.05)
					nv = Math.max(nv, 0.5);
				accel = (nv - v) / DT;
				double ds = (v + nv) / 2 * DT;
				v = nv;
				// there (or as good as: it slows to nothing in the last few centimetres)
				if(ds >= remaining - 0.05)
				{
					s = path.wrap(s + remaining);
					arrive();
					return;
				}
				s = path.wrap(s + ds);
				remaining -= ds;
			}
		}
	}

	/** How long it waits at a stop before leaving by itself (the route's timer, or bus.autoDepartSeconds): 0, never. */
	private int timerTicks()
	{
		double sec = route.timer > 0 ? route.timer : setting("autoDepartSeconds", 0);
		return (int) Math.round(sec * 20);
	}

	/** Whether the countdown runs: the route has no linked doors, or one of them is open (a test drive: always). */
	private boolean armed()
	{
		if(route.links.isEmpty() || test)
			return true;
		for(com.theprogrammingturkey.comz.game.features.Door d : game.doorManager.getDoors())
			if(d.isOpened() && route.links.contains(d.doorID))
				return true;
		return false;
	}

	/** " (leaves in 4:32)" while the countdown runs, else "". */
	private String countdown()
	{
		int auto = timerTicks();
		if(auto <= 0 || !armed() || state != State.WAITING)
			return "";
		int left = Math.max(0, (auto - waited + 19) / 20);
		return message("countdown", " &7(leaves in {time})").replace("{time}", String.format(java.util.Locale.ROOT, "%d:%02d", left / 60, left % 60));
	}

	private static int departTicks()
	{
		return Math.max(1, (int) Math.round(setting("departDelaySeconds", 3) * 20));
	}

	/**
	 * The doors: open at a stop (a moment after pulling in), shut a little before it pulls away, each way with its sound
	 * (a hiss of air, the leaves folding, a thump). Shut, the mod is told they're solid.
	 */
	private void doors()
	{
		if(!canWorkDoors())
			for(int i = 0; i < doorWant.length; i++)
				setDoor(i, false);
		else if(state == State.WAITING && stateTicks == DOOR_OPEN_AFTER)
			for(int i = 0; i < doorWant.length; i++)
				setDoor(i, true);
		boolean changed = false;
		for(int i = 0; i < doorOpen.length; i++)
		{
			doorOpen[i] = Math.max(0, Math.min(1, doorOpen[i] + (doorWant[i] ? 1.0 : -1.0) / DOOR_TICKS));
			boolean shut = doorOpen[i] < 0.4;
			if(shut != doorShut[i])
			{
				doorShut[i] = shut;
				changed = true;
			}
		}
		if(changed)
			Buses.announce(this);
	}

	/** Whether the doors can be opened and shut now: stopped, and not about to pull away (then they shut). */
	private boolean canWorkDoors()
	{
		return state == State.WAITING || (state == State.LEAVING && stateTicks < departTicks() - DOOR_SHUT_BEFORE);
	}

	/** A doorway's doors set opening or shutting (with their sound, if that's a change). */
	private void setDoor(int i, boolean open)
	{
		if(doorWant[i] == open)
			return;
		doorWant[i] = open;
		BusShape.Door d = shape.doors.get(i);
		Vector w = world(new Vector3f(d.hingeX(), 1.8f, (float) ((d.z0() + d.z1()) / 2)));
		world.playSound(new Location(world, w.getX(), w.getY(), w.getZ()), open ? "mz:bus_door_open" : "mz:bus_door_close",
				SoundCategory.NEUTRAL, 1.1f, 0.95f + (float) Math.random() * 0.1f);
	}

	/** The doorway a player stands by (inside or out, within 2.2 blocks of its middle), or -1. */
	private int doorwayBy(Player p)
	{
		Location l = p.getLocation();
		int best = -1;
		double bestD = 2.2 * 2.2;
		for(int i = 0; i < shape.doors.size(); i++)
		{
			BusShape.Door d = shape.doors.get(i);
			Vector w = world(new Vector3f(d.hingeX(), d.bottom(), (float) ((d.z0() + d.z1()) / 2)));
			double dx = w.getX() - l.getX(), dz = w.getZ() - l.getZ(), dy = l.getY() - w.getY();
			double dd = dx * dx + dz * dz;
			if(dy > -1.5 && dy < 2 && dd < bestD)
			{
				bestD = dd;
				best = i;
			}
		}
		return best;
	}

	/** Pulls in at the stop it was going to. */
	private void arrive()
	{
		// the sudden stop pitches the body forwards
		accel = -setting("braking", 2.5) * 2;
		v = 0;
		waited = 0;
		at = target;
		state = State.WAITING;
		stateTicks = 0;
		if(called == at)
			called = -1;
		world.playSound(root, "mz:bus_brake", SoundCategory.NEUTRAL, 1.4f, 1.0f);
		String name = route.stopName(at);
		for(Player p : riders())
			p.sendActionBar(com.theprogrammingturkey.comz.util.Colors.legacy(message("arrived", "&aThe bus is at {stop}").replace("{stop}", name)));
	}

	/** Starts the bus from the stop it's at (to the next stop, or the one it was called to). by: who started it, or null. */
	public boolean leave(Player by)
	{
		if(state != State.WAITING || !powered())
			return false;
		int n = stopS.length;
		target = called >= 0 && called != at ? called : (at + 1) % n;
		called = -1;
		remaining = path.wrap(stopS[target] - s);
		if(remaining < 1)
			remaining += path.length();
		state = State.LEAVING;
		stateTicks = 0;
		waited = 0;
		if(by != null)
			starter = by.getUniqueId();
		world.playSound(root, "mz:bus_horn", SoundCategory.NEUTRAL, 2.5f, 1.0f);
		world.playSound(root, "mz:bus_start", SoundCategory.NEUTRAL, 1.6f, 1.0f);
		nextEngine = tick + 30;
		nextHorn = -1;
		String name = route.stopName(target);
		for(Player p : riders())
			p.sendActionBar(com.theprogrammingturkey.comz.util.Colors.legacy(message("leaving", "&eThe bus is leaving for {stop}").replace("{stop}", name)));
		return true;
	}

	/** Someone at stop i wants the bus: it comes there next (straight there, past the other stops). */
	public void call(int stop, Player by)
	{
		if(state == State.WAITING && at == stop)
			return;
		called = stop;
		if(by != null && starter == null)
			starter = by.getUniqueId();
		if(state == State.WAITING)
			leave(by);
	}

	/** Where along the route the bus is, and how it sits: the ground under each wheel, the springs. */
	private void place()
	{
		double[] pf = path.pos(s + shape.frontAxle), pr = path.pos(s + shape.rearAxle);
		double hx = pf[0] - pr[0], hz = pf[2] - pr[2];
		double hl = Math.sqrt(hx * hx + hz * hz);
		if(hl < 1e-6)
		{
			double[] h = path.heading(s);
			hx = h[0];
			hz = h[1];
		}
		else
		{
			hx /= hl;
			hz /= hl;
		}
		double t = -shape.rearAxle / (shape.frontAxle - shape.rearAxle);
		ox = pr[0] + (pf[0] - pr[0]) * t;
		oz = pr[2] + (pf[2] - pr[2]) * t;
		yaw = Math.atan2(hx, hz);
		double lx = hz, lz = -hx; // the bus's left
		double gf = 0, gr = 0, gl = 0, gright = 0;
		int nf = 0, nr = 0, nl = 0, nri = 0;
		for(int i = 0; i < shape.wheels.size(); i++)
		{
			BusShape.Wheel w = shape.wheels.get(i);
			double wx = ox + lx * w.at().x + hx * w.at().z, wz = oz + lz * w.at().x + hz * w.at().z;
			double ref = w.at().z > 0 ? pf[1] : pr[1];
			double g = groundAt(world, wx, wz, ref);
			wheelGround[i] = g;
			if(w.at().z > 0) { gf += g; nf++; } else { gr += g; nr++; }
			if(w.at().x > 0) { gl += g; nl++; } else { gright += g; nri++; }
		}
		gf /= Math.max(1, nf);
		gr /= Math.max(1, nr);
		gl /= Math.max(1, nl);
		gright /= Math.max(1, nri);
		double track = 0;
		for(BusShape.Wheel w : shape.wheels)
			track = Math.max(track, Math.abs(w.at().x) * 2);
		double base = shape.frontAxle - shape.rearAxle;
		double groundMid = gr + (gf - gr) * t;
		double curve = path.curvature(s);
		double pitchTo = Math.atan2(gf - gr, base) + 0.012 * accel;
		double rollTo = Math.atan2(gl - gright, Math.max(1, track)) + 0.02 * v * v * curve;
		if(state != State.DRIVING)
		{
			// the engine idling: a shiver
			rollTo += 0.004 * Math.sin(tick * 1.7);
			pitchTo += 0.003 * Math.sin(tick * 1.1 + 1);
		}
		pitchTo = Math.max(-0.6, Math.min(0.6, pitchTo));
		rollTo = Math.max(-0.3, Math.min(0.3, rollTo));
		if(!settled)
		{
			heave = groundMid;
			pitch = pitchTo;
			roll = rollTo;
			heaveV = pitchV = rollV = 0;
			settled = true;
		}
		else
		{
			// a spring and a damper each way (bouncing at about once a second, settling in a couple of bounces)
			double w = 2 * Math.PI * 1.1, zeta = 0.3;
			for(int k = 0; k < 4; k++)
			{
				double h = DT / 4;
				heaveV += (w * w * (groundMid - heave) - 2 * zeta * w * heaveV) * h;
				pitchV += (w * w * (pitchTo - pitch) - 2 * zeta * w * pitchV) * h;
				rollV += (w * w * (rollTo - roll) - 2 * zeta * w * rollV) * h;
				heave += heaveV * h;
				pitch += pitchV * h;
				roll += rollV * h;
			}
			// never sunk into the ground, never left far above it
			if(heave < groundMid - 0.35)
			{
				heave = groundMid - 0.35;
				heaveV = Math.max(0, heaveV);
			}
			if(heave > groundMid + 1.2)
				heave = groundMid + 1.2;
		}
		spin += v * DT / shape.wheelRadius;
		double turn = Math.atan(base * path.curvature(s + shape.frontAxle));
		steer += (Math.max(-0.6, Math.min(0.6, turn)) - steer) * 0.35;
		history.addFirst(now());
		while(history.size() > HISTORY)
			history.removeLast();
	}

	/**
	 * The top of the ground at x, z near the height `ref` (the route's height there): the first surface a wheel would
	 * rest on, from a little over `ref` down (slabs, stairs and snow at their real heights; grass and flowers not at all).
	 */
	static double groundAt(World w, double x, double z, double ref)
	{
		int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
		int top = (int) Math.floor(ref + 1.2), bottom = (int) Math.floor(ref - 3);
		for(int by = top; by >= bottom; by--)
		{
			Block b = w.getBlockAt(bx, by, bz);
			if(b.getType().isAir())
				continue;
			// lava is driven over, on top (it has no collision box: the bus sank to its bottom)
			if(b.getType() == Material.LAVA)
			{
				if(by + 0.9 <= ref + 1.25)
					return by + 0.9;
				continue;
			}
			double maxY = -1;
			for(BoundingBox box : b.getCollisionShape().getBoundingBoxes())
				maxY = Math.max(maxY, box.getMaxY());
			if(maxY < 0)
				continue;
			double surface = by + maxY;
			if(surface <= ref + 1.25)
				return surface;
		}
		return ref;
	}

	/** Moves the model: the root to the bus's place, the body's parts turned with it, the wheels on the ground, turning. */
	private void pose()
	{
		if(root == null)
			return;
		Location at = rootLocation();
		beacon.teleport(at);
		Location still = at.clone();
		still.setYaw(0);
		still.setPitch(0);
		root.teleport(still, TeleportFlag.EntityState.RETAIN_PASSENGERS);
		Quaternionf q = orientation();
		float sc = shape.scale;
		for(int i = 0; i < parts.size(); i++)
		{
			Vector3f anchor = q.transform(new Vector3f(shape.parts.get(i).anchor()));
			move(parts.get(i), new Transformation(anchor, q, new Vector3f(sc, sc, sc), new Quaternionf()));
		}
		Quaternionf flat = new Quaternionf().rotateY((float) yaw).rotateX((float) -pitch);
		double sy = Math.sin(yaw), cy = Math.cos(yaw);
		for(int i = 0; i < wheels.size(); i++)
		{
			BusShape.Wheel w = shape.wheels.get(i);
			double rx = cy * w.at().x + sy * w.at().z, rz = -sy * w.at().x + cy * w.at().z;
			double ry = wheelGround[i] + shape.wheelRadius - heave;
			// a wheel hangs no further than its spring lets it from the body
			Vector3f fromBody = q.transform(new Vector3f(w.at()));
			ry = Math.max(fromBody.y - 0.25, Math.min(fromBody.y + 0.25, ry));
			Quaternionf r = new Quaternionf(flat).rotateY(w.steer() ? (float) steer : 0f).rotateX((float) spin);
			move(wheels.get(i), new Transformation(new Vector3f((float) rx, (float) ry, (float) rz), r, new Vector3f(1, 1, 1), new Quaternionf()));
		}
		// the doors: each panel turned about its hinge, stretched to its doorway
		int k = 0;
		for(int i = 0; i < shape.doors.size(); i++)
		{
			BusShape.Door d = shape.doors.get(i);
			double o = doorOpen[i];
			double theta = Math.toRadians(shape.doorFold) * o * o * (3 - 2 * o);
			float stretch = d.panelLength() / shape.doorPanel;
			for(float[] p : d.panels(theta))
			{
				if(k >= doorPanels.size())
					break;
				Vector3f hinge = q.transform(new Vector3f(p[0], p[1] + shape.doorAnchor, p[2]));
				move(doorPanels.get(k++), new Transformation(hinge, new Quaternionf(q).rotateY(p[3]), new Vector3f(1, 1, stretch), new Quaternionf()));
			}
		}
		siege.pose(q);
		for(Map.Entry<Integer, ItemDisplay> e : seatEntities.entrySet())
		{
			Location l = seatLocation(e.getKey());
			e.getValue().teleport(l, TeleportFlag.EntityState.RETAIN_PASSENGERS);
		}
	}

	static void move(ItemDisplay d, Transformation t)
	{
		Location l = d.getLocation();
		if(l.getYaw() != 0 || l.getPitch() != 0)
			d.setRotation(0, 0);
		d.setInterpolationDelay(0);
		d.setInterpolationDuration(SMOOTH);
		d.setTransformation(t);
	}

	private void light()
	{
		Block b = world.getBlockAt((int) Math.floor(ox), (int) Math.floor(heave + 2.2), (int) Math.floor(oz));
		Display.Brightness light = new Display.Brightness(b.getLightFromBlocks(), b.getLightFromSky());
		for(ItemDisplay d : parts)
			d.setBrightness(light);
		for(ItemDisplay d : wheels)
			d.setBrightness(light);
		for(ItemDisplay d : doorPanels)
			d.setBrightness(light);
		for(ItemDisplay d : siege.displays())
			d.setBrightness(light);
	}

	/** The chunks under and round the bus stay loaded while it's there (non-persistent displays vanish with their chunk). */
	private void holdChunks()
	{
		int cx = (int) Math.floor(ox) >> 4, cz = (int) Math.floor(oz) >> 4;
		Set<Long> want = new HashSet<>();
		for(int dx = -1; dx <= 1; dx++)
			for(int dz = -1; dz <= 1; dz++)
				want.add(((long) (cx + dx) << 32) | ((cz + dz) & 0xffffffffL));
		for(Iterator<Long> it = tickets.iterator(); it.hasNext(); )
		{
			long key = it.next();
			if(!want.contains(key))
			{
				world.removePluginChunkTicket((int) (key >> 32), (int) key, COMZombies.getPlugin());
				it.remove();
			}
		}
		for(long key : want)
			if(tickets.add(key))
				world.addPluginChunkTicket((int) (key >> 32), (int) key, COMZombies.getPlugin());
	}

	// ----------------------------------------------------------------------------------------------- what it hits

	/** Zombies in the bus's way go under it (fast enough) or are knocked aside; players not on it are shoved and hurt. */
	private void hits()
	{
		float[] hb = shape.hit;
		double[] here = now();
		double[] h = heading();
		double lx = h[1], lz = -h[0];
		double killSpeed = setting("killSpeed", 3.5);
		for(Entity e : world.getNearbyEntities(center(), 8, 4, 8))
		{
			if(!(e instanceof LivingEntity le) || le.isDead() || Buses.isBusEntity(e) || isOurs(e) || siege.holds(e))
				continue;
			if(e instanceof Player p && (p.getGameMode() == GameMode.SPECTATOR || aboard(p)))
				continue;
			Location l = e.getLocation();
			double[] q = local(l.getX(), l.getY(), l.getZ(), here);
			double half = e.getWidth() / 2;
			if(q[0] < hb[0] - half || q[0] > hb[3] + half || q[2] < hb[2] - half || q[2] > hb[5] + half
					|| q[1] > hb[4] || q[1] + e.getHeight() < hb[1])
				continue;
			Integer last = lastHit.get(e.getUniqueId());
			if(last != null && tick - last < 10)
				continue;
			lastHit.put(e.getUniqueId(), tick);
			boolean front = q[2] > hb[5] - 1.6;
			double side = q[0] >= 0 ? 1 : -1;
			Vector push = new Vector(lx * side, 0, lz * side).multiply(front ? 0.5 : 0.7);
			if(front)
				push.add(new Vector(h[0], 0, h[1]).multiply(v / 20 * 1.8));
			push.setY(front ? 0.45 : 0.25);
			world.playSound(l, "mz:bus_hit", SoundCategory.NEUTRAL, 1.0f, 0.9f + (float) Math.random() * 0.2f);
			if(e instanceof Mob mob && front && v >= killSpeed && runOver(mob))
				continue;
			e.setVelocity(push);
			if(e instanceof Player p && front && v >= killSpeed && !test)
				p.damage(setting("hitDamage", 4));
		}
		if(tick % 200 == 0)
			lastHit.values().removeIf(t -> tick - t > 40);
	}

	/** A zombie of the match under the bus: killed, as by whoever started the bus (or the nearest player). */
	private boolean runOver(Mob mob)
	{
		if(test || game.getStatus() != Game.GameStatus.INGAME || !game.spawnManager.getEntities().contains(mob))
			return false;
		Player credit = starter == null ? null : Bukkit.getPlayer(starter);
		if(credit == null || !game.isPlayerPlaying(credit))
			credit = game.spawnManager.getNearestPlayer(mob);
		if(credit == null)
			return false;
		game.damageMob(mob, credit, (float) mob.getHealth() + 1000f);
		return true;
	}

	// ------------------------------------------------------------------------------------------------------- sound

	/**
	 * The engine, over and over (its pitch up with the speed); over it, stopped, the bus idling (the engine ticking over,
	 * the body shaking, the air hissing now and then), and driving, the road (the tyres' roar, the body rattling, the
	 * wind), louder the faster it goes.
	 */
	private void engine()
	{
		double vmax = Math.max(1, setting("speed", 7));
		double f = Math.min(1, Math.abs(v) / vmax);
		if(tick >= nextEngine)
		{
			float pitchUp = (float) (0.72 + 0.6 * f + (accel > 0.3 ? 0.08 : 0));
			float volume = (float) (0.9 + 0.7 * f);
			world.playSound(root, "mz:bus_engine", SoundCategory.NEUTRAL, volume, pitchUp);
			nextEngine = tick + Math.max(10, (int) Math.round(20 * ENGINE_SECONDS / pitchUp) - 4);
		}
		if(tick >= nextAmbience)
		{
			if(state == State.DRIVING && Math.abs(v) > 0.8)
			{
				float pitchUp = (float) (0.8 + 0.4 * f);
				world.playSound(root, "mz:bus_drive", SoundCategory.NEUTRAL, (float) (0.5 + 1.0 * f), pitchUp);
				nextAmbience = tick + Math.max(10, (int) Math.round(20 * ENGINE_SECONDS / pitchUp) - 4);
			}
			else
			{
				world.playSound(root, "mz:bus_idle", SoundCategory.NEUTRAL, 1.0f, 0.97f + (float) Math.random() * 0.06f);
				nextAmbience = tick + (int) Math.round(20 * ENGINE_SECONDS) - 4;
			}
		}
	}

	/** Now and then (every hornMinSeconds to hornMaxSeconds, at random) it honks; 0 for either: never. */
	private void horn()
	{
		double lo = setting("hornMinSeconds", 10), hi = Math.max(lo, setting("hornMaxSeconds", 20));
		if(lo <= 0 || hi <= 0)
			return;
		if(nextHorn < 0)
		{
			nextHorn = tick + (int) Math.round(20 * (lo + Math.random() * (hi - lo)));
			return;
		}
		if(tick < nextHorn)
			return;
		world.playSound(root, "mz:bus_horn", SoundCategory.NEUTRAL, 2.5f, 0.97f + (float) Math.random() * 0.06f);
		nextHorn = -1;
	}

	// ------------------------------------------------------------------------------------------------------- riders

	/** Everyone on the bus: in its seats, and (with the mod) standing in it or on it. */
	List<Player> riders()
	{
		List<Player> out = new ArrayList<>();
		for(Player p : world.getPlayers())
			if(recentlyAboard(p))
				out.add(p);
		return out;
	}

	private final Map<UUID, Integer> lastAboard = new HashMap<>();

	/**
	 * Whether a player is on the bus, or was a moment ago (ABOARD_GRACE): what the zombies, fire and lava go by. A player
	 * with the mod is where their client put them, which runs behind the bus by their ping: now and then a lagging position
	 * falls outside it for a tick or two, which mustn't send every zombie after them on foot.
	 */
	public boolean recentlyAboard(Player p)
	{
		if(isSeated(p))
			return true;
		Integer last = lastAboard.get(p.getUniqueId());
		return last != null && tick - last <= ABOARD_GRACE && p.getWorld().equals(world) && !p.isDead();
	}

	private void noteAboard()
	{
		for(Player p : world.getPlayers())
			if(Math.abs(p.getLocation().getX() - ox) < 20 && Math.abs(p.getLocation().getZ() - oz) < 20 && aboard(p))
			{
				lastAboard.put(p.getUniqueId(), tick);
				// for MZMovementPlugin: no dolphin dive on the bus (its launch threw players out through the bus's walls)
				p.setMetadata("mz_on_bus", new org.bukkit.metadata.FixedMetadataValue(COMZombies.getPlugin(), Bukkit.getCurrentTick()));
			}
		if(tick % 200 == 0)
			lastAboard.values().removeIf(t -> tick - t > ABOARD_GRACE);
	}

	private Location seatLocation(int i)
	{
		BusShape.Seat seat = shape.seats.get(i);
		Vector w = world(new Vector3f(seat.at()).sub(0, 0.1f, 0));
		return new Location(world, w.getX(), w.getY(), w.getZ());
	}

	/** A player (without the mod) gets on: into the free seat nearest them. */
	public boolean board(Player p)
	{
		if(isSeated(p) || seated.size() >= shape.seats.size())
			return false;
		int best = -1;
		double bestD = Double.MAX_VALUE;
		for(int i = 0; i < shape.seats.size(); i++)
		{
			if(seatEntities.containsKey(i))
				continue;
			double d = seatLocation(i).distanceSquared(p.getLocation());
			if(d < bestD)
			{
				bestD = d;
				best = i;
			}
		}
		if(best < 0)
			return false;
		if(p.isInsideVehicle())
			p.leaveVehicle();
		Location at = seatLocation(best);
		ItemDisplay seat = world.spawn(at, ItemDisplay.class, d ->
		{
			d.setPersistent(false);
			d.setTeleportDuration(SMOOTH);
		});
		Buses.track(seat);
		// facing the way the seat does
		Vector3f f = shape.seats.get(best).facing();
		double[] h = heading();
		double fx = h[1] * f.x + h[0] * f.z, fz = -h[0] * f.x + h[1] * f.z;
		p.setRotation((float) Math.toDegrees(Math.atan2(-fx, fz)), 5f);
		if(!seat.addPassenger(p))
		{
			Buses.untrack(seat);
			seat.remove();
			return false;
		}
		seatEntities.put(best, seat);
		seated.put(p.getUniqueId(), best);
		world.playSound(at, "minecraft:block.iron_trapdoor.close", SoundCategory.PLAYERS, 0.5f, 0.8f);
		return true;
	}

	/** A seated player off the bus (at: put down outside the nearest door). */
	public void unseat(Player p, boolean atDoor)
	{
		Integer i = seated.remove(p.getUniqueId());
		if(i == null)
			return;
		ItemDisplay seat = seatEntities.remove(i);
		if(seat != null)
		{
			removingSeat = true;
			try
			{
				seat.eject();
				Buses.untrack(seat);
				seat.remove();
			}
			finally
			{
				removingSeat = false;
			}
		}
		if(atDoor && p.isOnline() && p.getWorld().equals(world))
			p.teleport(exitFor(p.getLocation()));
	}

	boolean removingSeat()
	{
		return removingSeat;
	}

	/** Where a player gets off: outside the door nearest them, on the ground (the other door if that one is blocked). */
	Location exitFor(Location from)
	{
		List<Location> exits = new ArrayList<>();
		for(BusShape.Door d : shape.doors)
		{
			Vector w = world(d.exit());
			double g = groundAt(world, w.getX(), w.getZ(), heave);
			exits.add(new Location(world, w.getX(), g + 0.01, w.getZ(), from.getYaw(), from.getPitch()));
		}
		exits.sort(java.util.Comparator.comparingDouble(l -> l.distanceSquared(from)));
		for(Location l : exits)
			if(l.getBlock().isPassable() && l.clone().add(0, 1, 0).getBlock().isPassable())
				return l;
		return exits.isEmpty() ? from : exits.get(0);
	}

	private int nextStop()
	{
		return called >= 0 && called != at ? called : (at + 1) % stopS.length;
	}

	private boolean powered()
	{
		return test || !COMZombies.getPlugin().getConfig().getBoolean("config.bus.needsPower", false) || game.hasPower();
	}

	private Prompt startPrompt(Player p, double distanceSquared)
	{
		if(!powered())
			return new Prompt(message("power", "&cThe bus needs power"), distanceSquared, () -> {});
		return new Prompt(message("start", "&aPress {key} to start the bus &7- next stop: {stop}").replace("{stop}", route.stopName(nextStop()))
				+ countdown(), distanceSquared, () -> leave(p));
	}

	/** A prompt with sneak + F working the doors of the doorway the player is by (if they can be worked now). */
	private Prompt withDoors(Prompt prompt, int door)
	{
		if(prompt == null || door < 0 || !canWorkDoors())
			return prompt;
		String hint = doorWant[door] ? message("closeDoors", " &8| &7Sneak + {key}: close the doors") : message("openDoors", " &8| &7Sneak + {key}: open the doors");
		return new Prompt(prompt.text() + hint, prompt.distanceSquared(), prompt.action(), () -> setDoor(door, !doorWant[door]));
	}

	/**
	 * What F does for a player by the bus: on it (seated, or standing in it with the mod) while it waits, start it; at a
	 * door, get on (a seat, without the mod; with it they walk in, so it starts the bus); at one of its stops it isn't at,
	 * call it there. Null: nothing here.
	 */
	public Prompt prompt(Player p)
	{
		if(!p.getWorld().equals(world))
			return null;
		int doorway = doorwayBy(p);
		if(aboard(p))
		{
			Prompt repair = siege.repairPrompt(p);
			if(repair != null)
				return withDoors(repair, doorway);
			if(state == State.WAITING)
				return withDoors(startPrompt(p, 0), doorway);
			// riding: where it's going (F does nothing)
			String text = state == State.LEAVING ? message("leaving", "&eThe bus is leaving for {stop}") : message("riding", "&7Next stop: &f{stop}");
			return withDoors(new Prompt(text.replace("{stop}", route.stopName(target)), 0, () -> {}), doorway);
		}
		Location l = p.getLocation();
		double best = Double.MAX_VALUE;
		int near = -1;
		for(int i = 0; i < shape.doors.size(); i++)
		{
			Vector w = world(shape.doors.get(i).exit());
			double dx = w.getX() - l.getX(), dy = w.getY() - l.getY(), dz = w.getZ() - l.getZ();
			if(Math.abs(dy) < 2.5 && dx * dx + dz * dz < best)
			{
				best = dx * dx + dz * dz;
				near = i;
			}
		}
		if(best <= 2.5 * 2.5 && Math.abs(v) < 4)
		{
			if(doorOpen[near] < 0.5)
			{
				// shut: F opens them (while it's stopped)
				if(!canWorkDoors())
					return new Prompt(message("shut", "&7The bus's doors are shut"), best, () -> {});
				final int d = near;
				Runnable open = () -> setDoor(d, true);
				return new Prompt(message("open", "&aPress {key} to open the bus's doors") + countdown(), best, open, open);
			}
			if(!Buses.hasMod(p))
				return withDoors(new Prompt(message("board", "&aPress {key} to get on the bus") + countdown(), best, () -> board(p)), near);
			if(state == State.WAITING)
				return withDoors(startPrompt(p, best), near);
			if(canWorkDoors())
				return withDoors(new Prompt(message("leaving", "&eThe bus is leaving for {stop}").replace("{stop}", route.stopName(target)), best, () -> {}), near);
		}
		for(int i = 0; i < stopPoints.length; i++)
		{
			double dx = stopPoints[i][0] - l.getX(), dy = stopPoints[i][1] - l.getY(), dz = stopPoints[i][2] - l.getZ();
			double d = dx * dx + dz * dz;
			if(d > 16 || Math.abs(dy) > 3 || (state == State.WAITING && at == i))
				continue;
			if(called == i || (state != State.WAITING && target == i))
				return new Prompt(message("coming", "&eThe bus is on its way"), d, () -> {});
			if(!powered())
				return new Prompt(message("power", "&cThe bus needs power"), d, () -> {});
			final int stop = i;
			return new Prompt(message("call", "&aPress {key} to call the bus"), d, () ->
			{
				call(stop, p);
				p.sendActionBar(com.theprogrammingturkey.comz.util.Colors.legacy(message("coming", "&eThe bus is on its way")));
			});
		}
		return null;
	}

	/**
	 * Seated players who left the match, went down, died or got out some other way: off at a door. Players with the mod on
	 * the bus: never kicked for flying (they stand on its floor, which the server can't see) nor hurt by a fall onto it.
	 */
	private void checkRiders()
	{
		for(Map.Entry<UUID, Integer> e : new ArrayList<>(seated.entrySet()))
		{
			Player p = Bukkit.getPlayer(e.getKey());
			ItemDisplay seat = seatEntities.get(e.getValue());
			boolean gone = p == null || !p.isOnline() || p.isDead() || !p.getWorld().equals(world)
					|| seat == null || !seat.isValid() || p.getVehicle() != seat;
			boolean out = !test && p != null && (!game.isPlayerPlaying(p) || game.isPlayerDowned(p));
			if(gone || out)
			{
				if(p == null)
				{
					seated.remove(e.getKey());
					ItemDisplay s2 = seatEntities.remove(e.getValue());
					if(s2 != null)
					{
						Buses.untrack(s2);
						s2.remove();
					}
				}
				else
					unseat(p, p.isOnline() && !p.isDead() && p.getWorld().equals(world));
			}
		}
		for(Player p : world.getPlayers())
		{
			if(isSeated(p) || !Buses.hasMod(p) || !aboard(p))
				continue;
			Buses.notFlying(p);
			p.setFallDistance(0);
		}
	}
}
