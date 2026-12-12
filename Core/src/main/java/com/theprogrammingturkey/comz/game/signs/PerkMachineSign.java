package com.theprogrammingturkey.comz.game.signs;

import org.bukkit.Bukkit;
import com.theprogrammingturkey.comz.util.Colors;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import com.theprogrammingturkey.comz.economy.PointManager;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.features.PerkType;
import com.theprogrammingturkey.comz.listeners.customEvents.PlayerPerkPurchaseEvent;
import com.theprogrammingturkey.comz.util.CommandUtil;

import java.util.HashMap;
import java.util.Map;

public class PerkMachineSign implements IGameSign
{
	@Override
	public String getType()
	{
		return "perk";
	}

	@Override
	public Map<String, String> parse(Game game, Player player, String[] lines) throws SignParseException
	{
		PerkType type = PerkType.getPerkType(lines[2]);
		if(type == null)
			throw new SignParseException(Colors.RED + "" + Colors.BOLD + "No such", Colors.RED + "" + Colors.BOLD + "perk!");

		String cost = lines[3];
		if(!cost.matches("[0-9]{1,5}"))
		{
			if(player != null)
				CommandUtil.sendMessageToPlayer(player, cost + " is not a valid amount!");
			cost = "2000";
		}

		Map<String, String> data = new HashMap<>();
		data.put("perk", type.toString().toLowerCase());
		data.put("price", cost);
		return data;
	}

	@Override
	public void onInteract(Game game, Player player, Location location, Map<String, String> data)
	{
		PerkType perk = PerkType.getPerkType(data.get("perk"));
		if(game.hasPower() && !game.isPowered())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "You must turn on the power first!");
			PerkType.noPower(player);
			return;
		}

		if(perk == null)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "An error occurred when trying to buy this perk! Please leave the game and contact an admin.");
			return;
		}

		int playerPoints = PointManager.INSTANCE.getPlayersPoints(player);
		int cost = Integer.parseInt(data.get("price"));

		if(playerPoints < cost)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "You do not have enough points to buy this!");
			com.theprogrammingturkey.comz.util.MzSounds.cantBuy(player);
			return;
		}

		if(perk == PerkType.DER_WUNDERFIZZ)
		{
			perk = game.perkManager.getRandomPerk(player);
			if(perk == null)
			{
				player.sendMessage(Colors.RED + "You already have all the perks!");
				return;
			}
		}

		if(!game.perkManager.addPerk(player, perk))
			return;

		Bukkit.getPluginManager().callEvent(new PlayerPerkPurchaseEvent(player, perk));
		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "You now have " + perk.toString().toLowerCase() + "!");
		int slot = game.perkManager.getAvailablePerkSlot(player);
		final PerkType drunk = perk;
		com.theprogrammingturkey.comz.game.features.PerkDrink.drink(player, perk, () ->
		{
			// (lost in the meantime, e.g. went down mid-drink: nothing to give)
			if(!game.perkManager.getPlayersPerks(player).contains(drunk))
				return;
			drunk.initialEffect(player, drunk, slot);
			if(drunk.equals(PerkType.STAMIN_UP))
				player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, Integer.MAX_VALUE, 1));
		});

		PointManager.INSTANCE.takePoints(player, cost);
		PointManager.INSTANCE.notifyPlayer(player);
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
