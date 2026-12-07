package com.theprogrammingturkey.comz.game;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.features.Barrier;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Planks nailed over the arena's barriers in a match, as on the bus's windows (the same plank, mzguns:bus_board): five
 * across each barrier's opening on the zombies' side, each at its own height, tilt and overhang (random, the same for a
 * barrier all match). As zombies break the barrier one comes off a stage (falling away, spinning, on their side), in an
 * order of its own; repaired, they go back. The barrier's blocks and their cracks are as before, behind them.
 */
public final class BarrierPlanks
{
	private static final int PLANKS = 5, FALL_TICKS = 10;
	private static final float MODEL_LENGTH = 1.4f;

	private static final class Planks
	{
		final World world;
		final List<ItemDisplay> displays = new ArrayList<>();
		/** Each plank: its middle (x, y, z), turn, length (blocks). */
		final List<float[]> at = new ArrayList<>();
		final Quaternionf[] turn = new Quaternionf[PLANKS];
		/** Which plank comes off first, second, ... */
		final int[] order = new int[PLANKS];
		/** The way out to the zombies' side, the way along the planks. */
		float ox, oz;
		int shown = PLANKS;
		final int[] falling = new int[PLANKS];

		Planks(World world)
		{
			this.world = world;
		}
	}

	private static final Map<Barrier, Planks> SETS = new HashMap<>();

	private BarrierPlanks()
	{
	}

	public static void start()
	{
		COMZombies.scheduleTask(1, 1, BarrierPlanks::tick);
	}

	public static void clearAll()
	{
		for(Planks p : SETS.values())
			remove(p);
		SETS.clear();
	}

	private static boolean on()
	{
		return COMZombies.getPlugin().getConfig().getBoolean("config.gameSettings.barrierPlanks", true);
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
					Planks p = SETS.get(b);
					if(p == null)
					{
						p = make(b);
						if(p == null)
							continue;
						SETS.put(b, p);
					}
					live.add(b);
					update(b, p);
				}
			}
		for(Iterator<Map.Entry<Barrier, Planks>> it = SETS.entrySet().iterator(); it.hasNext(); )
		{
			Map.Entry<Barrier, Planks> e = it.next();
			if(!live.contains(e.getKey()))
			{
				remove(e.getValue());
				it.remove();
			}
		}
	}

	/** How many planks a barrier at this stage shows: all until it is hit, one fewer each stage, none broken through. */
	private static int planksFor(int stage)
	{
		return stage < 0 ? PLANKS : Math.max(0, Math.min(PLANKS, PLANKS - stage));
	}

	/** The planks laid out over a barrier (null: it has no blocks). */
	private static Planks make(Barrier b)
	{
		List<Block> blocks = b.getBlocks();
		if(blocks.isEmpty() || blocks.get(0).getWorld() == null)
			return null;
		int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
		for(Block k : blocks)
		{
			x0 = Math.min(x0, k.getX());
			y0 = Math.min(y0, k.getY());
			z0 = Math.min(z0, k.getZ());
			x1 = Math.max(x1, k.getX() + 1);
			y1 = Math.max(y1, k.getY() + 1);
			z1 = Math.max(z1, k.getZ() + 1);
		}
		BlockFace side = b.getZombieSide();
		// planks across the opening: along x when it faces north or south (or is wider along x), else along z
		boolean alongX = side == BlockFace.NORTH || side == BlockFace.SOUTH || (side != BlockFace.EAST && side != BlockFace.WEST && x1 - x0 >= z1 - z0);
		Planks p = new Planks(blocks.get(0).getWorld());
		float plane;
		if(alongX)
		{
			p.oz = side == BlockFace.NORTH ? -1 : side == BlockFace.SOUTH ? 1 : 0;
			plane = p.oz < 0 ? z0 - 0.04f : p.oz > 0 ? z1 + 0.04f : (z0 + z1) / 2f;
		}
		else
		{
			p.ox = side == BlockFace.WEST ? -1 : side == BlockFace.EAST ? 1 : 0;
			plane = p.ox < 0 ? x0 - 0.04f : p.ox > 0 ? x1 + 0.04f : (x0 + x1) / 2f;
		}
		float width = alongX ? x1 - x0 : z1 - z0, height = y1 - y0;
		float mid = alongX ? (x0 + x1) / 2f : (z0 + z1) / 2f;
		Random r = new Random(b.getID().hashCode() * 31L + x0 * 7L + z0);
		for(int k = 0; k < PLANKS; k++)
		{
			float y = y0 + height * (k + 0.5f) / PLANKS + (r.nextFloat() - 0.5f) * 0.12f * height / 2;
			float tilt = (float) Math.toRadians((k % 2 == 0 ? 1 : -1) * (3 + r.nextFloat() * 11));
			float length = width + 0.15f + r.nextFloat() * 0.35f;
			float shift = (r.nextFloat() - 0.5f) * 0.25f;
			// each a little further out than the last, so crossing planks don't flicker into each other
			float out = k * 0.012f;
			float x = alongX ? mid + shift : plane + p.ox * out;
			float z = alongX ? plane + p.oz * out : mid + shift;
			p.at.add(new float[]{x, y, z, length});
			// the plank model lies along z: turned to lie along x, then tilted in the opening's plane
			p.turn[k] = alongX ? new Quaternionf().rotateZ(tilt).rotateY((float) (Math.PI / 2)) : new Quaternionf().rotateX(tilt);
		}
		List<Integer> idx = new ArrayList<>();
		for(int k = 0; k < PLANKS; k++)
			idx.add(k);
		java.util.Collections.shuffle(idx, r);
		for(int k = 0; k < PLANKS; k++)
			p.order[k] = idx.get(k);
		for(float[] a : p.at)
		{
			Location l = new Location(p.world, a[0], a[1], a[2]);
			ItemDisplay d = p.world.spawn(l, ItemDisplay.class, e ->
			{
				e.setPersistent(false);
				e.setItemStack(plankItem());
				e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
				e.setInterpolationDuration(2);
			});
			p.displays.add(d);
		}
		p.shown = planksFor(b.getStage());
		for(int k = 0; k < PLANKS; k++)
			pose(p, k);
		return p;
	}

	private static ItemStack plankItem()
	{
		ItemStack stack = new ItemStack(Material.PAPER);
		ItemMeta meta = stack.getItemMeta();
		meta.setItemModel(new NamespacedKey("mzguns", "bus_board"));
		stack.setItemMeta(meta);
		return stack;
	}

	/** A stage on or off since last time: the planks that come off fall, those put back are there again. */
	private static void update(Barrier b, Planks p)
	{
		int want = planksFor(b.getStage());
		boolean changed = false;
		while(p.shown > want)
		{
			p.shown--;
			p.falling[p.order[PLANKS - 1 - p.shown]] = FALL_TICKS;
			changed = true;
		}
		while(p.shown < want)
		{
			int k = p.order[PLANKS - 1 - p.shown];
			p.falling[k] = 0;
			p.shown++;
			pose(p, k);
		}
		for(int k = 0; k < PLANKS; k++)
			if(p.falling[k] > 0)
			{
				p.falling[k]--;
				pose(p, k);
			}
			else if(changed && !shownPlank(p, k))
				pose(p, k);
	}

	/** Whether plank k is on: it isn't among the first (PLANKS - shown) of the order to come off. */
	private static boolean shownPlank(Planks p, int k)
	{
		for(int i = 0; i < PLANKS - p.shown; i++)
			if(p.order[i] == k)
				return false;
		return true;
	}

	private static void pose(Planks p, int k)
	{
		ItemDisplay d = p.displays.get(k);
		if(!d.isValid())
			return;
		float[] a = p.at.get(k);
		float len = a[3] / MODEL_LENGTH;
		Vector3f move = new Vector3f();
		Quaternionf turn = new Quaternionf(p.turn[k]);
		float scale = 1;
		if(p.falling[k] > 0)
		{
			// torn off: falling away on the zombies' side, spinning
			float t = 1 - p.falling[k] / (float) FALL_TICKS;
			move.set(p.ox * 0.6f * t, -1.6f * t * t, p.oz * 0.6f * t);
			turn = new Quaternionf().rotateAxis(2.2f * t, p.oz != 0 ? 1 : 0, 0, p.ox != 0 ? 1 : 0).mul(turn);
		}
		else if(!shownPlank(p, k))
			scale = 0;
		d.setInterpolationDelay(0);
		d.setInterpolationDuration(2);
		d.setTransformation(new Transformation(move, turn, new Vector3f(scale, scale * 1.25f, scale * len), new Quaternionf()));
	}

	private static void remove(Planks p)
	{
		for(ItemDisplay d : p.displays)
			if(d.isValid())
				d.remove();
		p.displays.clear();
	}
}
