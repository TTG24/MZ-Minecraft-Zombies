package com.theprogrammingturkey.comz.game.bus;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.util.COMZPermission;
import com.theprogrammingturkey.comz.util.Colors;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * The bus route tool (/z bus tool): an arena's route laid out by clicking. Left-click: a point, right-click: a stop, both
 * after the last point; shift and left-click: the nearest point or stop goes. Where it's aimed: on top of the block
 * looked at (within 64 blocks), or where the player stands looking at nothing. It breaks no blocks. Held, it draws the
 * route.
 */
public final class BusTool implements Listener
{
	private static NamespacedKey key;
	/** When each player last used it (a click can come as two events). */
	private static final Map<UUID, Long> LAST = new HashMap<>();
	/** Draws a route for a player: BusCommand's. */
	private static BiConsumer<Player, Game> drawer;

	public static void start(COMZombies plugin, BiConsumer<Player, Game> draw)
	{
		key = new NamespacedKey(plugin, "bus_tool");
		drawer = draw;
		COMZombies.scheduleTask(10, 10, () ->
		{
			for(Player p : plugin.getServer().getOnlinePlayers())
			{
				Game game = arenaOf(p.getInventory().getItemInMainHand());
				if(game != null && drawer != null)
					drawer.accept(p, game);
			}
		});
	}

	/** The tool for an arena's route. */
	public static ItemStack make(Game arena)
	{
		ItemStack stack = new ItemStack(Material.BLAZE_ROD);
		ItemMeta meta = stack.getItemMeta();
		meta.displayName(Colors.legacy(Colors.GOLD + "Bus Route Tool " + Colors.GRAY + "(" + arena.getName() + ")"));
		meta.lore(List.of(Colors.legacy(Colors.GRAY + "Left-click: a point (a bend)"),
				Colors.legacy(Colors.GRAY + "Right-click: a stop"),
				Colors.legacy(Colors.GRAY + "Shift + left-click: delete the nearest"),
				Colors.legacy(Colors.DARK_GRAY + "On the block you look at, after the last point")));
		meta.setEnchantmentGlintOverride(true);
		meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, arena.getName());
		stack.setItemMeta(meta);
		return stack;
	}

	/** The arena a tool is for, or null (not a tool, or its arena is gone). */
	static Game arenaOf(ItemStack stack)
	{
		if(key == null || stack == null || stack.getType() != Material.BLAZE_ROD || !stack.hasItemMeta())
			return null;
		String name = stack.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
		Game game = name == null ? null : GameManager.INSTANCE.getGame(name);
		return game == null || game.isInstance() ? null : game;
	}

	/** Where the tool points: on top of the block looked at, or the player's feet. */
	private static Location aim(Player p, Block clicked)
	{
		Block b = clicked != null ? clicked : p.getTargetBlockExact(64);
		if(b == null || b.getType().isAir())
			return p.getLocation();
		double top = 1;
		double maxY = -1;
		for(BoundingBox box : b.getCollisionShape().getBoundingBoxes())
			maxY = Math.max(maxY, box.getMaxY());
		if(maxY >= 0)
			top = maxY;
		return new Location(b.getWorld(), b.getX() + 0.5, b.getY() + top, b.getZ() + 0.5);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	public void onClick(PlayerInteractEvent event)
	{
		if(event.getHand() != EquipmentSlot.HAND)
			return;
		Player p = event.getPlayer();
		Game game = arenaOf(p.getInventory().getItemInMainHand());
		if(game == null)
			return;
		event.setCancelled(true);
		long now = System.currentTimeMillis();
		Long last = LAST.get(p.getUniqueId());
		if(last != null && now - last < 150)
			return;
		LAST.put(p.getUniqueId(), now);
		if(!COMZPermission.EDIT_ARENA.hasPerm(p))
		{
			say(p, Colors.RED + "You can't edit arenas.");
			return;
		}
		if(!p.getWorld().equals(game.getWorld()))
		{
			say(p, Colors.RED + "This tool is for " + game.getName() + ", in another world.");
			return;
		}
		Action a = event.getAction();
		boolean left = a == Action.LEFT_CLICK_AIR || a == Action.LEFT_CLICK_BLOCK;
		boolean right = a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK;
		if(!left && !right)
			return;
		Location at = aim(p, event.getClickedBlock());
		BusRoute route = game.busManager.getRoute();
		if(left && p.isSneaking())
		{
			int i = nearest(route, at, 8);
			if(i < 0)
			{
				say(p, Colors.RED + "No point or stop within 8 blocks of there.");
				return;
			}
			boolean stop = route.nodes.get(i).stop;
			route.nodes.remove(i);
			changed(p, game, Colors.YELLOW + (stop ? "Stop" : "Point") + " " + (i + 1) + " deleted", Sound.BLOCK_WOOD_BREAK);
			return;
		}
		if(game.arena.areMinAndMaxSet() && !game.arena.containsCopySelection(at))
		{
			say(p, Colors.RED + "That's outside " + game.getName() + "'s corners: the bus drives inside the arena.");
			return;
		}
		route.nodes.add(new BusRoute.Node(at.getX(), at.getY(), at.getZ(), right, ""));
		changed(p, game, Colors.GREEN + (right ? "Stop " + route.stops() : "Point") + " added as point " + route.nodes.size(),
				right ? Sound.BLOCK_NOTE_BLOCK_BELL : Sound.BLOCK_NOTE_BLOCK_HAT);
	}

	/** No breaking blocks with it (creative breaks them on a left-click). */
	@EventHandler(priority = EventPriority.LOWEST)
	public void onBreak(BlockBreakEvent event)
	{
		if(arenaOf(event.getPlayer().getInventory().getItemInMainHand()) != null)
			event.setCancelled(true);
	}

	private static int nearest(BusRoute route, Location at, double within)
	{
		int best = -1;
		double bestD = within * within;
		for(int i = 0; i < route.nodes.size(); i++)
		{
			BusRoute.Node n = route.nodes.get(i);
			double d = sq(n.x - at.getX()) + sq(n.y - at.getY()) + sq(n.z - at.getZ());
			if(d <= bestD)
			{
				bestD = d;
				best = i;
			}
		}
		return best;
	}

	private static double sq(double v)
	{
		return v * v;
	}

	/** Saved; a test bus running starts again on the new route; what changed on the action bar. */
	private static void changed(Player p, Game game, String what, Sound sound)
	{
		GameManager.INSTANCE.saveAllGames();
		BusRoute route = game.busManager.getRoute();
		String sum = Colors.GRAY + " (" + route.nodes.size() + " points, " + route.stops() + " stops"
				+ (route.nodes.size() < 3 ? ": needs 3 to drive" : route.stops() == 0 ? ": needs a stop" : "") + ")";
		say(p, what + sum);
		p.playSound(p.getLocation(), sound, SoundCategory.PLAYERS, 0.8f, 1.2f);
		if(Buses.test(game) != null)
		{
			Buses.toggleTest(game, route);
			if(route.usable())
				Buses.toggleTest(game, route);
		}
	}

	private static void say(Player p, String text)
	{
		p.sendActionBar(Colors.legacy(text));
	}
}
