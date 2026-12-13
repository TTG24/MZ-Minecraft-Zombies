package com.theprogrammingturkey.comz.game;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.features.Barrier;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Orientable;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.util.Transformation;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * The arena's barriers in a match: the fence (or bars) in the window's bottom block stays as it is, and the gap over it
 * is boarded up on the zombies' side with boards of the fence's own wood, laid out at random for each barrier every
 * match (see {@link #layout}). As zombies break the barrier a board comes off with each hit, the first one too (the last
 * one nailed on first), falling to the floor on their side; repaired, they go back.
 * <p>
 * Broken through, the fence stays (see {@link #keepsFence}): the zombies climb in over it, or a sprinter dives over it
 * ({@link BarrierClimbs}). The boards are block displays of plain blocks, so every player sees them the same, with or
 * without the client mod or the resource pack. Displays that are gone (their chunk was unloaded: they aren't saved) are
 * put back once it is loaded again.
 */
public final class BarrierFences
{
	/** One board for each hit a barrier takes to break (its stage goes -1, intact, to 5, broken through: six). */
	private static final int BOARDS = 6, FALL_TICKS = 10;
	private static final float BOARD_T = 0.07f;
	/** The Carpenter putting the boards back ({@link #carpenter}): one board every this many ticks, each rising over this many
	 * to a hover in front of its pose, the lot held this many ticks once they have all risen, then snapping in together over
	 * this many. */
	private static final int CARP_EVERY = 3, CARP_RISE = 6, CARP_HOLD = 4, CARP_SNAP = 5;
	/** Where a board waits before it rises (this far out on the zombies' side of its pose, this far below it), and where it
	 * hovers (this far out in front of its pose, turned this slight a tilt); +z in the barricade's frame is out to the zombies. */
	private static final float CARP_OUT = 0.9f, CARP_BELOW = 1.2f, CARP_FRONT = 0.8f, CARP_TILT = 0.1f;

	private static final class Fence
	{
		final World world;
		/** Where the displays stand: inside the barrier's fence block, so they are lit like it. */
		final Location at;
		/** From the barricade's frame (x along the opening, y up from its floor, z out to the zombies' side) to the world's. */
		final Quaternionf face;
		final BlockData wood;
		/** Each board's pose in the frame, and its display. */
		final List<Matrix4f> poses = new ArrayList<>();
		final List<BlockDisplay> displays = new ArrayList<>();
		/** Which board comes off first, second, ... */
		final int[] order = new int[BOARDS];
		final int[] falling = new int[BOARDS];
		int shown = BOARDS;
		/** The Carpenter putting the boards back: the boards that are off, in the order they go back on, and the tick the
		 * animation started (Bukkit's tick); -1 carpenterStart: not animating. */
		int[] carpenter = new int[0];
		int carpenterStart = -1;
		/** The last Carpenter keyframe sent: 0 the waiting poses, 1..n board j-1's rise, n+1 the snap; -1: not animating. */
		int carpenterKey = -1;

		Fence(World world, Location at, Quaternionf face, BlockData wood)
		{
			this.world = world;
			this.at = at;
			this.face = face;
			this.wood = wood;
		}
	}

	private static final Map<Barrier, Fence> FENCES = new HashMap<>();
	/** Barriers that get none (no fence or bars in them), so they aren't looked at again each tick. */
	private static final Set<Barrier> NONE = new HashSet<>();

	private BarrierFences()
	{
	}

	public static void start()
	{
		COMZombies.scheduleTask(1, 1, BarrierFences::tick);
	}

	public static void clearAll()
	{
		for(Fence f : FENCES.values())
			remove(f);
		FENCES.clear();
		NONE.clear();
	}

	private static boolean on()
	{
		return COMZombies.getPlugin().getConfig().getBoolean("config.gameSettings.barrierFences", true);
	}

	/**
	 * Does this barrier keep its fence when broken through (zombies climb in over it, {@link BarrierClimbs}), rather than
	 * its blocks going? With barrierFences on, for a barrier with a fence, wall, bars or pane in it and its zombies' side
	 * known (which way in is over it).
	 */
	public static boolean keepsFence(Barrier b)
	{
		return on() && b.getZombieSide() != null && railOf(b) != null;
	}

	/**
	 * The Carpenter starts putting a barrier's boards back ({@link com.theprogrammingturkey.comz.game.features.CarpenterRepair}):
	 * each one that is off appears out on the zombies' side, below its pose, rises to a hover in front of it when its turn
	 * comes (one every {@value #CARP_EVERY} ticks), and once they have all risen they snap into their poses together, whereupon
	 * the barrier is put back whole. How many ticks it takes; 0: no fence, one going already, or no boards off.
	 */
	public static int carpenter(Barrier b)
	{
		Fence f = FENCES.get(b);
		if(f == null || f.carpenterStart >= 0)
			return 0;
		int off = BOARDS - f.shown;
		if(off <= 0)
			return 0;
		f.carpenter = new int[off];
		for(int i = 0; i < off; i++)
			f.carpenter[i] = f.order[BOARDS - 1 - f.shown - i]; // the order they go back on
		f.carpenterStart = Bukkit.getCurrentTick();
		f.carpenterKey = 0;
		send(f, 0); // the waiting poses set at once, a tick before the first board rises
		return carpenterTotal(f);
	}

	/** Whether the Carpenter is putting this barrier's boards back right now. */
	public static boolean animating(Barrier b)
	{
		Fence f = FENCES.get(b);
		return f != null && f.carpenterStart >= 0;
	}

	/** The match is over, or the game retired: a barrier's boards going up stop, the barrier is left whole and posed. */
	public static void stopCarpenter(Barrier b)
	{
		Fence f = FENCES.get(b);
		if(f != null && f.carpenterStart >= 0)
			finish(b, f);
	}

	/** How many ticks a fence's Carpenter animation takes (its last board snapping in). */
	private static int carpenterTotal(Fence f)
	{
		// the +1: a board's rise starts a tick after the waiting poses, so the client has them in hand
		return 1 + (f.carpenter.length - 1) * CARP_EVERY + CARP_RISE + CARP_HOLD + CARP_SNAP;
	}

	/** The boards are all on: the barrier is whole again, and every board posed where it belongs. */
	private static void finish(Barrier b, Fence f)
	{
		f.carpenter = new int[0];
		f.carpenterStart = -1;
		f.carpenterKey = -1;
		b.repairFull();
		f.shown = BOARDS;
		for(int k = 0; k < BOARDS; k++)
		{
			f.falling[k] = 0;
			pose(f, k, false);
		}
	}

	private static void tick()
	{
		Set<Barrier> live = new HashSet<>();
		if(on())
			for(Game game : GameManager.INSTANCE.getGames())
			{
				if(game.getStatus() != Game.GameStatus.INGAME)
					continue;
				for(Barrier b : game.barrierManager.getBarriers())
				{
					live.add(b);
					if(NONE.contains(b))
						continue;
					Fence f = FENCES.get(b);
					if(f == null)
					{
						if(b.getBlocks().isEmpty() || railOf(b) == null)
						{
							NONE.add(b);
							continue;
						}
						f = make(b);
						FENCES.put(b, f);
					}
					if(!f.world.isChunkLoaded(f.at.getBlockX() >> 4, f.at.getBlockZ() >> 4))
						continue;
					if(f.displays.isEmpty() || f.displays.stream().anyMatch(d -> !d.isValid()))
					{
						if(f.carpenterStart >= 0)
							finish(b, f); // the keyframes went with the displays: the barrier is left whole instead
						else
							spawnAll(f);
					}
					update(b, f);
				}
			}
		NONE.retainAll(live);
		for(Iterator<Map.Entry<Barrier, Fence>> it = FENCES.entrySet().iterator(); it.hasNext(); )
		{
			Map.Entry<Barrier, Fence> e = it.next();
			if(!live.contains(e.getKey()))
			{
				remove(e.getValue());
				it.remove();
			}
		}
	}

	/** How many boards a barrier at this stage shows: all until it is hit, one off with each hit (the first too), none broken through. */
	private static int boardsFor(int stage)
	{
		return stage < 0 ? BOARDS : Math.max(0, Math.min(BOARDS, BOARDS - 1 - stage));
	}

	private static boolean rail(Material m)
	{
		String n = m.name();
		return n.endsWith("_FENCE") || n.endsWith("_WALL") || n.endsWith("_PANE") || n.equals("IRON_BARS");
	}

	/** The fence (or wall, bars, pane) its blocks are made of (the commonest), or null: none of them is. */
	/** A barrier's rail, worked out once (its blocks are fixed in a match; it is worked out again if their number changes). */
	private record RailCache(int blocks, Material rail)
	{
	}

	private static final Map<Barrier, RailCache> RAILS = new java.util.WeakHashMap<>();

	private static Material railOf(Barrier b)
	{
		int n = b.getBlocks().size();
		RailCache cached = RAILS.get(b);
		if(cached == null || cached.blocks() != n)
		{
			cached = new RailCache(n, findRail(b));
			RAILS.put(b, cached);
		}
		return cached.rail();
	}

	private static Material findRail(Barrier b)
	{
		Map<Material, Integer> count = new HashMap<>();
		for(Block k : b.getBlocks())
		{
			Material m = b.getMaterial(k);
			if(m != null && rail(m))
				count.merge(m, 1, Integer::sum);
		}
		Material best = null;
		for(Map.Entry<Material, Integer> e : count.entrySet())
			if(best == null || e.getValue() > count.get(best))
				best = e.getKey();
		return best;
	}

	private static Material first(String... names)
	{
		for(String n : names)
		{
			Material m = Material.matchMaterial(n);
			if(m != null && m.isBlock())
				return m;
		}
		return null;
	}

	/** The boards' wood: the fence's own (DARK_OAK_FENCE: stripped dark oak), spruce for bars and the like. */
	private static BlockData woodOf(Material rail)
	{
		String n = rail.name();
		Material board = null;
		if(n.endsWith("_FENCE"))
		{
			String w = n.substring(0, n.length() - "_FENCE".length());
			board = first("STRIPPED_" + w + "_LOG", "STRIPPED_" + w + "_STEM", w + "_PLANKS");
		}
		if(board == null)
			board = Material.STRIPPED_SPRUCE_LOG;
		BlockData d = board.createBlockData();
		if(d instanceof Orientable o && o.getAxes().contains(org.bukkit.Axis.X))
			o.setAxis(org.bukkit.Axis.X);
		return d;
	}

	/** The boards laid out over a barrier's gap. */
	private static Fence make(Barrier b)
	{
		List<Block> blocks = b.getBlocks();
		int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
		for(Block k : blocks)
		{
			x0 = Math.min(x0, k.getX());
			y0 = Math.min(y0, k.getY());
			z0 = Math.min(z0, k.getZ());
			x1 = Math.max(x1, k.getX() + 1);
			z1 = Math.max(z1, k.getZ() + 1);
		}
		BlockFace side = b.getZombieSide();
		// across the opening: along x when it faces north or south (or is wider along x), else along z
		boolean alongX = side == BlockFace.NORTH || side == BlockFace.SOUTH || (side != BlockFace.EAST && side != BlockFace.WEST && x1 - x0 >= z1 - z0);
		Quaternionf face;
		if(alongX)
			face = side == BlockFace.NORTH ? new Quaternionf().rotateY((float) Math.PI) : new Quaternionf();
		else
			face = new Quaternionf().rotateY((float) (side == BlockFace.WEST ? -Math.PI / 2 : Math.PI / 2));
		float width = alongX ? x1 - x0 : z1 - z0;
		// the displays stand in the middle of the opening, half a block up (inside its bottom row); the frame's origin is
		// the middle of the opening on its floor
		World world = blocks.get(0).getWorld();
		Fence f = new Fence(world, new Location(world, (x0 + x1) / 2f, y0 + 0.5, (z0 + z1) / 2f), face, woodOf(railOf(b)));
		// a layout of its own for every barrier, new each match
		Random r = new Random();
		layout(f, r, width);
		f.shown = boardsFor(b.getStage());
		return f;
	}

	/**
	 * The boards nailed over the gap above the fence (from 1.0 to 2.0 up in the frame), laid out at random: four across it,
	 * reaching past its sides into the walls (as the bus's planks did), each a little crooked, spread over the whole gap;
	 * and two nailed upright, one each side of the middle. Each is nailed on over the ones before (a little nearer the
	 * zombies), and they come off in the other order, the last one on first.
	 */
	private static void layout(Fence f, Random r, float width)
	{
		float bottom = 1.02f, top = 1.98f;
		int upright = 2, across = BOARDS - upright;
		List<Matrix4f> boards = new ArrayList<>();
		// across: each its own band of the gap's height, so together they cover it, each a little crooked
		for(int k = 0; k < across; k++)
		{
			float tall = 0.13f + r.nextFloat() * 0.04f;
			// past both sides into the walls, by 0.1 to 0.45 in all, off centre a little
			float len = width + 0.1f + r.nextFloat() * 0.35f;
			float maxTilt = (float) Math.asin(Math.min(0.95, (top - bottom - tall) / len));
			float tilt = Math.min((float) Math.toRadians(1 + r.nextFloat() * 8), maxTilt) * (r.nextBoolean() ? 1 : -1);
			float sin = Math.abs((float) Math.sin(tilt)), cos = (float) Math.cos(tilt);
			float half = (len * sin + tall * cos) / 2;
			float lo = bottom + half, hi = top - half;
			float band = (k + 0.15f + r.nextFloat() * 0.7f) / across;
			float v = lo >= hi ? (bottom + top) / 2 : lo + (hi - lo) * band;
			boards.add(board((r.nextFloat() - 0.5f) * 0.2f, v, 0, tilt, len, tall));
		}
		// two upright, from the fence to the lintel, one each side of the middle (anywhere on its side), leaning a little
		for(int k = 0; k < upright; k++)
		{
			float tall = 0.14f + r.nextFloat() * 0.05f;
			float lean = (float) Math.toRadians((r.nextFloat() - 0.5f) * 10);
			float len = (top - bottom - tall * Math.abs((float) Math.sin(lean))) / (float) Math.cos(lean);
			// spread along the gap: one each side of the middle when there are two
			float span = width / 2 - 0.25f;
			float u = (k == 0 ? -1 : 1) * span * (0.2f + r.nextFloat() * 0.75f);
			boards.add(board(u, (bottom + top) / 2, 0, (float) (Math.PI / 2) + lean, len, tall));
		}
		// nailed on in a random order: each over the ones before, the last one on comes off first
		Collections.shuffle(boards, r);
		f.poses.clear();
		for(int k = 0; k < BOARDS; k++)
		{
			Matrix4f m = new Matrix4f(boards.get(k));
			m.m32(k * 0.012f - BOARD_T / 2);
			f.poses.add(m);
			f.order[k] = BOARDS - 1 - k;
		}
	}

	/** A board with its middle at (u, v, w) of the barricade's frame, turned by tilt in the opening's plane. */
	private static Matrix4f board(float u, float v, float w, float tilt, float length, float tall)
	{
		return new Matrix4f()
				.translate(u, v, w)
				.rotateZ(tilt)
				.scale(length, tall, BOARD_T)
				.translate(-0.5f, -0.5f, -0.5f);
	}

	/** The displays made afresh (the first time, or after their chunk was unloaded), as the barrier is now. */
	private static void spawnAll(Fence f)
	{
		for(BlockDisplay d : f.displays)
			if(d.isValid())
				d.remove();
		f.displays.clear();
		for(int k = 0; k < BOARDS; k++)
		{
			f.falling[k] = 0;
			f.displays.add(f.world.spawn(f.at, BlockDisplay.class, e ->
			{
				e.setPersistent(false);
				e.setBlock(f.wood);
				e.setInterpolationDuration(2);
				hide(e);
			}));
		}
		for(int k = 0; k < BOARDS; k++)
			pose(f, k, false);
	}

	/** A stage on or off since last time: the boards that come off fall, those put back are there again. */
	private static void update(Barrier b, Fence f)
	{
		if(f.carpenterStart >= 0)
		{
			// the Carpenter is putting the boards back: the normal shown/want logic waits until it is done with them
			if(Bukkit.getCurrentTick() - f.carpenterStart >= carpenterTotal(f))
				finish(b, f);
			else
				carpenterTick(f);
			return;
		}
		int want = boardsFor(b.getStage());
		while(f.shown > want)
		{
			f.shown--;
			f.falling[f.order[BOARDS - 1 - f.shown]] = FALL_TICKS;
		}
		while(f.shown < want)
		{
			int k = f.order[BOARDS - 1 - f.shown];
			f.falling[k] = 0;
			f.shown++;
			pose(f, k, false);
		}
		for(int k = 0; k < BOARDS; k++)
			if(f.falling[k] > 0)
			{
				f.falling[k]--;
				pose(f, k, f.falling[k] == 0);
			}
	}

	/** Whether board k is on: it isn't among the first (BOARDS - shown) of the order to come off. */
	private static boolean up(Fence f, int k)
	{
		for(int i = 0; i < BOARDS - f.shown; i++)
			if(f.order[i] == k)
				return false;
		return true;
	}

	private static void pose(Fence f, int k, boolean fallen)
	{
		BlockDisplay d = f.displays.get(k);
		if(!d.isValid())
			return;
		d.setInterpolationDelay(0);
		d.setInterpolationDuration(2);
		if(f.falling[k] <= 0 && (fallen || !up(f, k)))
		{
			hide(d);
			return;
		}
		Matrix4f pose = f.poses.get(k);
		// the barricade's frame in the world, from where the displays stand (half a block above its floor)
		Matrix4f m = new Matrix4f().rotate(f.face).translate(0, -0.5f, 0);
		if(f.falling[k] > 0)
		{
			// torn off: dropping to the floor on the zombies' side (+z in the frame), turning over onto its face
			float t = 1 - f.falling[k] / (float) FALL_TICKS;
			Vector3f mid = pose.transformPosition(new Vector3f(0.5f, 0.5f, 0.5f));
			m.translate(0, -(mid.y - 0.06f) * t * t, 0.5f * t)
					.translate(mid)
					.rotateX((float) (Math.PI / 2) * t)
					.translate(-mid.x, -mid.y, -mid.z);
		}
		m.mul(pose);
		d.setTransformationMatrix(m);
	}

	/**
	 * One tick of a fence's Carpenter animation, as keyframes: a board's poses are sent once, when its phase changes — the
	 * waiting poses when it starts, its hover when its rise comes (one board every {@value #CARP_EVERY} ticks), the final
	 * poses when they all snap in together — and the client's interpolation carries it between them. Nothing is sent on the
	 * other ticks (sending one every tick with a short duration is what made the boards stutter).
	 */
	private static void carpenterTick(Fence f)
	{
		int e = Bukkit.getCurrentTick() - f.carpenterStart;
		int last = f.carpenter.length - 1;
		int key;
		if(e >= carpenterTotal(f) - CARP_SNAP)
			key = f.carpenter.length + 1; // the snap: every board flies into its pose
		else if(e >= 1)
			key = 1 + Math.min(last, (e - 1) / CARP_EVERY); // board j's rise starts at e == 1 + j*CARP_EVERY
		else
			key = 0;
		while(f.carpenterKey < key)
			send(f, ++f.carpenterKey);
	}

	/** Sends one Carpenter keyframe: 0 every board's waiting pose (set at once, below and out, too small to see), 1..n
	 * board j-1's hover pose (rising over {@value #CARP_RISE}), n+1 every board's final pose (snapping in over
	 * {@value #CARP_SNAP}). */
	private static void send(Fence f, int key)
	{
		if(key == 0)
		{
			for(int j = 0; j < f.carpenter.length; j++)
				set(f, f.carpenter[j], -CARP_BELOW, CARP_OUT, 0, 0, 0);
		}
		else if(key == f.carpenter.length + 1)
		{
			for(int j = 0; j < f.carpenter.length; j++)
				set(f, f.carpenter[j], 0, 0, 1, 0, CARP_SNAP);
		}
		else
			set(f, f.carpenter[key - 1], 0, CARP_FRONT, 1, CARP_TILT, CARP_RISE);
	}

	/** Board k posed for the Carpenter and sent, interpolated over the given duration (0: set at once). */
	private static void set(Fence f, int k, float dy, float dz, float scale, float tilt, int duration)
	{
		BlockDisplay d = f.displays.get(k);
		if(!d.isValid())
			return;
		d.setInterpolationDelay(0);
		d.setInterpolationDuration(duration);
		d.setTransformationMatrix(carpenterMatrix(f, k, dy, dz, scale, tilt));
	}

	/** A Carpenter board's matrix: the barricade's frame in the world, shifted (dy, dz) out from its pose, the board
	 * scaled and tilted round its middle. */
	private static Matrix4f carpenterMatrix(Fence f, int k, float dy, float dz, float scale, float tilt)
	{
		Matrix4f pose = f.poses.get(k);
		Matrix4f m = new Matrix4f().rotate(f.face).translate(0, -0.5f, 0).translate(0, dy, dz);
		if(scale != 1 || tilt != 0)
		{
			Vector3f mid = pose.transformPosition(new Vector3f(0.5f, 0.5f, 0.5f));
			m.translate(mid).scale(scale, scale, scale).rotateX(tilt).translate(-mid.x, -mid.y, -mid.z);
		}
		m.mul(pose);
		return m;
	}

	private static void hide(BlockDisplay d)
	{
		d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(), new Quaternionf()));
	}

	private static void remove(Fence f)
	{
		for(BlockDisplay d : f.displays)
			if(d.isValid())
				d.remove();
		f.displays.clear();
	}
}
