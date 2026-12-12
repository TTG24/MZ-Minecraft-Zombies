package com.theprogrammingturkey.comz.util;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.features.PowerUp;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.Player;

import java.io.ByteArrayOutputStream;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Shows the power-ups running in a game (Insta-kill, Double points, Fire sale) and how long they have left.
 * <ul>
 * <li>Players with the tactical client mod: the mod draws each one's icon in the bottom-right corner, blinking as it runs
 * out. They are sent the list (channel tacticalmovement:powerups: a VarInt count, then per power-up its id, ticks left and
 * full length; the count is of VarInts, 3 per power-up; ids 1 insta-kill, 2 double points, 3 fire sale) whenever it changes, and once a second.</li>
 * <li>Everyone else: a red boss bar per power-up, its name and seconds left, emptying as it runs out.</li>
 * </ul>
 */
public final class PowerUpHud
{
	public static final String CHANNEL = "tacticalmovement:powerups";

	private static final class Shown
	{
		final Map<PowerUp, BossBar> bars = new EnumMap<>(PowerUp.class);
		/** Who sees each bar, and who with the mod was last sent which list. */
		final Map<PowerUp, Set<UUID>> viewers = new EnumMap<>(PowerUp.class);
		final Map<UUID, String> sent = new HashMap<>();
	}

	private static final Map<Game, Shown> SHOWN = new HashMap<>();
	/** What runs in each game: id, the tick it ends, its length in ticks (for the no-mod HUD, HudPack). */
	private static final Map<Game, List<long[]>> RUNNING = new HashMap<>();
	private static boolean registered;

	private PowerUpHud()
	{
	}

	private static int id(PowerUp p)
	{
		return switch(p)
		{
			case INSTA_KILL -> 1;
			case DOUBLE_POINTS -> 2;
			case FIRE_SALE -> 3;
			default -> 0;
		};
	}

	private static boolean modded(Player p)
	{
		return com.theprogrammingturkey.comz.util.ModChannels.has(p, CHANNEL);
	}

	/** Every tick while something runs (or drops lie about): brings each player's display up to date. */
	public static void update(Game game, Map<PowerUp, Long> endsAt, Map<PowerUp, Integer> lengths, long now)
	{
		if(!registered)
		{
			COMZombies plugin = COMZombies.getPlugin();
			plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
			registered = true;
		}
		Shown s = SHOWN.computeIfAbsent(game, g -> new Shown());
		List<long[]> running = new java.util.ArrayList<>();
		for(Map.Entry<PowerUp, Long> e : endsAt.entrySet())
			if(id(e.getKey()) != 0)
				running.add(new long[]{id(e.getKey()), e.getValue(), lengths.getOrDefault(e.getKey(), 600)});
		running.sort((a, b) -> Long.compare(a[0], b[0]));
		RUNNING.put(game, running);
		List<Player> players = game.getPlayersAndSpectators();

		// Boss bars for players without the mod
		for(PowerUp p : PowerUp.values())
		{
			Long end = endsAt.get(p);
			BossBar bar = s.bars.get(p);
			Set<UUID> viewers = s.viewers.computeIfAbsent(p, k -> new HashSet<>());
			if(end == null)
			{
				if(bar != null)
					hideAll(bar, viewers);
				s.bars.remove(p);
				continue;
			}
			long left = Math.max(0, end - now);
			float progress = Math.max(0f, Math.min(1f, left / (float) lengths.getOrDefault(p, 600)));
			Component title = Component.text(p.getDisplay(), NamedTextColor.RED, TextDecoration.BOLD)
					.append(Component.text("  " + ((left + 19) / 20) + "s", NamedTextColor.WHITE));
			if(bar == null)
			{
				bar = BossBar.bossBar(title, progress, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
				s.bars.put(p, bar);
			}
			else
			{
				bar.name(title);
				bar.progress(progress);
			}
			Set<UUID> should = new HashSet<>();
			for(Player pl : players)
				if(!modded(pl) && !HudPack.covers(pl))
				{
					should.add(pl.getUniqueId());
					if(viewers.add(pl.getUniqueId()))
						pl.showBossBar(bar);
				}
			for(java.util.Iterator<UUID> it = viewers.iterator(); it.hasNext(); )
			{
				UUID id = it.next();
				if(!should.contains(id))
				{
					Player pl = org.bukkit.Bukkit.getPlayer(id);
					if(pl != null)
						pl.hideBossBar(bar);
					it.remove();
				}
			}
		}

		// The list for players with the mod: when it changes, and once a second to stay in step
		StringBuilder key = new StringBuilder();
		for(PowerUp p : endsAt.keySet())
			key.append(p.name()).append(endsAt.get(p)).append(',');
		for(Player pl : players)
		{
			if(!modded(pl))
				continue;
			String last = s.sent.get(pl.getUniqueId());
			if(key.toString().equals(last) && now % 20 != 0)
				continue;
			send(pl, endsAt, lengths, now);
			s.sent.put(pl.getUniqueId(), key.toString());
		}
		// (players who left the game: their mod list is cleared by the next game's message or the round message's 0)
		s.sent.keySet().removeIf(id -> players.stream().noneMatch(pl -> pl.getUniqueId().equals(id)));
	}

	/** Takes everything off screen for this game (it ended, or nothing runs any more). */
	public static void clear(Game game)
	{
		RUNNING.remove(game);
		Shown s = SHOWN.remove(game);
		if(s == null)
			return;
		for(Map.Entry<PowerUp, BossBar> e : s.bars.entrySet())
			hideAll(e.getValue(), s.viewers.getOrDefault(e.getKey(), Set.of()));
		for(UUID id : s.sent.keySet())
		{
			Player pl = org.bukkit.Bukkit.getPlayer(id);
			if(pl != null && modded(pl))
				send(pl, Map.of(), Map.of(), 0);
		}
	}

	/** The power-ups running in this game: {id, the tick it ends, its length}, by id; those that have ended are left out. */
	public static List<long[]> running(Game game)
	{
		long now = org.bukkit.Bukkit.getCurrentTick();
		List<long[]> out = new java.util.ArrayList<>();
		for(long[] r : RUNNING.getOrDefault(game, List.of()))
			if(r[1] > now)
				out.add(r);
		return out;
	}

	private static void hideAll(BossBar bar, Set<UUID> viewers)
	{
		for(UUID id : viewers)
		{
			Player pl = org.bukkit.Bukkit.getPlayer(id);
			if(pl != null)
				pl.hideBossBar(bar);
		}
		viewers.clear();
	}

	private static void send(Player player, Map<PowerUp, Long> endsAt, Map<PowerUp, Integer> lengths, long now)
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		int n = 0;
		for(PowerUp p : endsAt.keySet())
			if(id(p) != 0)
				n++;
		varInt(out, n * 3); // (read by the mod as one list of VarInts: id, ticks left, length for each)
		for(Map.Entry<PowerUp, Long> e : endsAt.entrySet())
		{
			if(id(e.getKey()) == 0)
				continue;
			varInt(out, id(e.getKey()));
			varInt(out, (int) Math.max(0, e.getValue() - now));
			varInt(out, lengths.getOrDefault(e.getKey(), 600));
		}
		player.sendPluginMessage(COMZombies.getPlugin(), CHANNEL, out.toByteArray());
	}

	private static void varInt(ByteArrayOutputStream out, int value)
	{
		while((value & ~0x7F) != 0)
		{
			out.write((value & 0x7F) | 0x80);
			value >>>= 7;
		}
		out.write(value);
	}
}
