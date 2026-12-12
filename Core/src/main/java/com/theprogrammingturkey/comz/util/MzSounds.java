package com.theprogrammingturkey.comz.util;

import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

/** The custom resource-pack sounds (mz:*). Clients without the pack simply hear nothing. */
public final class MzSounds
{
	private MzSounds()
	{
	}

	/** The cash register style sound for a purchase: only the buyer hears it. */
	public static void purchase(Player player)
	{
		player.playSound(player.getLocation(), "mz:purchase", SoundCategory.PLAYERS, 1f, 1f);
	}

	/** Buying a gun (or its ammo) off the wall: a till's ka-ching, the gun taken down and racked, a low hum. Only the buyer. */
	public static void wallBuy(Player player)
	{
		player.playSound(player.getLocation(), "mz:wallbuy", SoundCategory.PLAYERS, 1f, 1f);
	}

	/** Trying to buy something without the points for it, or without the power on: a dull denial. Only the buyer. */
	public static void cantBuy(Player player)
	{
		player.playSound(player.getLocation(), "mz:cant_buy", SoundCategory.PLAYERS, 1f, 1f);
	}
}
