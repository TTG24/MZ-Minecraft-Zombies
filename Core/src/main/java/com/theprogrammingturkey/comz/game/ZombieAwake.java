package com.theprogrammingturkey.comz.game;

import com.theprogrammingturkey.comz.COMZombies;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Mob;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Keeps arena mobs running wherever the players are. A server saves work on monsters far from every player: past
 * spigot.yml's entity-activation-range (32 blocks) they are only updated now and then, so a zombie stood at a broken
 * window for a quarter of a minute before going through, and past the simulation distance they are not updated at all.
 * Every zombie of a match counts, so each one is marked active and the chunks around it are kept ticking.
 * config.gameSettings.keepZombiesActive turns it off.
 */
public final class ZombieAwake
{
	/** How often it is done (ticks), and for how long each mark lasts. */
	static final int EVERY = 10;
	private static final int LASTS = 2 * EVERY + 5;
	/** Chunks kept ticking either side of a mob's own, so walking into the next one never stops it. */
	private static final int AROUND = 1;

	private record Kept(UUID world, int x, int z) {}

	private static final Set<Kept> TICKETS = new HashSet<>();
	private static Method getHandle;
	private static Field activatedTick;
	private static boolean unavailable;

	private ZombieAwake()
	{
	}

	private static boolean enabled()
	{
		return COMZombies.getPlugin().getConfig().getBoolean("config.gameSettings.keepZombiesActive", true);
	}

	/** Keeps these mobs (every live one of every running match) active, and lets go of chunks none of them needs now. */
	static void keep(Collection<Mob> mobs)
	{
		Set<Kept> wanted = new HashSet<>();
		if(enabled())
			for(Mob mob : mobs)
			{
				activate(mob);
				Location at = mob.getLocation();
				int cx = at.getBlockX() >> 4, cz = at.getBlockZ() >> 4;
				for(int dx = -AROUND; dx <= AROUND; dx++)
					for(int dz = -AROUND; dz <= AROUND; dz++)
						wanted.add(new Kept(mob.getWorld().getUID(), cx + dx, cz + dz));
			}
		COMZombies plugin = COMZombies.getPlugin();
		TICKETS.removeIf(kept ->
		{
			if(wanted.contains(kept))
				return false;
			World world = Bukkit.getWorld(kept.world());
			if(world != null)
				world.removePluginChunkTicket(kept.x(), kept.z(), plugin);
			return true;
		});
		for(Kept kept : wanted)
		{
			World world = Bukkit.getWorld(kept.world());
			if(world != null && TICKETS.add(kept))
				world.addPluginChunkTicket(kept.x(), kept.z(), plugin);
		}
	}

	/**
	 * Loads the chunk at this spot and keeps it until the next {@link #keep}, which holds on to it if a mob is there. A mob
	 * spawned (or moved) where no chunk is loaded never enters the world: it is counted, but is nowhere to be found.
	 */
	public static void load(Location at)
	{
		World world = at.getWorld();
		if(world == null)
			return;
		Kept kept = new Kept(world.getUID(), at.getBlockX() >> 4, at.getBlockZ() >> 4);
		// (added again even if held already: it costs nothing, and the world may have been replaced since)
		world.addPluginChunkTicket(kept.x(), kept.z(), COMZombies.getPlugin());
		TICKETS.add(kept);
	}

	/** The activation range: the server treats the mob as near a player until the mark runs out. */
	private static void activate(Mob mob)
	{
		if(unavailable)
			return;
		try
		{
			if(getHandle == null)
				getHandle = mob.getClass().getMethod("getHandle");
			Object handle = getHandle.invoke(mob);
			if(activatedTick == null)
				activatedTick = handle.getClass().getField("activatedTick");
			long until = Bukkit.getCurrentTick() + LASTS;
			if(activatedTick.getLong(handle) < until)
				activatedTick.setLong(handle, until);
		}
		catch(ReflectiveOperationException | RuntimeException e)
		{
			unavailable = true;
			COMZombies.log.warning("[ZombieBrain] zombies can't be kept active on this server (" + e + "): ones far from every player "
					+ "may be slow. Raise entity-activation-range: monsters in spigot.yml instead.");
		}
	}
}
