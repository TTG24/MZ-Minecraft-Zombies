package com.theprogrammingturkey.comz.game.features;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.ZombiePathing;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Item;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.util.BoundingBox;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A thrown Molotov: the bottle flies, lit, and bursts where it lands (or on the first zombie or wall it hits) into a pool of
 * fire on the floor around it. The fire spreads only over floor a zombie could walk on from where it burst (not through
 * walls, bars or windows), burns for {@link #BURN_TICKS} and hurts every zombie standing in it; a zombie that walks out
 * keeps burning for a moment. Fire kills pay the thrower the usual kill points (burning zombies give no hit points).
 * <p>
 * The flames are shown to players as fire blocks that are not really there (block changes sent to them), so the map is
 * never changed and nothing really burns. Players are not hurt by it.
 */
public final class MolotovFire
{
	/** Fire spreads this far (blocks) from where the bottle burst. */
	private static final double RADIUS = 2.6;
	private static final int BURN_TICKS = 160;
	/** Zombies in the fire are hurt this often (ticks). */
	private static final int HURT_TICKS = 10;
	/** A zombie that walks out of the fire keeps burning this long (ticks). */
	private static final int AFTERBURN_TICKS = 30;
	/** The bottle bursts by itself after this long in the air (ticks). */
	private static final int MAX_FLIGHT_TICKS = 60;
	/** The burning loop's take is about 4 seconds: played again this often (ticks). */
	private static final int LOOP_TICKS = 70;
	private static final double SEND_RANGE = 96;

	private final Game game;
	private final long match;
	private final Player thrower;
	private final World world;
	/** The cells (the air block a zombie's feet are in) that burn, and the floor height in each. */
	private final Map<Block, Double> cells = new HashMap<>();
	private final Set<UUID> sentTo = new HashSet<>();
	/** Zombies burning (in the fire, or just out of it): until which tick. */
	private final Map<Mob, Integer> burning = new HashMap<>();
	private Location centre;
	private int age;
	private int taskId = -1;

	private MolotovFire(Game game, Player thrower, World world)
	{
		this.game = game;
		this.match = game.getMatchGeneration();
		this.thrower = thrower;
		this.world = world;
	}

	/** Watches the thrown bottle and bursts it where it lands. */
	public static void thrown(Game game, Player thrower, Item bottle)
	{
		MolotovFire fire = new MolotovFire(game, thrower, bottle.getWorld());
		final double[] lastSpeed = {bottle.getVelocity().length()};
		final int[] flown = {0};
		final int[] task = new int[1];
		task[0] = COMZombies.scheduleTask(1, 1, () ->
		{
			if(!fire.live() || !bottle.isValid())
			{
				Bukkit.getScheduler().cancelTask(task[0]);
				bottle.remove();
				return;
			}
			flown[0]++;
			Location at = bottle.getLocation();
			// the lit rag
			bottle.getWorld().spawnParticle(Particle.FLAME, at.clone().add(0, 0.25, 0), 1, 0.03, 0.03, 0.03, 0.005);
			if(flown[0] % 3 == 0)
				bottle.getWorld().spawnParticle(Particle.SMOKE, at.clone().add(0, 0.3, 0), 1, 0.02, 0.02, 0.02, 0.01);
			double speed = bottle.getVelocity().length();
			// Landed, stopped dead against a wall, hit a zombie, or flew too long: it bursts there
			boolean wall = lastSpeed[0] > 0.25 && speed < lastSpeed[0] * 0.4;
			lastSpeed[0] = speed;
			if(bottle.isOnGround() || wall || flown[0] >= MAX_FLIGHT_TICKS || fire.hitsZombie(at))
			{
				Bukkit.getScheduler().cancelTask(task[0]);
				bottle.remove();
				fire.burst(at);
			}
		});
	}

	private boolean live()
	{
		return game.getStatus() == Game.GameStatus.INGAME && game.getMatchGeneration() == match;
	}

	private boolean hitsZombie(Location at)
	{
		BoundingBox near = BoundingBox.of(at.toVector(), 0.4, 0.4, 0.4);
		for(Mob mob : game.spawnManager.getEntities())
			if(mob.getWorld() == world && mob.getBoundingBox().overlaps(near))
				return true;
		return false;
	}

	private void burst(Location at)
	{
		centre = at.clone();
		world.playSound(at, "mzguns:molotov.shatter", SoundCategory.PLAYERS, 1.6f, 1f);
		world.spawnParticle(Particle.ITEM, at.clone().add(0, 0.2, 0), 14, 0.15, 0.1, 0.15, 0.12,
				new org.bukkit.inventory.ItemStack(Material.GLASS_PANE));
		world.spawnParticle(Particle.FLAME, at.clone().add(0, 0.3, 0), 40, 0.6, 0.25, 0.6, 0.06);
		world.spawnParticle(Particle.LARGE_SMOKE, at.clone().add(0, 0.6, 0), 8, 0.5, 0.3, 0.5, 0.02);
		spread(at);
		if(cells.isEmpty())
			return;
		send();
		taskId = COMZombies.scheduleTask(1, 1, this::tick);
	}

	/** The floor cells the fire covers: from where it burst, over walkable floor only, as far as RADIUS. */
	private void spread(Location at)
	{
		Map<Long, Double> floors = new HashMap<>();
		int bx = at.getBlockX(), bz = at.getBlockZ();
		// The cell it burst in: its own block, or the nearest standable one a little above / below (it can burst on a wall)
		int[] start = null;
		for(int dy : new int[] {0, 1, -1, 2, -2})
		{
			if(!Double.isNaN(ZombiePathing.floorAt(world, bx, at.getBlockY() + dy, bz, floors)))
			{
				start = new int[] {bx, at.getBlockY() + dy, bz};
				break;
			}
		}
		if(start == null)
			return;
		ArrayDeque<int[]> todo = new ArrayDeque<>();
		Set<Long> seen = new HashSet<>();
		todo.add(start);
		seen.add(key(start[0], start[1], start[2]));
		while(!todo.isEmpty() && cells.size() < 64)
		{
			int[] c = todo.poll();
			double floor = ZombiePathing.floorAt(world, c[0], c[1], c[2], floors);
			cells.put(world.getBlockAt(c[0], c[1], c[2]), floor);
			for(int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}})
			{
				int nx = c[0] + d[0], nz = c[2] + d[1];
				double ox = nx + 0.5 - at.getX(), oz = nz + 0.5 - at.getZ();
				if(ox * ox + oz * oz > RADIUS * RADIUS)
					continue;
				// level, or a step up or down
				for(int ny = c[1] - 1; ny <= c[1] + 1; ny++)
				{
					double f = ZombiePathing.floorAt(world, nx, ny, nz, floors);
					if(Double.isNaN(f) || Math.abs(f - floor) > 1.0)
						continue;
					if(seen.add(key(nx, ny, nz)))
						todo.add(new int[] {nx, ny, nz});
					break;
				}
			}
		}
	}

	private static long key(int x, int y, int z)
	{
		return ((long) x & 0x3FFFFFF) << 38 | ((long) z & 0x3FFFFFF) << 12 | ((long) y & 0xFFF);
	}

	private void tick()
	{
		age++;
		if(!live() || age > BURN_TICKS)
		{
			end();
			return;
		}
		// the flames
		if(age % 4 == 0)
		{
			List<Block> list = new ArrayList<>(cells.keySet());
			for(int i = 0; i < 3; i++)
			{
				Block b = list.get(COMZombies.rand.nextInt(list.size()));
				Location p = new Location(world, b.getX() + COMZombies.rand.nextDouble(), cells.get(b) + 0.1, b.getZ() + COMZombies.rand.nextDouble());
				world.spawnParticle(Particle.FLAME, p, 2, 0.15, 0.2, 0.15, 0.02);
				if(COMZombies.rand.nextInt(3) == 0)
					world.spawnParticle(Particle.SMOKE, p.add(0, 0.8, 0), 1, 0.1, 0.2, 0.1, 0.02);
				if(COMZombies.rand.nextInt(8) == 0)
					world.spawnParticle(Particle.LAVA, p, 1);
			}
		}
		if(age == 1 || age % LOOP_TICKS == 0)
			world.playSound(centre, "mzguns:molotov.burn", SoundCategory.PLAYERS, 1.0f, 0.95f + COMZombies.rand.nextFloat() * 0.1f);
		if(age % 20 == 0)
			send();
		if(age % HURT_TICKS == 0)
			hurt();
	}

	/** The zombies in the fire catch (or keep) burning; every burning one is hurt. */
	private void hurt()
	{
		for(Mob mob : new ArrayList<>(game.spawnManager.getEntities()))
			if(mob.isValid() && mob.getWorld() == world && inFire(mob))
				burning.put(mob, age + AFTERBURN_TICKS);
		boolean thrownBySomeoneHere = game.getPlayersInGame().contains(thrower) && thrower.isOnline();
		for(Map.Entry<Mob, Integer> e : new ArrayList<>(burning.entrySet()))
		{
			Mob mob = e.getKey();
			if(!mob.isValid() || !game.spawnManager.getEntities().contains(mob) || e.getValue() < age)
			{
				stopBurning(mob);
				continue;
			}
			if(mob instanceof Zombie)
				mob.setVisualFire(true);
			if(thrownBySomeoneHere)
				game.burnMob(mob, thrower, damageFor(mob));
		}
	}

	/** Each hurt: a little more than a sixteenth of its full health, at least 2 (round 1 zombies burn in a second, late
	 *  rounds' in about five). */
	private static float damageFor(Mob mob)
	{
		var attr = mob.getAttribute(com.theprogrammingturkey.comz.util.ApiCompat.MAX_HEALTH);
		double max = attr == null ? mob.getHealth() : attr.getValue();
		return (float) (2 + 0.07 * max);
	}

	private boolean inFire(Mob mob)
	{
		BoundingBox box = mob.getBoundingBox();
		for(int x = (int) Math.floor(box.getMinX()); x <= (int) Math.floor(box.getMaxX()); x++)
			for(int z = (int) Math.floor(box.getMinZ()); z <= (int) Math.floor(box.getMaxZ()); z++)
				for(int y = (int) Math.floor(box.getMinY()) - 1; y <= (int) Math.floor(box.getMinY()) + 1; y++)
				{
					Double floor = cells.get(world.getBlockAt(x, y, z));
					if(floor != null && Math.abs(box.getMinY() - floor) < 0.8)
						return true;
				}
		return false;
	}

	private void stopBurning(Mob mob)
	{
		burning.remove(mob);
		if(mob instanceof Zombie && mob.isValid())
			mob.setVisualFire(false);
	}

	/** The fire blocks, to every player near enough (again now and then: someone who just came, a chunk sent afresh). */
	private void send()
	{
		BlockData fire = Material.FIRE.createBlockData();
		for(Player p : world.getPlayers())
		{
			if(p.getLocation().distanceSquared(centre) > SEND_RANGE * SEND_RANGE)
				continue;
			for(Block b : cells.keySet())
				if(b.getType().isAir())
					p.sendBlockChange(b.getLocation(), fire);
			sentTo.add(p.getUniqueId());
		}
	}

	private void end()
	{
		if(taskId != -1)
			Bukkit.getScheduler().cancelTask(taskId);
		taskId = -1;
		for(Mob mob : new ArrayList<>(burning.keySet()))
			stopBurning(mob);
		for(UUID id : sentTo)
		{
			Player p = Bukkit.getPlayer(id);
			if(p == null || p.getWorld() != world)
				continue;
			for(Block b : cells.keySet())
				p.sendBlockChange(b.getLocation(), b.getBlockData());
		}
		sentTo.clear();
		if(centre != null)
			world.spawnParticle(Particle.SMOKE, centre.clone().add(0, 0.4, 0), 20, 1.2, 0.2, 1.2, 0.02);
	}
}
