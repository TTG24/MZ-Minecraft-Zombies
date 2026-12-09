package com.theprogrammingturkey.comz.game;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.features.Barrier;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Orientable;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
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
import java.util.UUID;

/**
 * A barricade of its own over each of the arena's fence barriers in a match, made of the fence's wood: posts at the
 * ends of the opening (and one in the middle of a wide one), three rails nailed across them on the zombies' side and an
 * X of two braces over those, each board a little crooked (random, the same for a barrier all match). As zombies break
 * the barrier a board comes off each stage (the braces first, falling away on their side, spinning); when it is broken
 * through, the last board and the posts go. Repaired, they go back.
 * <p>
 * It is built of block displays of plain blocks, so every player sees it the same, with or without the client mod or
 * the resource pack. The barrier's real fence blocks stay on the server (zombies, paths and shots work as before);
 * players are shown invisible barrier blocks there instead, re-sent every second like the Pack-a-Punch machine's
 * tables (a chunk sent afresh shows the real blocks). Barriers that aren't fences (iron bars and such) stay as they are.
 */
public final class BarrierFences
{
	private static final int BOARDS = 5, FALL_TICKS = 10;
	private static final double RANGE = 64;
	private static final float POST = 0.2f, BOARD_T = 0.07f, POST_HEIGHT = 1.45f;

	/** One piece of a barricade: where it is in the barricade's own frame, and its size. */
	private record Piece(BlockDisplay display, Matrix4f pose, boolean post)
	{
	}

	private static final class Fence
	{
		final World world;
		/** Where the displays stand: inside one of the barrier's cells, so they are lit like it. */
		final Location at;
		/** From the barricade's frame (x along the opening, y up from its floor, z out to the zombies' side) to the world's. */
		final Quaternionf face;
		/** The barricade's frame's origin (middle of the opening on its floor), from {@link #at}. */
		final float[] origin;
		/** The way out to the zombies' side, in the world. */
		final float ox, oz;
		/** The boards ({@link #BOARDS}), then the posts. */
		final List<Piece> pieces = new ArrayList<>();
		/** Which board comes off first, second, ... */
		final int[] order = new int[BOARDS];
		final int[] falling;
		int shown = BOARDS;
		boolean postsUp = true;
		/** The barrier's cells to show as barrier blocks (its fence blocks). */
		final List<Block> cells = new ArrayList<>();
		final Set<UUID> sentTo = new HashSet<>();
		/** Cells standing last tick, and ticks left to keep re-sending after one came back (the server's own block update follows ours). */
		int standing = -1, burst;

		Fence(World world, Location at, Quaternionf face, float[] origin, float ox, float oz, int pieces)
		{
			this.world = world;
			this.at = at;
			this.face = face;
			this.origin = origin;
			this.ox = ox;
			this.oz = oz;
			this.falling = new int[pieces];
		}
	}

	private static final Map<Barrier, Fence> FENCES = new HashMap<>();
	/** Barriers that get none (not a fence), so they aren't looked at again each tick. */
	private static final Set<Barrier> NONE = new HashSet<>();
	private static int ticks;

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

	private static void tick()
	{
		ticks++;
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
						f = make(b);
						if(f == null)
						{
							NONE.add(b);
							continue;
						}
						FENCES.put(b, f);
					}
					update(b, f);
					sendBarriers(f);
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

	/** How many boards a barrier at this stage shows: all until it is hit, one fewer each stage, none broken through. */
	private static int boardsFor(int stage)
	{
		return stage < 0 ? BOARDS : Math.max(0, Math.min(BOARDS, BOARDS - stage));
	}

	/** The fence its blocks are made of (the commonest), or null: none of them is a fence. */
	private static Material fenceOf(Barrier b)
	{
		Map<Material, Integer> count = new HashMap<>();
		for(Block k : b.getBlocks())
		{
			Material m = b.getMaterial(k);
			if(m != null && m.name().endsWith("_FENCE"))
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

	/** The fence's wood (DARK_OAK_FENCE: dark oak logs for the posts, stripped dark oak for the boards). */
	private static BlockData[] woodOf(Material fence)
	{
		String w = fence.name().substring(0, fence.name().length() - "_FENCE".length());
		Material post = first(w + "_LOG", w + "_STEM", w + "_BLOCK", w + "S", w + "_PLANKS");
		Material board = first("STRIPPED_" + w + "_LOG", "STRIPPED_" + w + "_STEM", w + "_PLANKS", w + "S");
		if(board == null)
			board = Material.STRIPPED_OAK_LOG;
		if(post == null)
			post = board;
		return new BlockData[]{along(post, org.bukkit.Axis.Y), along(board, org.bukkit.Axis.X)};
	}

	private static BlockData along(Material m, org.bukkit.Axis axis)
	{
		BlockData d = m.createBlockData();
		if(d instanceof Orientable o && o.getAxes().contains(axis))
			o.setAxis(axis);
		return d;
	}

	/** The barricade laid out over a barrier (null: it has no blocks, or they aren't a fence). */
	private static Fence make(Barrier b)
	{
		List<Block> blocks = b.getBlocks();
		if(blocks.isEmpty() || blocks.get(0).getWorld() == null)
			return null;
		Material fenceMat = fenceOf(b);
		if(fenceMat == null)
			return null;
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
		float ox = 0, oz = 0;
		Quaternionf face;
		if(alongX)
		{
			oz = side == BlockFace.NORTH ? -1 : 1;
			face = oz > 0 ? new Quaternionf() : new Quaternionf().rotateY((float) Math.PI);
		}
		else
		{
			ox = side == BlockFace.WEST ? -1 : 1;
			face = new Quaternionf().rotateY((float) (ox > 0 ? Math.PI / 2 : -Math.PI / 2));
		}
		float width = alongX ? x1 - x0 : z1 - z0;
		// the middle of the opening on its floor; the displays stand half a block up, inside one of the barrier's cells
		float cx = (x0 + x1) / 2f, cz = (z0 + z1) / 2f;
		World world = blocks.get(0).getWorld();
		Location at = new Location(world, cx, y0 + 0.5, cz);
		Fence f = new Fence(world, at, face, new float[]{0, -0.5f, 0}, ox, oz, BOARDS + (width >= 3 ? 3 : 2));
		for(Block k : blocks)
			if(b.getMaterial(k) == fenceMat)
				f.cells.add(k);
		BlockData[] wood = woodOf(fenceMat);
		Random r = new Random(b.getID().hashCode() * 31L + x0 * 7L + z0);

		float half = width / 2f;
		// rails on the zombies' side of the posts, the braces over them
		float railOut = POST / 2 + BOARD_T / 2 + 0.002f;
		List<Matrix4f> boards = new ArrayList<>();
		float[] heights = {0.3f, 0.78f, 1.24f};
		for(float h : heights)
		{
			float tilt = (float) Math.toRadians((r.nextBoolean() ? 1 : -1) * (0.8 + r.nextFloat() * 2.7));
			float tall = 0.17f + r.nextFloat() * 0.04f;
			float shift = (r.nextFloat() - 0.5f) * 0.06f;
			// up to the walls on either side, not into them
			float len = width - 0.04f - Math.abs(shift) * 2 - Math.abs((float) Math.sin(tilt)) * tall;
			boards.add(board(shift, h + (r.nextFloat() - 0.5f) * 0.08f, railOut, tilt, len, tall));
		}
		float lo = 0.22f + r.nextFloat() * 0.06f, hi = 1.3f + r.nextFloat() * 0.06f, ends = half - POST / 2 - 0.02f;
		for(int k = 0; k < 2; k++)
		{
			float rise = hi - lo, run = 2 * ends;
			float tilt = (float) Math.atan2(rise, run) * (k == 0 ? 1 : -1);
			float len = (float) Math.hypot(rise, run) - 0.12f;
			boards.add(board(0, (lo + hi) / 2, railOut + BOARD_T * (k + 1) + 0.002f * (k + 1), tilt, len, 0.16f));
		}
		for(Matrix4f m : boards)
			f.pieces.add(new Piece(spawn(f, wood[1]), m, false));
		// the posts, each leaning a little, at the ends (and the middle of a wide opening)
		List<Float> posts = new ArrayList<>(List.of(-half + POST / 2 + 0.03f, half - POST / 2 - 0.03f));
		if(width >= 3)
			posts.add((r.nextFloat() - 0.5f) * 0.2f);
		for(float u : posts)
		{
			float height = POST_HEIGHT + (r.nextFloat() - 0.5f) * 0.1f;
			Matrix4f m = new Matrix4f()
					.translate(u, 0, 0)
					.rotateZ((float) Math.toRadians((r.nextFloat() - 0.5f) * 3))
					.rotateX((float) Math.toRadians((r.nextFloat() - 0.5f) * 3))
					.translate(0, height / 2 + 0.001f, 0)
					.scale(POST, height, POST)
					.translate(-0.5f, -0.5f, -0.5f);
			f.pieces.add(new Piece(spawn(f, wood[0]), m, true));
		}
		// the braces come off first (they're on top), then the rails, each in an order of its own
		List<Integer> braces = new ArrayList<>(List.of(3, 4)), rails = new ArrayList<>(List.of(0, 1, 2));
		Collections.shuffle(braces, r);
		Collections.shuffle(rails, r);
		for(int k = 0; k < BOARDS; k++)
			f.order[k] = k < 2 ? braces.get(k) : rails.get(k - 2);
		f.shown = boardsFor(b.getStage());
		f.postsUp = f.shown > 0;
		for(int k = 0; k < f.pieces.size(); k++)
			pose(f, k, false);
		return f;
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

	private static BlockDisplay spawn(Fence f, BlockData block)
	{
		return f.world.spawn(f.at, BlockDisplay.class, e ->
		{
			e.setPersistent(false);
			e.setBlock(block);
			e.setInterpolationDuration(2);
			hide(e);
		});
	}

	/** A stage on or off since last time: the boards that come off fall, those put back are there again. */
	private static void update(Barrier b, Fence f)
	{
		int want = boardsFor(b.getStage());
		while(f.shown > want)
		{
			f.shown--;
			int k = f.order[BOARDS - 1 - f.shown];
			f.falling[k] = FALL_TICKS;
		}
		while(f.shown < want)
		{
			int k = f.order[BOARDS - 1 - f.shown];
			f.falling[k] = 0;
			f.shown++;
			pose(f, k, false);
		}
		boolean posts = want > 0;
		if(posts != f.postsUp)
		{
			f.postsUp = posts;
			for(int k = BOARDS; k < f.pieces.size(); k++)
			{
				f.falling[k] = posts ? 0 : FALL_TICKS;
				pose(f, k, false);
			}
		}
		for(int k = 0; k < f.pieces.size(); k++)
			if(f.falling[k] > 0)
			{
				f.falling[k]--;
				pose(f, k, f.falling[k] == 0);
			}
	}

	/** Whether piece k is up: a post while the barrier stands, a board unless among the first (BOARDS - shown) to come off. */
	private static boolean up(Fence f, int k)
	{
		if(k >= BOARDS)
			return f.postsUp;
		for(int i = 0; i < BOARDS - f.shown; i++)
			if(f.order[i] == k)
				return false;
		return true;
	}

	private static void pose(Fence f, int k, boolean fallen)
	{
		Piece p = f.pieces.get(k);
		BlockDisplay d = p.display();
		if(!d.isValid())
			return;
		d.setInterpolationDelay(0);
		d.setInterpolationDuration(2);
		if(f.falling[k] <= 0 && (fallen || !up(f, k)))
		{
			hide(d);
			return;
		}
		// the barricade's frame in the world, from where the display stands
		Matrix4f m = new Matrix4f().rotate(f.face).translate(f.origin[0], f.origin[1], f.origin[2]);
		if(f.falling[k] > 0)
		{
			// torn off, on the zombies' side (+z in the frame): a board drops to the floor turning over onto its face,
			// a post topples outward from its foot
			float t = 1 - f.falling[k] / (float) FALL_TICKS;
			Vector3f pivot = p.pose().transformPosition(new Vector3f(0.5f, p.post() ? 0 : 0.5f, 0.5f));
			float drop = p.post() ? 0 : (pivot.y - 0.06f) * t * t;
			m.translate(0, -drop, (p.post() ? 0.1f : 0.5f) * t)
					.translate(pivot)
					.rotateX((float) (Math.PI / 2) * t)
					.translate(-pivot.x, -pivot.y, -pivot.z);
		}
		m.mul(p.pose());
		d.setTransformationMatrix(m);
	}

	private static void hide(BlockDisplay d)
	{
		d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(), new Quaternionf()));
	}

	/**
	 * The barrier's standing fence blocks shown as barrier blocks: to each player who comes near, to everyone near every
	 * second, and for a few ticks after one stands again (repaired: the server sends the real block that tick).
	 */
	private static void sendBarriers(Fence f)
	{
		List<Block> standing = new ArrayList<>();
		for(Block c : f.cells)
			if(!c.getType().isAir())
				standing.add(c);
		if(standing.size() > f.standing && f.standing >= 0)
			f.burst = 3;
		f.standing = standing.size();
		boolean all = ticks % 20 == 0 || f.burst > 0;
		if(f.burst > 0)
			f.burst--;
		BlockData barrier = Material.BARRIER.createBlockData();
		Set<UUID> near = new HashSet<>();
		for(Player p : f.world.getPlayers())
		{
			if(p.getLocation().distanceSquared(f.at) > RANGE * RANGE)
				continue;
			near.add(p.getUniqueId());
			if(all || !f.sentTo.contains(p.getUniqueId()))
				for(Block c : standing)
					p.sendBlockChange(c.getLocation(), barrier);
		}
		f.sentTo.clear();
		f.sentTo.addAll(near);
	}

	/** The displays gone and the real blocks back, for everyone in that world. */
	private static void remove(Fence f)
	{
		for(Piece p : f.pieces)
			if(p.display().isValid())
				p.display().remove();
		f.pieces.clear();
		if(f.world == null || org.bukkit.Bukkit.getWorld(f.world.getUID()) == null)
			return;
		for(Player p : f.world.getPlayers())
			for(Block c : f.cells)
				if(f.world.isChunkLoaded(c.getX() >> 4, c.getZ() >> 4))
					p.sendBlockChange(c.getLocation(), c.getBlockData());
	}
}
