package com.theprogrammingturkey.comz.util;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Whether a player's client listens on a plugin channel (has the client mod). Bukkit hands out a fresh copy of the
 * player's whole channel set on every ask, and this is asked per player per shot, per tick for the HUD and so on: so the
 * set is kept for a second, which is far more often than a client's channels change (they register as it joins).
 */
public final class ModChannels
{
	private static final long KEEP_TICKS = 20;

	private record Seen(long tick, Set<String> channels)
	{
	}

	private static final Map<Player, Seen> SEEN = Collections.synchronizedMap(new WeakHashMap<>());

	private ModChannels()
	{
	}

	public static boolean has(Player player, String channel)
	{
		long now = Bukkit.getCurrentTick();
		Seen seen = SEEN.get(player);
		if(seen == null || now - seen.tick() >= KEEP_TICKS || now < seen.tick())
		{
			seen = new Seen(now, player.getListeningPluginChannels());
			SEEN.put(player, seen);
		}
		return seen.channels().contains(channel);
	}
}
