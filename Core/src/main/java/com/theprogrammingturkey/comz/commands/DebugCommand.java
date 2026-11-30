package com.theprogrammingturkey.comz.commands;

import com.theprogrammingturkey.comz.economy.PointManager;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.util.COMZPermission;
import com.theprogrammingturkey.comz.util.Colors;
import com.theprogrammingturkey.comz.game.features.PowerUp;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class DebugCommand extends SubCommand
{
	public DebugCommand(COMZPermission permission)
	{
		super(permission);
	}
	
	@Override
	public boolean onCommand(Player player, String[] args)
	{
		if(!COMZPermission.DEBUG.hasPerm(player))
			return true;

		// /zombies debug zombies: what each arena mob's AI is doing, shown only to you (works in any game)
		if(args.length > 1 && args[1].equalsIgnoreCase("zombies"))
		{
			boolean on = com.theprogrammingturkey.comz.game.ZombieDebug.toggle(player);
			player.sendRawMessage(on ? "§a" + "Zombie AI debug on: labels show each zombie's job, particles its route "
					+ "(green walk, yellow jump, blue drop, white goal, red no progress)." : Colors.GRAY + "Zombie AI debug off.");
			return true;
		}

		// /zombies debug zombie [screamer|giant|soldier]: a zombie of that kind 3 blocks in front of you, in a game that is running
		if(args.length > 1 && (args[1].equalsIgnoreCase("zombie") || args[1].equalsIgnoreCase("special")))
		{
			Game in = GameManager.INSTANCE.getGame(player);
			if(in == null || in.getStatus() != Game.GameStatus.INGAME)
			{
				player.sendRawMessage(Colors.RED + "Join a game that has started first.");
				return true;
			}
			String kind = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
			if(!kind.isEmpty() && !kind.equals("normal") && !com.theprogrammingturkey.comz.game.SpecialZombies.ALL.contains(kind))
			{
				player.sendRawMessage(Colors.RED + "Usage: /z debug zombie [" + String.join("|", com.theprogrammingturkey.comz.game.SpecialZombies.ALL) + "|normal]");
				return true;
			}
			org.bukkit.util.Vector ahead = player.getLocation().getDirection().setY(0);
			if(ahead.lengthSquared() < 1.0E-4)
				ahead = new org.bukkit.util.Vector(0, 0, 1);
			Location at = player.getLocation().add(ahead.normalize().multiply(3));
			at.setY(player.getLocation().getBlockY());
			in.spawnManager.spawnDebug(at, kind.equals("normal") ? "" : kind);
			player.sendRawMessage(Colors.GREEN + "Spawned " + (kind.isEmpty() || kind.equals("normal") ? "a zombie" : "a " + kind) + ".");
			return true;
		}

		// /zombies debug powerup <type|all>: drops power-ups in front of you, in a game that is running
		if(args.length > 1 && (args[1].equalsIgnoreCase("powerup") || args[1].equalsIgnoreCase("pu")))
		{
			Game in = GameManager.INSTANCE.getGame(player);
			if(in == null || in.getStatus() != Game.GameStatus.INGAME)
			{
				player.sendRawMessage(Colors.RED + "Join a game that has started first (power-ups only exist while one runs).");
				return true;
			}
			List<PowerUp> kinds = new ArrayList<>();
			String which = args.length > 2 ? args[2].toUpperCase(Locale.ROOT).replace('-', '_') : "";
			for(PowerUp p : PowerUp.values())
				if(p != PowerUp.NONE && (which.equals("ALL") || p.name().equals(which) || p.name().replace("_", "").equals(which)))
					kinds.add(p);
			if(kinds.isEmpty())
			{
				player.sendRawMessage(Colors.RED + "Usage: /z debug powerup <" + String.join("|", names()) + "|all>");
				return true;
			}
			// In a row across in front of you, 2.5 blocks out
			Location eye = player.getLocation();
			org.bukkit.util.Vector ahead = eye.getDirection().setY(0);
			if(ahead.lengthSquared() < 1.0E-4)
				ahead = new org.bukkit.util.Vector(0, 0, 1);
			ahead.normalize();
			org.bukkit.util.Vector side = new org.bukkit.util.Vector(-ahead.getZ(), 0, ahead.getX());
			for(int i = 0; i < kinds.size(); i++)
			{
				double off = (i - (kinds.size() - 1) / 2.0) * 1.8;
				Location at = eye.clone().add(ahead.clone().multiply(2.5)).add(side.clone().multiply(off));
				in.powerUpManager.dropPowerUp(at, kinds.get(i));
			}
			player.sendRawMessage(Colors.GREEN + "Dropped " + kinds.size() + " power-up(s).");
			return true;
		}

		Game game = GameManager.INSTANCE.getGame(player);
		if(game != null)
		{
			if(args.length > 1)
			{
				if(args[1].equalsIgnoreCase("status"))
				{
					game.setDebugMode(true);
					player.sendRawMessage(Colors.DARK_GREEN + "===== " + Colors.RED + "INFO" + Colors.DARK_GREEN + " =====");
					player.sendRawMessage("Status: " + game.getStatus());
					player.sendRawMessage("Zombies Alive: " + game.spawnManager.getZombiesAlive());
					player.sendRawMessage("Zombies Round Info: " + game.spawnManager.getMobsSpawned() + "/" + game.spawnManager.getMobsToSpawn());
					player.sendRawMessage("Power: " + game.isPowered());
					player.sendRawMessage("Created: " + game.isCreated());
					player.sendRawMessage("Double Points: " + game.isDoublePoints());
					player.sendRawMessage("Fire Sale: " + game.isFireSale());
					player.sendRawMessage("Insta Kill: " + game.isInstaKill());
				}
			}
			else
			{
				if(!game.getDebugMode())
					PointManager.INSTANCE.addPoints(player, 100000);
				game.setDebugMode(!game.getDebugMode());
			}
		}
		return true;
	}

	private static List<String> names()
	{
		List<String> out = new ArrayList<>();
		for(PowerUp p : PowerUp.values())
			if(p != PowerUp.NONE)
				out.add(p.name().toLowerCase(Locale.ROOT));
		return out;
	}

	@Override
	public List<String> onTabComplete(Player player, String[] args)
	{
		List<String> out = new ArrayList<>();
		if(args.length == 2)
		{
			for(String s : List.of("zombies", "status", "powerup", "zombie"))
				if(s.startsWith(args[1].toLowerCase(Locale.ROOT)))
					out.add(s);
		}
		else if(args.length == 3 && (args[1].equalsIgnoreCase("zombie") || args[1].equalsIgnoreCase("special")))
		{
			List<String> all = new ArrayList<>(com.theprogrammingturkey.comz.game.SpecialZombies.ALL);
			all.add("normal");
			for(String s : all)
				if(s.startsWith(args[2].toLowerCase(Locale.ROOT)))
					out.add(s);
		}
		else if(args.length == 3 && (args[1].equalsIgnoreCase("powerup") || args[1].equalsIgnoreCase("pu")))
		{
			List<String> all = names();
			all.add("all");
			for(String s : all)
				if(s.startsWith(args[2].toLowerCase(Locale.ROOT)))
					out.add(s);
		}
		return out;
	}
}
