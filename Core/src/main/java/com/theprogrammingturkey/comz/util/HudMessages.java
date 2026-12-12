package com.theprogrammingturkey.comz.util;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.economy.PointManager;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The player panel the tactical client mod draws in the bottom-right corner (Black Ops zombies style): the player's own
 * points and every teammate's in the same game. Sent on channel tacticalmovement:hud whenever it changes (checked every
 * tick) and again once a second to stay in step; an "inactive" message hides the panel when the player is no longer in a
 * game. The mod reads its own health itself.
 * <p>
 * Wire format: active byte (1 in a game, 0 not), own points VarInt, teammate count VarInt, then per teammate (in join
 * order): UUID as two big-endian longs, name as VarInt byte length + UTF-8, points VarInt, state byte (0 playing,
 * 1 downed, 2 dead).
 */
public final class HudMessages
{
	public static final String CHANNEL = "tacticalmovement:hud";
	private static final byte[] INACTIVE = {0, 0, 0};
	/** What each player with the mod was last sent. */
	private static final Map<UUID, byte[]> sent = new HashMap<>();
	private static int ticks;

	private HudMessages()
	{
	}

	public static void start(Plugin plugin)
	{
		plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
		Bukkit.getScheduler().runTaskTimer(plugin, HudMessages::tick, 40L, 2L);
	}

	private static void tick()
	{
		boolean resync = ++ticks % 10 == 0;
		for(Player player : Bukkit.getOnlinePlayers())
		{
			if(!com.theprogrammingturkey.comz.util.ModChannels.has(player, CHANNEL))
				continue;
			byte[] data = build(player);
			byte[] last = sent.get(player.getUniqueId());
			boolean inactive = data == INACTIVE;
			if(inactive ? (last != null && last != INACTIVE) : (resync || last == null || !Arrays.equals(last, data)))
			{
				player.sendPluginMessage(COMZombies.getPlugin(), CHANNEL, data);
				sent.put(player.getUniqueId(), data);
			}
		}
		if(resync)
			sent.keySet().removeIf(id -> Bukkit.getPlayer(id) == null);
	}

	/** The player's panel, or INACTIVE when they are not playing in a running game. */
	private static byte[] build(Player player)
	{
		if(!GameManager.INSTANCE.isPlayerInGame(player))
			return INACTIVE;
		Game game = GameManager.INSTANCE.getGame(player);
		if(game == null || game.getStatus() != Game.GameStatus.INGAME || !game.isPlayerPlaying(player))
			return INACTIVE;
		List<Player> players = game.getPlayersInGame();
		ByteArrayOutputStream out = new ByteArrayOutputStream(64);
		out.write(1);
		varInt(out, PointManager.INSTANCE.getPlayersPoints(player));
		varInt(out, players.size() - (players.contains(player) ? 1 : 0));
		for(Player mate : players)
		{
			if(mate.equals(player))
				continue;
			UUID id = mate.getUniqueId();
			writeLong(out, id.getMostSignificantBits());
			writeLong(out, id.getLeastSignificantBits());
			byte[] name = mate.getName().getBytes(StandardCharsets.UTF_8);
			varInt(out, name.length);
			out.write(name, 0, name.length);
			varInt(out, PointManager.INSTANCE.getPlayersPoints(mate));
			out.write(game.isPlayerDeath(mate) ? 2 : game.isPlayerDowned(mate) ? 1 : 0);
		}
		return out.toByteArray();
	}

	private static void writeLong(ByteArrayOutputStream out, long value)
	{
		for(int shift = 56; shift >= 0; shift -= 8)
			out.write((int) (value >>> shift) & 0xFF);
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
