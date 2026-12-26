package com.theprogrammingturkey.comz.game.managers;

import com.theprogrammingturkey.comz.config.ConfigManager;
import com.theprogrammingturkey.comz.economy.PointManager;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.game.features.PerkType;
import com.theprogrammingturkey.comz.game.signs.SignRegistry;
import com.theprogrammingturkey.comz.util.Colors;
import com.theprogrammingturkey.comz.util.CommandUtil;
import com.theprogrammingturkey.comz.util.ModChannels;
import com.theprogrammingturkey.comz.util.Reach;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class PerkManager
{
	private final Map<Player, List<PerkType>> playersPerks = new HashMap<>();

	// Each match owns a PerkManager. Keep claims across deaths, purchases and reconnects.
	private record Claim(UUID player, UUID world, int x, int y, int z) {}
	private final Set<Claim> claimed = new HashSet<>();

	static boolean searching(boolean modded, int stance, boolean sneak)
	{
		// MZMovementPlugin publishes 1 for prone. Diving and being downed also look like swimming.
		return modded ? stance == 1 : sneak;
	}

	boolean firstClaim(UUID player, UUID world, int x, int y, int z)
	{
		return claimed.add(new Claim(player, world, x, y, z));
	}

	public void checkMachineBonus(Game game, Player player, double radius)
	{
		if(player.isDead() || game.isPlayerDeath(player) || game.isPlayerDowned(player))
			return;
		boolean modded = ModChannels.has(player, "tacticalmovement:movement_state")
				|| ModChannels.has(player, "tacticalmovement:stamina")
				|| ModChannels.has(player, "tacticalmovement:hud");
		var stance = player.getMetadata("tacticalmovement_stance");
		if(!searching(modded, stance.isEmpty() ? 0 : stance.get(0).asInt(), player.getCurrentInput().isSneak()))
			return;

		for(Location at : SignRegistry.INSTANCE.findByType("perk"))
		{
			if(Reach.gapSquared(player, at) > radius * radius || GameManager.INSTANCE.getGame(at) != game)
				continue;
			if(firstClaim(player.getUniqueId(), at.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ()))
			{
				PointManager.INSTANCE.addPoints(player, 10);
				PointManager.INSTANCE.notifyPlayer(player);
			}
		}
	}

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
		claimed.clear();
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
