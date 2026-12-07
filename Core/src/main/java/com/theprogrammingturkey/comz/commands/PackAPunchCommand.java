package com.theprogrammingturkey.comz.commands;

import com.theprogrammingturkey.comz.game.ArenaInstances;
import com.theprogrammingturkey.comz.game.PapMachines;
import com.theprogrammingturkey.comz.game.signs.SignRegistry;
import com.theprogrammingturkey.comz.util.COMZPermission;
import com.theprogrammingturkey.comz.util.Colors;
import com.theprogrammingturkey.comz.util.CommandUtil;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/**
 * The Pack-a-Punch machine the player is looking at (or else the nearest, within 6 blocks). A machine is made by placing
 * two enchanting tables side by side in an arena being edited (see PapMachines).
 * <pre>
 * /zombies pap                  its price and which way it faces
 * /zombies pap price <points>   changes its price
 * /zombies pap turn             turns it round (its front to the other side)
 * /zombies pap remove           takes it away (the tables stay, as plain enchanting tables)
 * </pre>
 */
public class PackAPunchCommand extends SubCommand
{
	public PackAPunchCommand(COMZPermission permission)
	{
		super(permission);
	}

	@Override
	public boolean onCommand(Player player, String[] args)
	{
		if(!COMZPermission.EDIT_ARENA.hasPerm(player))
		{
			CommandUtil.noPermission(player, "edit arenas");
			return true;
		}
		String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
		if(!action.isEmpty() && !List.of("price", "turn", "remove").contains(action))
		{
			usage(player);
			return true;
		}
		Location key = PapMachines.target(player);
		if(key == null)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "No Pack-a-Punch machine here. Look at one, or stand next to it. "
					+ Colors.GRAY + "(To make one, place two enchanting tables side by side in an arena you are editing.)");
			return true;
		}
		if(!action.isEmpty() && ArenaInstances.INSTANCE.isInstanceWorld(key.getWorld()))
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "This is a copy of the arena for a match: change the machine in the arena itself.");
			return true;
		}
		SignRegistry.Entry entry = SignRegistry.INSTANCE.get(key);
		String where = key.getBlockX() + " " + key.getBlockY() + " " + key.getBlockZ();
		switch(action)
		{
			case "price" ->
			{
				int price;
				try
				{
					price = args.length > 2 ? Integer.parseInt(args[2]) : -1;
				}
				catch(NumberFormatException e)
				{
					price = -1;
				}
				if(price < 0 || price > 1_000_000)
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "Usage: /z pap price <points> (0 to 1000000)");
					return true;
				}
				PapMachines.setPrice(key, price);
				CommandUtil.sendMessageToPlayer(player, Colors.GREEN + "This Pack-a-Punch now costs " + price + " points.");
			}
			case "turn" ->
			{
				String facing = PapMachines.turn(key);
				CommandUtil.sendMessageToPlayer(player, Colors.GREEN + "Turned round: it faces " + facing + " now.");
			}
			case "remove" ->
			{
				PapMachines.remove(key);
				CommandUtil.sendMessageToPlayer(player, Colors.YELLOW + "Pack-a-Punch removed. The tables are plain enchanting tables again.");
			}
			default -> CommandUtil.sendMessageToPlayer(player, Colors.GOLD + "Pack-a-Punch at " + where + ": " + Colors.WHITE
					+ entry.data.getOrDefault("price", "?") + " points" + Colors.GRAY + ", facing " + entry.data.getOrDefault("facing", "?")
					+ ". /z pap price <points>, /z pap turn, /z pap remove");
		}
		return true;
	}

	private void usage(Player player)
	{
		CommandUtil.sendMessageToPlayer(player, Colors.RED + "Usage: /z pap [price <points> | turn | remove] (looking at the machine)");
	}

	@Override
	public List<String> onTabComplete(Player player, String[] args)
	{
		if(args.length == 2)
			return List.of("price", "turn", "remove");
		return List.of();
	}
}
