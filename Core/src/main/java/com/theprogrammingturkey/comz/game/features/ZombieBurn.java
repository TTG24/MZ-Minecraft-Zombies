package com.theprogrammingturkey.comz.game.features;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Denizens;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.SpecialZombies;
import com.theprogrammingturkey.comz.game.ZombieBrain;
import com.theprogrammingturkey.comz.util.BloodMessages;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.util.Vector;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The Nuke power-up: every zombie out when it is picked up is set alight, one after another ({@link #GAP_TICKS} apart,
 * the ones nearest the players first). Each burns where it stands for {@link #TICKS} (it can't move, hit anyone or be
 * hurt: no points for it), screaming, then drops dead, charred. A denizen on someone's head lets go first.
 * <ul>
 * <li>players with the client mod: "tacticalmovement:burn" (entity id int, animation 1-3 byte, ticks short): the mod plays
 * the model's burn_N (crawl_burn for a crawler) and chars it, the body staying charred;</li>
 * <li>players without it: the "mz_burn" metadata ("burn_N"), which MZMovementPlugin plays on the BetterModel zombie;</li>
 * <li>everyone: Minecraft's fire on it, flames and smoke, and its sounds (mz:nuke_ignite as it catches, mz:zombie_burn while
 * it burns, mz:zombie_burn_death as it drops; in the zombie-sounds pack).</li>
 * </ul>
 * {@link com.theprogrammingturkey.comz.spawning.SpawnManager#nuke()} stays the instant clear-out (a forced round change,
 * the moment an extraction is decided in).
 */
public final class ZombieBurn
{
	public static final String CHANNEL = "tacticalmovement:burn";
	public static final String META = "mz_burn";
	/** How long one burns before it drops (ticks). */
	public static final int TICKS = 40;
	/** The next zombie is set alight this long after the last (ticks: 0.3 s). */
	public static final int GAP_TICKS = 6;
	private static final double RANGE = 64;

	private ZombieBurn()
	{
	}

	public static void register(COMZombies plugin)
	{
		plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
	}

	public static boolean isBurning(Mob mob)
	{
		return mob.hasMetadata(META);
	}

	/** Matches whose Nuke is still setting zombies alight one after another. */
	private static final java.util.Set<Game> SETTING_ALIGHT = new java.util.HashSet<>();

	/** Whether a Nuke is still at work in this match: zombies it picked still to be set alight, or burning. */
	public static boolean nuking(Game game)
	{
		if(SETTING_ALIGHT.contains(game))
			return true;
		for(Mob m : game.spawnManager.getEntities())
			if(m != null && m.isValid() && isBurning(m))
				return true;
		return false;
	}

	/** The Nuke: sets every mob of the match now out alight, one every {@link #GAP_TICKS}, nearest the players first. */
	public static void nuke(Game game)
	{
		List<Player> players = new ArrayList<>();
		for(Player p : game.getPlayersInGame())
			if(p.isOnline() && p.getGameMode() != GameMode.SPECTATOR)
				players.add(p);
		List<Mob> queue = new ArrayList<>();
		for(Mob mob : game.spawnManager.getEntities())
			if(mob != null && mob.isValid() && !mob.isDead() && !isBurning(mob) && !ZombieShock.isShocked(mob))
				queue.add(mob);
		queue.sort(Comparator.comparingDouble(m -> nearest(m, players)));
		int zombies = 0;
		for(Mob m : queue)
			if(m instanceof org.bukkit.entity.Zombie)
				zombies++;
		game.extractionManager.zombiesNuked(zombies);
		if(queue.isEmpty())
			return;
		final long match = game.getMatchGeneration();
		int[] next = {0};
		int[] task = new int[1];
		SETTING_ALIGHT.add(game);
		task[0] = COMZombies.scheduleTask(0, GAP_TICKS, () ->
		{
			if(game.getMatchGeneration() != match || game.getStatus() != Game.GameStatus.INGAME)
			{
				SETTING_ALIGHT.remove(game);
				Bukkit.getScheduler().cancelTask(task[0]);
				return;
			}
			// the next one still out (any killed meanwhile are passed over without using up a turn)
			while(next[0] < queue.size())
			{
				Mob m = queue.get(next[0]++);
				if(m.isValid() && !m.isDead() && !isBurning(m) && !ZombieShock.isShocked(m) && game.spawnManager.getEntities().contains(m))
				{
					burn(game, m);
					break;
				}
			}
			if(next[0] >= queue.size())
			{
				SETTING_ALIGHT.remove(game);
				Bukkit.getScheduler().cancelTask(task[0]);
			}
		});
	}

	private static double nearest(Mob m, List<Player> players)
	{
		double best = Double.MAX_VALUE;
		for(Player p : players)
			if(p.getWorld() == m.getWorld())
				best = Math.min(best, p.getLocation().distanceSquared(m.getLocation()));
		return best;
	}

	/** Sets it alight: it burns for {@link #TICKS}, then dies. */
	private static void burn(Game game, Mob mob)
	{
		Denizens.letGo(mob);
		int variant = 1 + COMZombies.rand.nextInt(3);
		mob.setMetadata(META, new FixedMetadataValue(COMZombies.getPlugin(), "burn_" + variant));
		mob.setAI(false);
		mob.setVelocity(new Vector());
		mob.setVisualFire(true);
		mob.setSilent(true); // no groans of its own over its screaming (its sounds here are played into the world)
		Location at = mob.getLocation();
		// a smaller, quicker thing (a denizen, a hellhound) cries higher
		float pitch = (Denizens.is(mob) || !(mob instanceof org.bukkit.entity.Zombie) ? 1.35f : 0.92f) + COMZombies.rand.nextFloat() * 0.16f;
		mob.getWorld().playSound(at, "mz:nuke_ignite", SoundCategory.HOSTILE, 1.2f, 0.9f + COMZombies.rand.nextFloat() * 0.2f);
		mob.getWorld().playSound(at, "mz:zombie_burn", SoundCategory.HOSTILE, 1f, pitch);
		mob.getWorld().spawnParticle(Particle.FLAME, at.clone().add(0, mob.getHeight() * 0.5, 0), 30, 0.3, mob.getHeight() * 0.35, 0.3, 0.06);
		byte[] data = ByteBuffer.allocate(7).putInt(mob.getEntityId()).put((byte) variant).putShort((short) TICKS).array();
		for(Player p : mob.getWorld().getPlayers())
			if(com.theprogrammingturkey.comz.util.ModChannels.has(p, CHANNEL) && p.getLocation().distanceSquared(at) <= RANGE * RANGE)
				p.sendPluginMessage(COMZombies.getPlugin(), CHANNEL, data);
		final long match = game.getMatchGeneration();
		final float yaw = at.getYaw();
		int[] tick = {0};
		int[] task = new int[1];
		task[0] = COMZombies.scheduleTask(0, 2, () ->
		{
			tick[0] += 2;
			if(!mob.isValid() || mob.isDead() || game.getMatchGeneration() != match || game.getStatus() != Game.GameStatus.INGAME)
			{
				Bukkit.getScheduler().cancelTask(task[0]);
				if(mob.isValid() && !mob.isDead())
				{
					mob.removeMetadata(META, COMZombies.getPlugin());
					mob.setVisualFire(false);
					mob.setSilent(false);
					mob.setAI(true);
				}
				return;
			}
			flames(mob, yaw, tick[0]);
			if(tick[0] >= TICKS)
			{
				Bukkit.getScheduler().cancelTask(task[0]);
				die(game, mob);
			}
		});
	}

	/** Flames licking up it and smoke pouring off, for everyone; it turns about as it thrashes. */
	private static void flames(Mob mob, float yaw, int tick)
	{
		Location base = mob.getLocation();
		double h = mob.getHeight();
		mob.getWorld().spawnParticle(Particle.FLAME, base.clone().add(0, h * 0.5, 0), 5, 0.25, h * 0.35, 0.25, 0.02);
		mob.getWorld().spawnParticle(Particle.SMOKE, base.clone().add(0, h * 0.85, 0), 4, 0.2, 0.2, 0.2, 0.03);
		if(tick % 6 == 0)
			mob.getWorld().spawnParticle(Particle.LARGE_SMOKE, base.clone().add(0, h, 0), 2, 0.15, 0.1, 0.15, 0.02);
		if(COMZombies.rand.nextInt(5) == 0)
			mob.getWorld().spawnParticle(Particle.LAVA, base.clone().add(0, h * 0.6, 0), 1, 0.2, 0.3, 0.2, 0);
		Location turn = base.clone();
		turn.setYaw(yaw + (float) (Math.sin(tick * 0.35) * 25));
		mob.teleport(turn);
	}

	/** Drops dead, charred: a body for players with the mod (BloodMessages), the death BetterModel plays for the rest. */
	private static void die(Game game, Mob mob)
	{
		mob.removeMetadata(META, COMZombies.getPlugin());
		mob.setVisualFire(false);
		Location at = mob.getLocation();
		double h = mob.getHeight();
		if(mob instanceof org.bukkit.entity.Zombie)
		{
			BloodMessages.hit(mob, true);
			mob.setMetadata("mz_killed", new FixedMetadataValue(COMZombies.getPlugin(), "body"));
		}
		mob.getWorld().playSound(at, "mz:zombie_burn_death", SoundCategory.HOSTILE, 1f, 0.95f + COMZombies.rand.nextFloat() * 0.1f);
		mob.getWorld().spawnParticle(Particle.LARGE_SMOKE, at.clone().add(0, h * 0.5, 0), 12, 0.3, h * 0.3, 0.3, 0.02);
		mob.getWorld().spawnParticle(Particle.WHITE_ASH, at.clone().add(0, h * 0.5, 0), 30, 0.4, h * 0.4, 0.4, 0.02);
		mob.getWorld().spawnParticle(Particle.LAVA, at.clone().add(0, h * 0.4, 0), 4, 0.2, 0.2, 0.2, 0);
		ZombieBrain.forget(mob);
		SpecialZombies.forget(mob);
		game.spawnManager.killMob(mob);
	}
}
