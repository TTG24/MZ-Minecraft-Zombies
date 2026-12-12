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
		purchase(player, 1f);
	}

	/** The purchase sound, quieter (a door: under the door's own sound, mz:door_open, which plays at the same moment). */
	public static void purchase(Player player, float volume)
	{
		player.playSound(player.getLocation(), "mz:purchase", SoundCategory.PLAYERS, volume, 1f);
	}

	/** How loud the purchase sound is for a door: half, so the door clearing away (as loud, and as long) is heard over it. */
	public static final float DOOR_PURCHASE_VOLUME = 0.5f;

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
