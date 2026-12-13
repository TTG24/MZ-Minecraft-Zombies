package com.theprogrammingturkey.comz.game.features;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.BarrierFences;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.listeners.ResourcePackListener;
import com.theprogrammingturkey.comz.util.BlockUtils;

/**
 * The Carpenter's repairs: every damaged barrier and every window of the bus that isn't whole, shuffled, and repaired a
 * second apart (the first one right away). One job runs per game; picking the power-up up again while it goes adds what is
 * damaged now to its queue instead of starting it over, and the match ending (or the game retiring) stops it at once.
 *
 * A barrier's boards go back on out on the zombies' side: with a fence over it, BarrierFences raises its boards one by one
 * (see {@link com.theprogrammingturkey.comz.game.BarrierFences#carpenter}); otherwise its missing blocks become
 * BlockDisplays waiting below their spots, out on the zombies' side, rising to a hover in front of their spots one after
 * another (a plank every three ticks), held a moment once they have all risen, and then flying into place together,
 * whereupon the barrier is put back whole and the displays are gone. A bus window is boarded up the same way by BusSiege,
 * relative to the bus (which moves). A barrier with nothing missing is repaired at once, with no planks.
 *
 * While the job runs, the pack's repair loop plays for everyone in the match: a pass of it (exactly 4.0 s, so 80 ticks) at
 * the tick the job starts and at every 80 ticks after; once the last repair is done, the pass in progress plays out and
 * {@code mz:carpenter_end} takes over where it leaves off. Nothing damaged: no loop and no end sound.
 */
public final class CarpenterRepair
{
	/** The loop's sound is exactly 4.0 s long, so a pass of it is exactly this many ticks. */
	private static final int LOOP_TICKS = 80;
	private static final String LOOP_SOUND = "mz:carpenter_loop", END_SOUND = "mz:carpenter_end";
	/** One repair a second, and one plank of a barrier every three ticks of its rise. */
	private static final int REPAIR_EVERY = 20, PLANK_EVERY = 3;
	/** Ticks a plank takes to rise, the hold once they have all risen, and the snap in of them all. */
	private static final int RISE_TICKS = 6, HOLD_TICKS = 4, SNAP_TICKS = 5;
	/** Where a plank waits before it rises (this far below its spot, this far out on the zombies' side), where it rises to
	 * (this far in front of it on that side), and how quiet its plank sound is. */
	private static final float BELOW = 1.2f, OUT = 0.9f, FRONT = 0.8f, PLANK_VOLUME = 0.5f;

	private final Game game;
	/** What is left to repair, in the order it will be done. */
	private final List<Target> queue = new ArrayList<>();
	/** The barriers whose planks are rising right now. */
	private final List<Rising> rising = new ArrayList<>();
	/** The barriers whose boards BarrierFences is putting back right now (the job waits for each to be done with it). */
	private final List<Barrier> fencing = new ArrayList<>();
	private boolean running;
	private int task = -1;
	/** The tick the next repair is due, the tick the job's first sound pass started, the tick the last pass played at, and
	 * the tick the end sound is due at (-1: not waiting for one). */
	private int repairAt = -1, loopAt = -1, lastLoop = -1, endAt = -1;

	public CarpenterRepair(Game game)
	{
		this.game = game;
	}

	/** One thing to repair: a barrier, or a window of the bus (its index in BusShape.windows; a barrier's is -1). */
	private record Target(Barrier barrier, int window)
	{
	}

	/** A barrier's planks rising into it: where each waits, where each rises to, and how far the rise has got. */
	private static final class Rising
	{
		final Barrier barrier;
		final List<BlockDisplay> displays = new ArrayList<>();
		final List<Vector3f> wait = new ArrayList<>(), hover = new ArrayList<>();
		int tick;
		boolean done;

		Rising(Barrier barrier)
		{
			this.barrier = barrier;
		}
	}

	/**
	 * The Carpenter is picked up: everything damaged now joins the repairs, shuffled; a job already going is left going with
	 * them added to its queue. Nothing damaged: nothing happens.
	 */
	public void collect()
	{
		List<Target> added = new ArrayList<>();
		for(Barrier b : game.barrierManager.getBarriers())
			if(b.getStage() > -1 && !queued(b, -1))
				added.add(new Target(b, -1));
		for(int w : game.busManager.damagedWindows())
			if(!queued(null, w))
				added.add(new Target(null, w));
		if(added.isEmpty())
			return;
		Collections.shuffle(added);
		queue.addAll(added);
		if(task == -1)
			begin();
		else
		{
			// it is already going: these join it, its sound carries on, and a pending end sound is called off
			running = true;
			endAt = -1;
		}
	}

	/** Whether this barrier or window is already waiting in the queue, or (for a barrier) being repaired now. */
	private boolean queued(Barrier barrier, int window)
	{
		for(Target t : queue)
			if(t.window() == window && t.barrier() == barrier)
				return true;
		for(Rising r : rising)
			if(barrier != null && r.barrier == barrier)
				return true;
		return barrier != null && fencing.contains(barrier);
	}

	/** The job starting: its first repair right away, and the loop's first pass from this tick. */
	private void begin()
	{
		int tick = Bukkit.getCurrentTick();
		running = true;
		repairAt = tick;
		loopAt = lastLoop = tick;
		play(LOOP_SOUND);
		task = COMZombies.scheduleTask(0, 1, this::step);
	}

	/** Each tick: the sound, then a repair a second, then the planks rising. */
	private void step()
	{
		int tick = Bukkit.getCurrentTick();
		if(endAt >= 0)
		{
			// the last pass of the loop is playing out; at its end the end sound takes over where it leaves off
			if(tick >= endAt)
			{
				play(END_SOUND);
				cancel();
			}
			return;
		}
		if(!running)
			return;
		if(tick > lastLoop && (tick - loopAt) % LOOP_TICKS == 0)
		{
			play(LOOP_SOUND);
			lastLoop = tick;
		}
		if(!queue.isEmpty() && tick >= repairAt)
		{
			repairAt = tick + REPAIR_EVERY;
			repairNext();
		}
		for(Iterator<Rising> it = rising.iterator(); it.hasNext(); )
		{
			Rising r = it.next();
			pose(r);
			r.tick++;
			if(r.done)
				it.remove();
		}
		for(Iterator<Barrier> it = fencing.iterator(); it.hasNext(); )
			if(!BarrierFences.animating(it.next()))
				it.remove(); // its boards are back on; BarrierFences has put it whole
		if(queue.isEmpty() && rising.isEmpty() && fencing.isEmpty())
			done();
	}

	/** Everything is repaired: the pass of the loop in progress plays out, then the end sound takes over where it ends. */
	private void done()
	{
		running = false;
		if(lastLoop < 0)
		{
			cancel();
			return;
		}
		endAt = lastLoop + LOOP_TICKS;
	}

	/** The next thing in the queue gets its repair: the bus boards a window up, or a barrier's planks start rising. */
	private void repairNext()
	{
		while(!queue.isEmpty())
		{
			Target t = queue.remove(0);
			if(t.window() >= 0)
			{
				// the bus boards it up relative to itself (it moves); 0 ticks: it is whole now, or going already
				if(game.busManager.carpenterRepair(t.window()) > 0)
					return;
				continue;
			}
			Barrier b = t.barrier();
			if(b.getStage() <= -1)
				continue; // repaired in the meantime
			if(!loaded(b))
			{
				cancel(); // the arena is going away: nothing left to animate
				return;
			}
			startRising(b);
			return;
		}
	}

	/** Whether the barrier's blocks can be seen and animated (their chunks loaded). */
	private static boolean loaded(Barrier b)
	{
		for(Block block : b.getBlocks())
		{
			World w = block.getWorld();
			if(w == null || !w.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4))
				return false;
		}
		return true;
	}

	/** A barrier's planks starting: with a fence over it, BarrierFences raises its boards; otherwise its missing blocks
	 * become planks waiting below their spots, out on the zombies' side. */
	private void startRising(Barrier barrier)
	{
		if(BarrierFences.carpenter(barrier) > 0)
		{
			fencing.add(barrier); // BarrierFences puts it back whole when its boards have risen
			return;
		}
		Rising r = new Rising(barrier);
		BlockFace side = barrier.getZombieSide();
		// out on the zombies' side: the way the zombies come from (no side known: straight down from its spot)
		Vector3f out = new Vector3f();
		if(side != null)
		{
			Vector d = side.getDirection();
			out.set((float) d.getX(), (float) d.getY(), (float) d.getZ());
		}
		for(Block b : barrier.getBlocks())
		{
			if(!b.getType().isAir())
				continue;
			BlockData data = dataOf(barrier, b);
			if(data == null)
				continue;
			Location spot = b.getLocation();
			Vector3f wait = new Vector3f(out).mul(OUT);
			wait.y -= BELOW;
			r.wait.add(wait);
			r.hover.add(new Vector3f(out).mul(FRONT));
			r.displays.add(spot.getWorld().spawn(spot, BlockDisplay.class, e ->
			{
				e.setPersistent(false);
				e.setBlock(data);
				e.setInterpolationDelay(0);
				e.setInterpolationDuration(0);
				e.setTransformation(transformation(wait, 0)); // hidden until its turn: it grows in as it rises
			}));
		}
		rising.add(r);
	}

	/** The block a barrier's missing block was built as (null if it can't be told). */
	private static BlockData dataOf(Barrier b, Block block)
	{
		BlockData data = BlockUtils.parseData(b.getBlockData(block), b.getMaterial(block));
		if(data == null)
		{
			Material mat = b.getMaterial(block);
			data = mat == null ? null : mat.createBlockData();
		}
		return data;
	}

	/**
	 * One tick of a barrier's planks: each rises when its turn comes, they are held a moment once they have all risen, and
	 * then fly into their spots together; the barrier is whole again and the planks are gone. With no planks at all (a barrier
	 * with only cracks), the whole of it happens at once.
	 */
	private void pose(Rising r)
	{
		int n = r.displays.size();
		int total = n == 0 ? 0 : 1 + (n - 1) * PLANK_EVERY + RISE_TICKS + HOLD_TICKS + SNAP_TICKS;
		int snapAt = total - SNAP_TICKS;
		int e = r.tick;
		for(int j = 0; j < n; j++)
		{
			int start = 1 + j * PLANK_EVERY; // a tick after the spawn, so the client interpolates the first rise too
			if(e == start)
				move(r.displays.get(j), r.hover.get(j), RISE_TICKS);
			if(e == start + RISE_TICKS)
				playPlank(r, j);
		}
		if(e == snapAt)
			for(int j = 0; j < n; j++)
				move(r.displays.get(j), new Vector3f(), SNAP_TICKS);
		if(e >= total)
		{
			r.barrier.repairFull();
			for(BlockDisplay d : r.displays)
				if(d.isValid())
					d.remove();
			r.done = true;
		}
	}

	/** A plank's sound as it settles in front of its spot: the barrier's own, only quieter. */
	private void playPlank(Rising r, int j)
	{
		BlockDisplay d = r.displays.get(j);
		if(!d.isValid())
			return;
		Location at = d.getLocation().add(0.5, 0.5, 0.5);
		d.getWorld().playSound(at, Barrier.PLANK_SOUND, SoundCategory.BLOCKS, PLANK_VOLUME, 1f);
	}

	/** A plank flying to where it is (the display's own interpolation does the moving, over this many ticks). */
	private static void move(BlockDisplay d, Vector3f at, int ticks)
	{
		if(!d.isValid())
			return;
		d.setInterpolationDelay(0);
		d.setInterpolationDuration(ticks);
		d.setTransformation(transformation(at, 1));
	}

	private static Transformation transformation(Vector3f offset, float scale)
	{
		return new Transformation(new Vector3f(offset), new Quaternionf(), new Vector3f(scale, scale, scale), new Quaternionf());
	}

	/** The loop's, or the end's, sound to every player in the match, at where they are (so everyone hears it the same). */
	private void play(String sound)
	{
		for(Player pl : game.getPlayersInGame())
			if(pl.isOnline() && ResourcePackListener.hasPack(pl))
				pl.playSound(pl, sound, SoundCategory.PLAYERS, 1f, 1f);
	}

	/**
	 * The match is over, or the game retired: the repairs stop at once, the barriers being animated go back whole, the bus's
	 * windows are whole, and nothing is left drawn or sounding.
	 */
	public void stop()
	{
		for(Rising r : rising)
			r.barrier.repairFull();
		for(Barrier b : fencing)
			BarrierFences.stopCarpenter(b); // its boards go back on, whole and posed
		game.busManager.carpenterStop();
		cancel();
	}

	/** The job is over: no task, no sound left, nothing queued, rising or being fenced. */
	private void cancel()
	{
		if(task != -1)
		{
			Bukkit.getScheduler().cancelTask(task);
			task = -1;
		}
		running = false;
		queue.clear();
		for(Rising r : rising)
			for(BlockDisplay d : r.displays)
				if(d.isValid())
					d.remove();
		rising.clear();
		fencing.clear();
		repairAt = loopAt = lastLoop = endAt = -1;
	}
}