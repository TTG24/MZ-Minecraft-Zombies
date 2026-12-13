package com.theprogrammingturkey.comz.util;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.features.Barrier;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The dull, roaming drone heard at a barrier while it is being repaired (mz:repair_loop_* in the server resource pack;
 * players without it hear nothing). It fades in when a repair starts and out when the last player stops.
 * <p>
 * Minecraft cannot change the volume of a playing sound, so the loop is cut into half-second segments played back to back
 * (resourcepack/make_repair_loop.py makes them): repair_loop_in fades in over the first two, then repair_loop_seg_k, and
 * on stopping repair_loop_out_k (the loop from segment k on, fading away) is played in place of the next segment. One
 * loop per barrier, however many players repair it.
 * <p>
 * What is not a barrier can play it too (bus windows being boarded up, BusSiege): those come from a source that says where
 * each one is every tick, so the hum follows it as it moves.
 */
public final class RepairLoop
{
	/** Ticks per segment, segments in the loop, and segments the fade-in covers: must match make_repair_loop.py. */
	private static final int SEGMENT_TICKS = 10;
	private static final int SEGMENTS = 8;
	private static final int IN_SEGMENTS = 2;

	private static final class Playing
	{
		/** Where the loop plays now: the middle of the barrier, or the spot of a bus window, which moves with its bus. */
		Location at;
		/** Whether its spot is asked for again every tick (a bus window on a bus that moves). */
		final boolean moving;
		int segment;
		long nextTick;

		Playing(Location at, boolean moving)
		{
			this.at = at;
			this.moving = moving;
		}
	}

	/** By key: the barrier itself, or whatever key an extra source gives it (a bus window, one per bus). */
	private static final Map<Object, Playing> PLAYING = new HashMap<>();
	/** The other things playing this loop, each saying which ones there are right now and where each is; the ones a source
	 * stops naming fade out of their own accord. */
	private static final List<Supplier<Map<Object, Location>>> extras = new ArrayList<>();
	private static int taskId = -1;
	private static Supplier<Set<Barrier>> source;

	private RepairLoop()
	{
	}

	/** Starts following the barriers being repaired (called once on enable); the task only runs while a loop plays. */
	public static void watch(Supplier<Set<Barrier>> repairing)
	{
		source = repairing;
	}

	/**
	 * Another source of loops: what is being boarded up or repaired right now, and where each one is *now*, by key (a key
	 * unique to the thing, whatever the source: a bus window, say, so several buses can play at once). A moving one's spot is
	 * asked for again before every segment, so the hum follows it; once the source stops naming the key, the loop fades out.
	 */
	public static void watchExtra(Supplier<Map<Object, Location>> extra)
	{
		if(extra != null && !extras.contains(extra))
			extras.add(extra);
	}

	/** Forgets a source (the bus it came from is gone): its loops fade out where they last played. */
	public static void unwatchExtra(Supplier<Map<Object, Location>> extra)
	{
		extras.remove(extra);
	}

	/** A repair may have started: makes sure the loop task is running (it stops itself once nothing plays). */
	public static void wake()
	{
		if(taskId == -1 && volume() > 0)
			taskId = COMZombies.scheduleTask(1, 1, RepairLoop::tick);
	}

	/** Stops every loop at once, without fading (plugin disable). */
	public static void stopAll()
	{
		PLAYING.clear();
		if(taskId != -1)
		{
			Bukkit.getScheduler().cancelTask(taskId);
			taskId = -1;
		}
	}

	private static float volume()
	{
		return (float) COMZombies.getPlugin().getConfig().getDouble("config.gameSettings.barrierSounds.repairLoopVolume", 0.8);
	}

	private static void tick()
	{
		Set<Barrier> repairing = source == null ? Set.of() : source.get();
		Map<Object, Location> moving = extraSources();
		long now = Bukkit.getCurrentTick();
		float volume = volume();
		for(Barrier barrier : repairing)
			if(volume > 0 && !PLAYING.containsKey(barrier))
			{
				Location at = centre(barrier);
				if(at == null)
					continue;
				start(barrier, at, false, now, volume);
			}
		for(Map.Entry<Object, Location> extra : moving.entrySet())
			if(volume > 0 && !PLAYING.containsKey(extra.getKey()))
				start(extra.getKey(), extra.getValue(), true, now, volume);
		Iterator<Map.Entry<Object, Playing>> it = PLAYING.entrySet().iterator();
		while(it.hasNext())
		{
			Map.Entry<Object, Playing> entry = it.next();
			Playing p = entry.getValue();
			World world = p.at.getWorld();
			if(world == null || Bukkit.getWorld(world.getUID()) == null)
			{
				it.remove(); // the arena copy is gone
				continue;
			}
			// the bus has moved: the next segment comes from where its window is now
			if(p.moving)
			{
				Location at = moving.get(entry.getKey());
				if(at != null)
					p.at = at;
			}
			if(now < p.nextTick)
				continue;
			boolean on = p.moving ? moving.containsKey(entry.getKey()) : repairing.contains(entry.getKey());
			if(volume <= 0 || !on)
			{
				// Stopped: the segment playing now runs out while this fades the loop away from the same point
				if(volume > 0)
					play(p, "mz:repair_loop_out_" + p.segment, volume);
				it.remove();
				continue;
			}
			play(p, "mz:repair_loop_seg_" + p.segment, volume);
			p.segment = (p.segment + 1) % SEGMENTS;
			p.nextTick += SEGMENT_TICKS;
			if(p.nextTick < now)
				p.nextTick = now + SEGMENT_TICKS; // the server stalled: carry on from here rather than catch up
		}
		if(PLAYING.isEmpty() && repairing.isEmpty() && moving.isEmpty() && taskId != -1)
		{
			Bukkit.getScheduler().cancelTask(taskId);
			taskId = -1;
		}
	}

	/** What the extra sources are playing right now, by key (several sources may name the same key: the last one wins). */
	private static Map<Object, Location> extraSources()
	{
		if(extras.isEmpty())
			return Map.of();
		Map<Object, Location> out = new HashMap<>();
		for(Supplier<Map<Object, Location>> extra : extras)
		{
			Map<Object, Location> what = extra.get();
			if(what == null)
				continue;
			for(Map.Entry<Object, Location> e : what.entrySet())
				if(e.getValue() != null)
					out.put(e.getKey(), e.getValue());
		}
		return out;
	}

	/** The loop starts at `at`, and carries on from there (the first two segments are the fade in). */
	private static void start(Object key, Location at, boolean moving, long now, float volume)
	{
		Playing p = new Playing(at, moving);
		play(p, "mz:repair_loop_in", volume);
		p.segment = IN_SEGMENTS;
		p.nextTick = now + (long) IN_SEGMENTS * SEGMENT_TICKS;
		PLAYING.put(key, p);
	}

	private static void play(Playing p, String sound, float volume)
	{
		p.at.getWorld().playSound(p.at, sound, volume, 1f);
	}

	/** The middle of the barrier's blocks, so every segment comes from the same spot. */
	private static Location centre(Barrier barrier)
	{
		List<Block> blocks = barrier.getBlocks();
		if(blocks.isEmpty() || blocks.get(0).getWorld() == null)
			return null;
		double x = 0, y = 0, z = 0;
		for(Block b : blocks)
		{
			x += b.getX() + 0.5;
			y += b.getY() + 0.5;
			z += b.getZ() + 0.5;
		}
		int n = blocks.size();
		return new Location(blocks.get(0).getWorld(), x / n, y / n, z / n);
	}
}
