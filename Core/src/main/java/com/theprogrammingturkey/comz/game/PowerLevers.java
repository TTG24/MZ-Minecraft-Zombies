package com.theprogrammingturkey.comz.game;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.signs.GameSigns;
import com.theprogrammingturkey.comz.game.signs.SignRegistry;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Switch;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Levers by a power switch (within gameSettings.powerLeverRange blocks of a power sign, hidden or not) belong to it:
 * <ul>
 * <li>When the power comes on they are thrown: each flipped to its other position (a lever built up, as a wall lever
 * that is on is, goes down), with a heavy clunk. Redstone wired to them follows, as if a player had pulled them.</li>
 * <li>Right-clicking one in a match turns the power on, the same as the switch; players can't flip them by hand.</li>
 * <li>When the match ends (the power goes off) each goes back to how it was built.</li>
 * </ul>
 */
public final class PowerLevers implements Listener
{
	/** The levers thrown in each match, with whether each was powered as built. */
	private static final Map<Game, Map<Location, Boolean>> THROWN = new HashMap<>();

	/** How far from a power sign a lever counts (blocks each way; 0: only one where the sign is); below 0, none do. */
	private static int range()
	{
		return COMZombies.getPlugin().getConfig().getInt("config.gameSettings.powerLeverRange", 3);
	}

	/** The game's power signs (where they are saved: hidden ones too). */
	private static List<Location> signs(Game game)
	{
		List<Location> out = new ArrayList<>();
		for(Location loc : SignRegistry.INSTANCE.findByType("power"))
			if(GameManager.INSTANCE.getGame(loc) == game)
				out.add(loc);
		return out;
	}

	/** The levers within range of the game's power signs, and of `at` (the switch that was used; may be null). */
	private static Set<Location> levers(Game game, Location at)
	{
		List<Location> around = signs(game);
		if(at != null)
			around.add(at);
		int r = range();
		Set<Location> out = new LinkedHashSet<>();
		if(r < 0)
			return out;
		for(Location c : around)
		{
			World w = c.getWorld();
			if(w == null)
				continue;
			for(int dx = -r; dx <= r; dx++)
				for(int dy = -r; dy <= r; dy++)
					for(int dz = -r; dz <= r; dz++)
					{
						Block b = w.getBlockAt(c.getBlockX() + dx, c.getBlockY() + dy, c.getBlockZ() + dz);
						if(b.getType() == Material.LEVER)
							out.add(b.getLocation());
					}
		}
		return out;
	}

	/** The game's power sign that a block is within range of, or null. */
	private static Location signNear(Game game, Location block)
	{
		int r = range();
		if(r < 0)
			return null;
		for(Location s : signs(game))
			if(s.getWorld() != null && s.getWorld().equals(block.getWorld()) && Math.abs(s.getBlockX() - block.getBlockX()) <= r
					&& Math.abs(s.getBlockY() - block.getBlockY()) <= r && Math.abs(s.getBlockZ() - block.getBlockZ()) <= r)
				return s;
		return null;
	}

	/** The power came on (at the switch `at`, or null): every lever by a power switch is thrown. */
	public static void pull(Game game, Location at)
	{
		Map<Location, Boolean> thrown = THROWN.computeIfAbsent(game, g -> new HashMap<>());
		for(Location loc : levers(game, at))
		{
			if(thrown.containsKey(loc))
				continue;
			Block b = loc.getBlock();
			if(!(b.getBlockData() instanceof Switch lever))
				continue;
			thrown.put(loc, lever.isPowered());
			lever.setPowered(!lever.isPowered());
			b.setBlockData(lever, true);
			loc.getWorld().playSound(loc.clone().add(0.5, 0.5, 0.5), Sound.BLOCK_LEVER_CLICK, SoundCategory.BLOCKS, 1.0f, 0.5f);
		}
	}

	/** The power went off (the match is over): every lever thrown goes back as it was built. */
	public static void reset(Game game)
	{
		Map<Location, Boolean> thrown = THROWN.remove(game);
		if(thrown == null)
			return;
		for(Map.Entry<Location, Boolean> e : thrown.entrySet())
		{
			Location loc = e.getKey();
			if(loc.getWorld() == null || Bukkit.getWorld(loc.getWorld().getUID()) == null)
				continue;
			Block b = loc.getBlock();
			if(b.getBlockData() instanceof Switch lever && lever.isPowered() != e.getValue())
			{
				lever.setPowered(e.getValue());
				b.setBlockData(lever, true);
			}
		}
	}

	/** In a match, a lever by the power switch is the switch: it turns the power on, and isn't flipped by hand. */
	@EventHandler(priority = EventPriority.HIGH)
	public void onLever(PlayerInteractEvent event)
	{
		Block b = event.getClickedBlock();
		if(b == null || b.getType() != Material.LEVER || event.getAction() != Action.RIGHT_CLICK_BLOCK)
			return;
		Game game = GameManager.INSTANCE.getGame(event.getPlayer());
		if(game == null || !game.hasPower())
			return;
		Location sign = signNear(game, b.getLocation());
		if(sign == null)
			return;
		event.setCancelled(true);
		if(event.getHand() != EquipmentSlot.HAND || game.getStatus() != Game.GameStatus.INGAME)
			return;
		SignRegistry.Entry entry = SignRegistry.INSTANCE.get(sign);
		GameSigns.POWER.onInteract(game, event.getPlayer(), sign, entry != null ? entry.data : Map.of());
	}
}
