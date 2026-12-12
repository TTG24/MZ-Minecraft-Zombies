package com.theprogrammingturkey.comz.game.bus;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Every bus running (one per match whose arena has a route, and admins' test drives), moved every tick; what happens to
 * their riders when they get off or leave; and what the client mod is told about them.
 * <p>
 * The mod (MZ-Movement) is told each bus's root entity and the boxes of its floor, walls, seats, roof and ladder, on the
 * channel tacticalmovement:bus, so it can carry its player along on the bus and let them walk about on it. Wire format:
 * kind (byte); 0, a bus: its root entity's id (int), the number of boxes (short), each box's flags (byte: 1 solid,
 * 2 riding (on the bus while in it), 4 climbable) and its corners in bus space (6 floats: x0 y0 z0 x1 y1 z1); 1, a bus
 * gone: its root entity's id (int). Bus space: blocks from the root entity, turned with its yaw, x to the bus's left,
 * z forwards, y up from the root less z * tan(the root's upward tilt).
 */
public final class Buses implements Listener
{
	public static final String CHANNEL = "tacticalmovement:bus";
	private static final byte SOLID = 1, RIDE = 2, CLIMB = 4;

	private static final List<Bus> RUNNING = new ArrayList<>();
	private static final Set<UUID> ENTITIES = new HashSet<>();
	/** The test drives: an arena's bus outside a match (/z bus test). */
	private static final Map<Game, Bus> TESTS = new HashMap<>();
	private static int task = -1, ticks;

	public static void start(COMZombies plugin)
	{
		plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
		if(task == -1)
			task = COMZombies.scheduleTask(1, 1, Buses::tickAll);
	}

	private static void tickAll()
	{
		ticks++;
		for(Bus bus : new ArrayList<>(RUNNING))
		{
			try
			{
				bus.tick();
			}
			catch(RuntimeException e)
			{
				COMZombies.log.log(Level.SEVERE, "The bus in " + bus.world.getName() + " broke down", e);
				remove(bus);
			}
		}
		if(ticks % 5 == 0)
			testPrompts();
	}

	/** A bus on the route, at its first stop. */
	public static Bus spawn(Game game, World world, BusRoute route, boolean test)
	{
		Bus bus = new Bus(game, world, route, test);
		RUNNING.add(bus);
		return bus;
	}

	public static void remove(Bus bus)
	{
		if(bus == null)
			return;
		RUNNING.remove(bus);
		TESTS.values().remove(bus);
		if(bus.game != null && bus.game.busManager != null)
			bus.game.busManager.forget(bus);
		bus.remove();
	}

	public static void clearAll()
	{
		for(Bus bus : new ArrayList<>(RUNNING))
			remove(bus);
		TESTS.clear();
		ENTITIES.clear();
	}

	static void track(Entity e)
	{
		ENTITIES.add(e.getUniqueId());
	}

	static void untrack(Entity e)
	{
		ENTITIES.remove(e.getUniqueId());
	}

	/** Part of a bus (its model, its root, a seat). */
	public static boolean isBusEntity(Entity e)
	{
		return ENTITIES.contains(e.getUniqueId());
	}

	/** The bus a player sits in, or null. */
	public static Bus seatOf(Player p)
	{
		for(Bus bus : RUNNING)
			if(bus.isSeated(p))
				return bus;
		return null;
	}

	/** The bus a player is on (seated, or standing on it with the mod), or null. */
	public static Bus under(Player p)
	{
		for(Bus bus : RUNNING)
			if(bus.aboard(p))
				return bus;
		return null;
	}

	// ------------------------------------------------------------------------------------------------- test drives

	/** An arena's test drive: on (at its first stop) if it was off, off if on. Returns whether it's on now. */
	public static boolean toggleTest(Game arena, BusRoute route)
	{
		Bus running = TESTS.remove(arena);
		if(running != null)
		{
			remove(running);
			return false;
		}
		Bus bus = spawn(arena, arena.getWorld(), route, true);
		TESTS.put(arena, bus);
		return true;
	}

	public static Bus test(Game arena)
	{
		return TESTS.get(arena);
	}

	/** Players outside a match by a test bus see its prompts too. */
	private static void testPrompts()
	{
		for(Bus bus : TESTS.values())
			for(Player p : bus.world.getPlayers())
			{
				if(GameManager.INSTANCE.isPlayerInGame(p) || p.getLocation().distanceSquared(bus.center()) > 24 * 24)
					continue;
				Bus.Prompt prompt = bus.prompt(p);
				if(prompt != null)
					p.sendActionBar(com.theprogrammingturkey.comz.util.Colors.legacy(prompt.text()));
			}
	}

	/** F outside a match, by a test bus: what its prompt says. */
	public static boolean onKeyOutsideMatch(Player p)
	{
		if(GameManager.INSTANCE.isPlayerInGame(p))
			return false;
		Bus.Prompt best = null;
		for(Bus bus : TESTS.values())
		{
			Bus.Prompt prompt = bus.prompt(p);
			if(prompt != null && (best == null || prompt.distanceSquared() < best.distanceSquared()))
				best = prompt;
		}
		if(best == null)
			return false;
		best.run(p);
		return true;
	}

	// ----------------------------------------------------------------------------------------------- the client mod

	public static boolean hasMod(Player p)
	{
		return com.theprogrammingturkey.comz.util.ModChannels.has(p, CHANNEL);
	}

	/** Tells every player with the mod in the bus's world about it (again: they may have just come). */
	static void announce(Bus bus)
	{
		int id = bus.rootId();
		if(id < 0)
			return;
		BusShape shape = bus.shape;
		List<float[]> boxes = new ArrayList<>();
		List<Byte> flags = new ArrayList<>();
		for(float[] b : shape.solid)
		{
			boxes.add(b);
			flags.add(SOLID);
		}
		for(float[] b : shape.ride)
		{
			boxes.add(b);
			flags.add(RIDE);
		}
		for(float[] b : shape.climb)
		{
			boxes.add(b);
			flags.add(CLIMB);
		}
		// the doors, shut: a wall across each doorway
		for(int i = 0; i < shape.doors.size(); i++)
			if(bus.doorShut(i))
			{
				boxes.add(shape.doors.get(i).shut());
				flags.add(SOLID);
			}
		ByteBuffer buf = ByteBuffer.allocate(1 + 4 + 2 + boxes.size() * 25);
		buf.put((byte) 0).putInt(id).putShort((short) boxes.size());
		for(int i = 0; i < boxes.size(); i++)
		{
			buf.put(flags.get(i));
			for(float f : boxes.get(i))
				buf.putFloat(f);
		}
		byte[] data = buf.array();
		for(Player p : bus.world.getPlayers())
			if(hasMod(p))
				p.sendPluginMessage(COMZombies.getPlugin(), CHANNEL, data);
	}

	static void gone(Bus bus)
	{
		int id = bus.rootId();
		if(id < 0)
			return;
		byte[] data = ByteBuffer.allocate(5).put((byte) 1).putInt(id).array();
		for(Player p : bus.world.getPlayers())
			if(hasMod(p))
				p.sendPluginMessage(COMZombies.getPlugin(), CHANNEL, data);
	}

	private static Method getHandle;
	private static Field connection, aboveGround, noPhysics;
	private static boolean noReflection, noPhysicsBroken;

	/**
	 * Players with the mod on a bus are carried by their own client (the bus is only displays to the server): the server,
	 * checking each move they send against the blocks alone, found them "moving wrongly" whenever the bus carried them past
	 * something and put them back, again and again, until they were out of the bus. So at the end of each tick they are
	 * set to no physics, which the server's move check skips; the next tick the server sets it back as always. (Only for
	 * the moves they send meanwhile: everything else about them is as usual.)
	 */
	@EventHandler
	public void onTickEnd(com.destroystokyo.paper.event.server.ServerTickEndEvent event)
	{
		if(RUNNING.isEmpty() || noPhysicsBroken)
			return;
		for(Bus bus : RUNNING)
			for(Player p : bus.world.getPlayers())
				if(!bus.isSeated(p) && hasMod(p) && bus.recentlyAboard(p))
					noPhysics(p);
	}

	private static void noPhysics(Player p)
	{
		try
		{
			if(getHandle == null)
				getHandle = p.getClass().getMethod("getHandle");
			Object handle = getHandle.invoke(p);
			if(noPhysics == null)
			{
				for(Class<?> c = handle.getClass(); c != null && noPhysics == null; c = c.getSuperclass())
				{
					try
					{
						noPhysics = c.getDeclaredField("noPhysics");
					}
					catch(NoSuchFieldException ignored)
					{
					}
				}
				if(noPhysics == null)
					throw new NoSuchFieldException("noPhysics");
				noPhysics.setAccessible(true);
			}
			noPhysics.setBoolean(handle, true);
		}
		catch(ReflectiveOperationException | RuntimeException e)
		{
			noPhysicsBroken = true;
			COMZombies.log.log(Level.WARNING, "Can't keep the server from putting bus riders with the mod back on this server (" + e + ")", e);
		}
	}

	/**
	 * A player with the mod stands on the bus, whose floor the server doesn't know: it would take them for flying and kick
	 * them after a few seconds. Their count of ticks off the ground is kept at 0 while they're on it.
	 */
	static void notFlying(Player p)
	{
		if(noReflection)
			return;
		try
		{
			if(getHandle == null)
				getHandle = p.getClass().getMethod("getHandle");
			Object handle = getHandle.invoke(p);
			if(connection == null)
				connection = handle.getClass().getField("connection");
			Object conn = connection.get(handle);
			if(aboveGround == null)
			{
				for(Class<?> c = conn.getClass(); c != null && aboveGround == null; c = c.getSuperclass())
				{
					try
					{
						aboveGround = c.getDeclaredField("aboveGroundTickCount");
					}
					catch(NoSuchFieldException ignored)
					{
					}
				}
				if(aboveGround == null)
					throw new NoSuchFieldException("aboveGroundTickCount");
				aboveGround.setAccessible(true);
			}
			aboveGround.setInt(conn, 0);
		}
		catch(ReflectiveOperationException | RuntimeException e)
		{
			noReflection = true;
			COMZombies.log.log(Level.WARNING, "Can't keep bus riders with the mod from being kicked for flying on this server ("
					+ e + "): turn allow-flight on in server.properties if they are", e);
		}
	}

	// ----------------------------------------------------------------------------------------------------- listener

	private static Bus busWithSeat(Entity seat)
	{
		for(Bus bus : RUNNING)
			if(bus.isOurs(seat))
				return bus;
		return null;
	}

	/** Getting out of a seat (sneaking): put down outside the nearest door, once out. */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onDismount(EntityDismountEvent event)
	{
		if(!(event.getEntity() instanceof Player p) || !isBusEntity(event.getDismounted()))
			return;
		Bus bus = busWithSeat(event.getDismounted());
		if(bus == null || bus.removingSeat())
			return;
		COMZombies.scheduleTask(1, () ->
		{
			if(bus.isSeated(p) && p.getVehicle() == null)
				bus.unseat(p, true);
		});
	}

	/**
	 * Fire, lava and magma blocks never hurt a player on a bus (a match's or a test drive's), nor set them alight. (Checked
	 * first, before the match's own damage handling, which never sees players outside a match.)
	 */
	@EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
	public void onHazard(org.bukkit.event.entity.EntityDamageEvent event)
	{
		if(!(event.getEntity() instanceof Player p) || RUNNING.isEmpty())
			return;
		org.bukkit.damage.DamageType type = event.getDamageSource().getDamageType();
		boolean hazard = org.bukkit.damage.DamageType.LAVA.equals(type) || org.bukkit.damage.DamageType.HOT_FLOOR.equals(type)
				|| org.bukkit.tag.DamageTypeTags.IS_FIRE.isTagged(type)
				|| event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.FIRE
				|| event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.FIRE_TICK
				|| event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.LAVA
				|| event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.HOT_FLOOR;
		if(!hazard)
			return;
		if(shielded(p))
		{
			event.setCancelled(true);
			p.setFireTicks(0);
			return;
		}
		// hurt by fire or lava right by a bus: where they were (once in a while), to see why it didn't shield them
		for(Bus bus : RUNNING)
			if(bus.world.equals(p.getWorld()) && p.getLocation().distanceSquared(bus.center()) < 10 * 10)
			{
				Long last = HAZARD_LOGGED.get(p.getUniqueId());
				long now = System.currentTimeMillis();
				if(last == null || now - last > 5000)
				{
					HAZARD_LOGGED.put(p.getUniqueId(), now);
					COMZombies.log.info("[Bus] " + p.getName() + " took " + type.getKey() + " damage by the bus, not shielded: at "
							+ bus.localOf(p) + " in bus space");
				}
			}
	}

	@EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
	public void onCombust(org.bukkit.event.entity.EntityCombustEvent event)
	{
		if(event.getEntity() instanceof Player p && !RUNNING.isEmpty() && shielded(p))
			event.setCancelled(true);
	}

	private static final Map<UUID, Long> HAZARD_LOGGED = new HashMap<>();

	/** Whether a bus stands on this spot (a mob's feet), for the zombies' route planner: they walk round it. */
	public static boolean blocksSpot(World world, double x, double floor, double z)
	{
		for(Bus bus : RUNNING)
			if(bus.world.equals(world) && bus.blocksSpot(x, floor, z))
				return true;
		return false;
	}

	/** Whether a bus near `from` stands in the way to `to`. */
	public static boolean inWay(Location from, Location to)
	{
		for(Bus bus : RUNNING)
			if(bus.near(from, 9) && bus.between(from, to))
				return true;
		return false;
	}

	/**
	 * A way round the bus near `from` for a mob stuck getting to `to`: only when that bus is in the way (null: no bus near,
	 * or none between them; a mob held up beside a bus for some other reason isn't sent round it).
	 */
	public static Location cornerToward(Location from, Location to)
	{
		for(Bus bus : RUNNING)
			if(bus.near(from, 9) && bus.between(from, to))
				return bus.cornerToward(from, to);
		return null;
	}

	/** Whether a player is in (or on) a bus, where fire and lava can't reach them. */
	public static boolean shielded(Player p)
	{
		for(Bus bus : RUNNING)
			if(bus.shields(p))
				return true;
		return false;
	}

	@EventHandler
	public void onQuit(PlayerQuitEvent event)
	{
		Bus bus = seatOf(event.getPlayer());
		if(bus != null)
			bus.unseat(event.getPlayer(), false);
	}

	@EventHandler
	public void onWorld(PlayerChangedWorldEvent event)
	{
		Bus bus = seatOf(event.getPlayer());
		if(bus != null)
			bus.unseat(event.getPlayer(), false);
		// with the mod: tell them about any bus in the world they came to
		if(hasMod(event.getPlayer()))
			for(Bus b : RUNNING)
				if(b.world.equals(event.getPlayer().getWorld()))
					COMZombies.scheduleTask(5, () -> announce(b));
	}

	public static List<Bus> running()
	{
		return RUNNING;
	}

	static Player player(UUID id)
	{
		return Bukkit.getPlayer(id);
	}
}
