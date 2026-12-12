package com.theprogrammingturkey.comz.game.signs;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.economy.PointManager;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.game.features.PerkType;
import com.theprogrammingturkey.comz.util.CommandUtil;
import com.theprogrammingturkey.comz.util.Colors;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.Map;

public class TeleporterSign implements IGameSign
{
	@Override
	public String getType()
	{
		return "teleporter";
	}

	@Override
	public Map<String, String> parse(Game game, Player player, String[] lines) throws SignParseException
	{
		String teleporterName = null;
		for(String name : game.teleporterManager.getTeleporters().keySet())
			if(name.equalsIgnoreCase(lines[2]))
				teleporterName = name;

		if(teleporterName == null)
			throw new SignParseException(Colors.RED + "" + Colors.BOLD + "No such", Colors.RED + "" + Colors.BOLD + "teleporter!");

		String cost = lines[3];
		if(!cost.matches("[0-9]{1,6}"))
			cost = "500";

		Map<String, String> data = new HashMap<>();
		data.put("teleporter", teleporterName);
		data.put("price", cost);
		// Line 2 "pad" (or "teleporter pad" / "link teleporter"): has to be linked at the mainframe before it works
		String kind = lines[1] == null ? "" : lines[1].trim().toLowerCase();
		if(kind.equals("pad") || kind.equals("teleporter pad") || kind.equals("link teleporter") || kind.equals("linked teleporter"))
			data.put("link", "true");
		return data;
	}

	@Override
	public void onInteract(Game game, Player player, Location location, Map<String, String> data)
	{
		if(GameManager.INSTANCE.isPlayerInGame(player))
		{
			Location destination = null;
			for(Map.Entry<String, Location> teleporter : game.teleporterManager.getTeleporters().entrySet())
				if(teleporter.getKey().equalsIgnoreCase(data.get("teleporter")))
					destination = teleporter.getValue();

			if(destination != null)
			{
				if(game.hasPower() && !game.isPowered())
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "You must turn on the power first!");
					PerkType.noPower(player);
					return;
				}

				if("true".equals(data.get("link")) && !com.theprogrammingturkey.comz.game.TeleporterLinks.isLinked(game, location))
				{
					com.theprogrammingturkey.comz.game.TeleporterLinks.activate(game, player, location);
					return;
				}

				long wait = cooldownLeft(location);
				if(wait > 0)
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "The teleporter is cooling down (" + wait + "s).");
					return;
				}

				int points = Integer.parseInt(data.get("price"));
				if(PointManager.INSTANCE.canBuy(player, points))
				{
					player.teleport(destination);
					startCooldown(location);
					player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 30, 30));

					for(int i = 0; i < 50; i++)
					{
						Location loc = player.getLocation();
						player.getWorld().spawnParticle(Particle.WITCH, loc.getX(), loc.getY(), loc.getZ(), 1, COMZombies.rand.nextFloat(), COMZombies.rand.nextFloat(), COMZombies.rand.nextFloat(), 1);
					}
					PointManager.INSTANCE.takePoints(player, points);
					PointManager.INSTANCE.notifyPlayer(player);
				}
				else
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "You don't have enough points!");
					com.theprogrammingturkey.comz.util.MzSounds.cantBuy(player);
				}
			}
			else
			{
				CommandUtil.sendMessageToPlayer(player, Colors.RED + "This teleporter does not exist!");
			}
		}
	}

	private static final Map<String, Long> COOLDOWNS = new HashMap<>();

	/** Seconds until this teleporter sign can be used again (config.gameSettings.teleporterCooldown, 0 = none). */
	public static long cooldownLeft(Location sign)
	{
		Long until = COOLDOWNS.get(sign.getWorld().getName() + ":" + com.theprogrammingturkey.comz.game.TeleporterLinks.key(sign));
		return until == null ? 0 : Math.max(0, (until - System.currentTimeMillis() + 999) / 1000);
	}

	private static void startCooldown(Location sign)
	{
		int seconds = COMZombies.getPlugin().getConfig().getInt("config.gameSettings.teleporterCooldown", 0);
		if(seconds > 0)
		{
			COOLDOWNS.values().removeIf(t -> t < System.currentTimeMillis()); // (expired ones would pile up, one per teleporter)
			COOLDOWNS.put(sign.getWorld().getName() + ":" + com.theprogrammingturkey.comz.game.TeleporterLinks.key(sign), System.currentTimeMillis() + seconds * 1000L);
		}
	}

	@Override
	public String[] getText(Map<String, String> data)
	{
		return SignText.render(getType(), data);
	}

	@Override
	public boolean requiresGame()
	{
		return true;
	}
}
