package com.theprogrammingturkey.comz.game.managers;

import com.theprogrammingturkey.comz.config.ConfigManager;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.features.PerkType;
import com.theprogrammingturkey.comz.util.CommandUtil;

import com.theprogrammingturkey.comz.util.Colors;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PerkManager
{
	private final Map<Player, List<PerkType>> playersPerks = new HashMap<>();

	public void removePerkEffect(Player player, PerkType effect)
	{
		List<PerkType> perks = playersPerks.get(player);
		if(perks != null && perks.contains(effect))
		{
			perks.remove(effect);
			PerkType perk = PerkType.DEADSHOT_DAIQ;
			ItemStack stack = new ItemStack(perk.getPerkItem(effect));
			player.getInventory().remove(stack);
		}
	}

	public List<PerkType> getPlayersPerks(Player player)
	{
		return playersPerks.computeIfAbsent(player, k -> new ArrayList<>());
	}

	public boolean hasPerk(Player player, PerkType type)
	{
		List<PerkType> perks = playersPerks.get(player);
		return perks != null && perks.contains(type);
	}

	public boolean addPerk(Player player, PerkType type)
	{
		List<PerkType> playerPerks = playersPerks.computeIfAbsent(player, k -> new ArrayList<>());

		if(playerPerks.contains(type))
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "You already have " + type + "!");
			return false;
		}

		if(playerPerks.size() >= ConfigManager.getMainConfig().maxPerks)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "You can only have " + ConfigManager.getMainConfig().maxPerks + " perks!");
			return false;
		}
		playerPerks.add(type);
		playersPerks.put(player, playerPerks);
		return true;
	}

	public PerkType getRandomPerk(Player player)
	{
		List<PerkType> current = getPlayersPerks(player);
		return PerkType.getRandomPerk(current);
	}

	public int getAvailablePerkSlot(Player player)
	{
		for(int i = 4; i <= 7; i++)
			if(player.getInventory().getItem(i) == null)
				return i;
		return 4;
	}

	public void clearPerks()
	{
		playersPerks.clear();
	}

	public void clearPlayersPerks(Player player)
	{
		playersPerks.remove(player);
		for(int i = 4; i <= 7; i++)
			player.getInventory().clear(i);
	}

	public static void givePerk(Game game, Player player, PerkType perk)
	{
		if(!game.perkManager.addPerk(player, perk))
			return;
		int slot = game.perkManager.getAvailablePerkSlot(player);
		com.theprogrammingturkey.comz.game.features.PerkDrink.drink(player, perk, () ->
		{
			if(!game.perkManager.getPlayersPerks(player).contains(perk))
				return;
			perk.initialEffect(player, perk, slot);
			if(perk.equals(PerkType.STAMIN_UP))
				player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, Integer.MAX_VALUE, 1));
		});
	}
}
