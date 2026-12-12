package com.theprogrammingturkey.comz.util;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import com.theprogrammingturkey.comz.COMZombies;

import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Glowing coloured outlines around blocks that only one player sees, visible through walls.
 */
public final class Highlight
{
	/**
	 * How often everything that draws outlines redraws them (ticks). Each redraw keeps an outline alive; one not redrawn for
	 * {@link #EXPIRE_TICKS} is removed, so a block taken out of a selection loses its outline about as fast.
	 */
	public static final int REDRAW_TICKS = 2;
	private static final int EXPIRE_TICKS = 8;
	private static final int MAX_PER_PLAYER = 1500; // /z showall draws a whole arena
	private static final Map<UUID, Map<String, Entry>> ACTIVE = new HashMap<>();
	private static int cleanupTask = -1;

	public static final Color BARRIER = Color.fromRGB(255, 200, 0);
	/** The door that is being added or edited right now (white), so it stands out from the doors /z showdoors draws. */
	public static final Color DOOR_EDITING = Color.fromRGB(255, 255, 255);
	public static final Color DOOR = Color.fromRGB(0, 200, 255);
	public static final Color LINKED_SPAWN = Color.fromRGB(60, 255, 60);
	public static final Color OTHER_SPAWN = Color.fromRGB(255, 50, 50);
	public static final Color INTACT = Color.fromRGB(60, 255, 60);
	public static final Color DAMAGED = Color.fromRGB(255, 220, 0);
	public static final Color BROKEN = Color.fromRGB(255, 50, 50);

	private Highlight()
	{
	}

	/** Outlines every block of the collection. Blocks in another world than the player's are skipped. */
	public static void blocks(Player player, Collection<Block> blocks, Color color)
	{
		blocks(player, blocks, color, 0);
	}

	public static void blocks(Player player, Collection<Block> blocks, Color color, int layer)
	{
		for(Block block : blocks)
			box(player, block.getLocation(), color, layer);
	}

	/**
	 * Outlines the block cell at the location with a glowing outline that only this player sees (through walls too).
	 * It is a glowing block display, kept alive for a short while: callers just keep calling this every few ticks and the
	 * same entity is reused, and it vanishes by itself shortly after they stop.
	 */
	public static void box(Player player, Location cell, Color color)
	{
		box(player, cell, color, 0);
	}

	/**
	 * Same, on its own layer: outlines of different layers on the same block do not fight over colour. Layer 1 is drawn
	 * slightly larger so both show nested.
	 */
	public static void box(Player player, Location cell, Color color, int layer)
	{
		if(cell.getWorld() == null || !cell.getWorld().equals(player.getWorld()))
			return;
		long now = Bukkit.getCurrentTick();
		Map<String, Entry> mine = ACTIVE.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>());
		String key = cell.getWorld().getName() + ":" + cell.getBlockX() + ":" + cell.getBlockY() + ":" + cell.getBlockZ() + ":" + layer;
		Entry entry = mine.get(key);
		if(entry != null && entry.display.isValid())
		{
			entry.lastSeen = now;
			if(!entry.color.equals(color))
			{
				entry.display.setGlowColorOverride(color);
				entry.color = color;
			}
			return;
		}
		if(mine.size() >= MAX_PER_PLAYER)
			return;
		Location at = new Location(cell.getWorld(), cell.getBlockX(), cell.getBlockY(), cell.getBlockZ());
		final float off = layer == 0 ? 0.01f : layer == 2 ? 0.06f : 0.12f;
		BlockDisplay display = at.getWorld().spawn(at, BlockDisplay.class, d ->
		{
			d.setVisibleByDefault(false);
			d.setPersistent(false);
			d.setBlock(Material.GLASS.createBlockData());
			d.setGlowing(true);
			d.setGlowColorOverride(color);
			d.setBrightness(new BlockDisplay.Brightness(15, 15));
			d.setTransformation(new Transformation(new Vector3f(-off, -off, -off), new AxisAngle4f(), new Vector3f(1 + 2 * off, 1 + 2 * off, 1 + 2 * off), new AxisAngle4f()));
			d.setViewRange(2.0f);
		});
		player.showEntity(COMZombies.getPlugin(), display);
		mine.put(key, new Entry(display, color, now));
		startCleanup();
	}

	/**
	 * A flat glowing tile on the floor of a block cell (at the real floor height {@code floor}), that only this player sees
	 * (through walls too), kept alive like {@link #box}. Marks a place to stand without hiding what is above it.
	 */
	public static void pad(Player player, org.bukkit.World world, int x, double floor, int z, Color color)
	{
		if(world == null || !world.equals(player.getWorld()))
			return;
		long now = Bukkit.getCurrentTick();
		Map<String, Entry> mine = ACTIVE.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>());
		String key = "pad:" + world.getName() + ":" + x + ":" + floor + ":" + z;
		Entry entry = mine.get(key);
		if(entry != null && entry.display.isValid())
		{
			entry.lastSeen = now;
			if(!entry.color.equals(color))
			{
				entry.display.setGlowColorOverride(color);
				entry.color = color;
			}
			return;
		}
		if(mine.size() >= MAX_PER_PLAYER)
			return;
		BlockDisplay display = world.spawn(new Location(world, x, floor, z), BlockDisplay.class, d ->
		{
			d.setVisibleByDefault(false);
			d.setPersistent(false);
			d.setBlock(Material.GLASS.createBlockData());
			d.setGlowing(true);
			d.setGlowColorOverride(color);
			d.setBrightness(new BlockDisplay.Brightness(15, 15));
			d.setTransformation(new Transformation(new Vector3f(0.08f, 0.02f, 0.08f), new AxisAngle4f(), new Vector3f(0.84f, 0.04f, 0.84f), new AxisAngle4f()));
			d.setViewRange(2.0f);
		});
		player.showEntity(COMZombies.getPlugin(), display);
		mine.put(key, new Entry(display, color, now));
		startCleanup();
	}

	/** Where zombies wait at a window (its zombie side), and a window that has no zombie side yet. */
	public static final Color ZOMBIE_SIDE = Color.fromRGB(190, 70, 255);
	public static final Color NO_SIDE = Color.fromRGB(255, 255, 255);

	/**
	 * A thin glowing bar from a to b that only this player sees (through walls too), kept alive like {@link #box}: keep
	 * calling it every few ticks while it should show. The entity sits in the middle so it is visible from either end.
	 */
	public static void line(Player player, Location a, Location b, Color color)
	{
		if(a.getWorld() == null || !a.getWorld().equals(player.getWorld()) || !a.getWorld().equals(b.getWorld()))
			return;
		long now = Bukkit.getCurrentTick();
		Map<String, Entry> mine = ACTIVE.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>());
		String key = "line:" + a.getWorld().getName() + ":" + a.getX() + ":" + a.getY() + ":" + a.getZ() + ">" + b.getX() + ":" + b.getY() + ":" + b.getZ();
		Entry entry = mine.get(key);
		if(entry != null && entry.display.isValid())
		{
			entry.lastSeen = now;
			if(!entry.color.equals(color))
			{
				entry.display.setGlowColorOverride(color);
				entry.color = color;
			}
			return;
		}
		if(mine.size() >= MAX_PER_PLAYER)
			return;
		Vector3f dir = new Vector3f((float) (b.getX() - a.getX()), (float) (b.getY() - a.getY()), (float) (b.getZ() - a.getZ()));
		float length = dir.length();
		if(length < 0.1f)
			return;
		final float width = 0.12f;
		org.joml.Quaternionf rotation = new org.joml.Quaternionf().rotationTo(new Vector3f(0, 0, 1), dir.normalize(new Vector3f()));
		// The block is the unit cube from the origin: centre it on the line, then turn it along the line
		Vector3f translation = rotation.transform(new Vector3f(-width / 2, -width / 2, -length / 2));
		Location middle = a.clone().add(b).multiply(0.5);
		BlockDisplay display = middle.getWorld().spawn(middle, BlockDisplay.class, d ->
		{
			d.setVisibleByDefault(false);
			d.setPersistent(false);
			d.setBlock(Material.WHITE_CONCRETE.createBlockData());
			d.setGlowing(true);
			d.setGlowColorOverride(color);
			d.setBrightness(new BlockDisplay.Brightness(15, 15));
			d.setTransformation(new Transformation(translation, rotation, new Vector3f(width, width, length), new org.joml.Quaternionf()));
			d.setViewRange(8.0f);
		});
		player.showEntity(COMZombies.getPlugin(), display);
		mine.put(key, new Entry(display, color, now));
		startCleanup();
	}

	/**
	 * The outline of a room's part: a box at each corner ({@code corners}), and lines in {@code color} round its floor and
	 * ceiling and up each corner.
	 */
	public static void outline(Player player, org.bukkit.World world, com.theprogrammingturkey.comz.game.Room.Part p, Color color, Color corners)
	{
		double floor = p.minY + 0.05, ceiling = p.maxY + 1;
		int n = p.corners();
		for(int i = 0; i < n; i++)
		{
			int j = (i + 1) % n;
			double x = p.x(i) + 0.5, z = p.z(i) + 0.5, nx = p.x(j) + 0.5, nz = p.z(j) + 0.5;
			box(player, new Location(world, p.x(i), p.minY, p.z(i)), corners, 1);
			line(player, new Location(world, x, floor, z), new Location(world, nx, floor, nz), color);
			line(player, new Location(world, x, ceiling, z), new Location(world, nx, ceiling, nz), color);
			line(player, new Location(world, x, floor, z), new Location(world, x, ceiling, z), color);
		}
	}

	/** Only the lines round a room's part, lying on the floor at height {@code floor}. */
	public static void floorOutline(Player player, org.bukkit.World world, com.theprogrammingturkey.comz.game.Room.Part p, double floor, Color color)
	{
		// (a line is 0.12 thick and centred on its height)
		double y = floor + 0.07;
		int n = p.corners();
		for(int i = 0; i < n; i++)
		{
			int j = (i + 1) % n;
			line(player, new Location(world, p.x(i) + 0.5, y, p.z(i) + 0.5), new Location(world, p.x(j) + 0.5, y, p.z(j) + 0.5), color);
		}
	}

	/**
	 * The height of the floor in a room's part: what most of its columns are stood on, looking from just under the part
	 * upwards. A part is often drawn with its bottom in the floor blocks, or reaching under them. The part's bottom when
	 * no column has anything to stand on.
	 */
	public static double floor(org.bukkit.World world, com.theprogrammingturkey.comz.game.Room.Part p)
	{
		// A few hundred columns are enough to tell, however big the part is
		int step = Math.max(1, (int) Math.sqrt((p.maxX - p.minX + 1.0) * (p.maxZ - p.minZ + 1.0) / 400));
		Map<Double, Integer> heights = new java.util.TreeMap<>();
		for(int x = p.minX; x <= p.maxX; x += step)
			for(int z = p.minZ; z <= p.maxZ; z += step)
			{
				if(!p.contains(x, p.minY, z))
					continue;
				for(int y = p.minY - 1; y < p.maxY; y++)
				{
					Block under = world.getBlockAt(x, y, z);
					if(!under.isPassable() && world.getBlockAt(x, y + 1, z).isPassable())
					{
						// (the top of what is there: lower than a whole block for a slab or a carpet)
						heights.merge(under.getBoundingBox().getMaxY(), 1, Integer::sum);
						break;
					}
				}
			}
		double floor = p.minY;
		int most = 0;
		for(Map.Entry<Double, Integer> e : heights.entrySet())
			if(e.getValue() > most)
			{
				floor = e.getKey();
				most = e.getValue();
			}
		return floor;
	}

	private static void startCleanup()
	{
		if(cleanupTask != -1)
			return;
		cleanupTask = COMZombies.scheduleTask(REDRAW_TICKS, REDRAW_TICKS, () ->
		{
			long now = Bukkit.getCurrentTick();
			for(Iterator<Map.Entry<UUID, Map<String, Entry>>> players = ACTIVE.entrySet().iterator(); players.hasNext(); )
			{
				Map<String, Entry> mine = players.next().getValue();
				mine.values().removeIf(e ->
				{
					if(now - e.lastSeen <= EXPIRE_TICKS && e.display.isValid())
						return false;
					e.display.remove();
					return true;
				});
				if(mine.isEmpty())
					players.remove();
			}
			if(ACTIVE.isEmpty())
			{
				Bukkit.getScheduler().cancelTask(cleanupTask);
				cleanupTask = -1;
			}
		});
	}

	/** Removes every outline this player sees right now (anything still being drawn comes back on its next redraw). */
	public static void clear(Player player)
	{
		Map<String, Entry> mine = ACTIVE.remove(player.getUniqueId());
		if(mine != null)
			for(Entry e : mine.values())
				e.display.remove();
	}

	/** Removes every outline at once (plugin disable). */
	public static void clearAll()
	{
		for(Map<String, Entry> mine : ACTIVE.values())
			for(Entry e : mine.values())
				e.display.remove();
		ACTIVE.clear();
		if(cleanupTask != -1)
			Bukkit.getScheduler().cancelTask(cleanupTask);
		cleanupTask = -1;
	}

	private static final class Entry
	{
		final BlockDisplay display;
		Color color;
		long lastSeen;

		Entry(BlockDisplay display, Color color, long lastSeen)
		{
			this.display = display;
			this.color = color;
			this.lastSeen = lastSeen;
		}
	}

	/** Whether this match object is no longer the live one (a reload replaced the games): an outline of it stops drawing. */
	public static boolean stale(com.theprogrammingturkey.comz.game.Game game)
	{
		return game == null || !com.theprogrammingturkey.comz.game.GameManager.INSTANCE.getGames().contains(game);
	}

	/** Which run of each outline loop (per player) is the live one: a loop's next pass only goes ahead if it still is. */
	private static final java.util.Map<String, Integer> EPOCH = new java.util.HashMap<>();

	/** An outline loop is being started for this player: any earlier run of it (one still waiting for its next pass) ends. */
	public static void restart(org.bukkit.entity.Player player, String loop)
	{
		EPOCH.merge(player.getUniqueId() + loop, 1, Integer::sum);
	}

	/** The loop's next pass, a moment on: skipped if the loop was started over meanwhile (it was turned off and on again). */
	public static void redraw(org.bukkit.entity.Player player, String loop, Runnable next)
	{
		String key = player.getUniqueId() + loop;
		int epoch = EPOCH.getOrDefault(key, 0);
		com.theprogrammingturkey.comz.COMZombies.scheduleTask(REDRAW_TICKS, () ->
		{
			if(EPOCH.getOrDefault(key, 0) == epoch)
				next.run();
		});
	}
}
