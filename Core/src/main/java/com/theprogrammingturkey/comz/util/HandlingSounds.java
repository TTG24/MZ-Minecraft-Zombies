package com.theprogrammingturkey.comz.util;

import com.theprogrammingturkey.comz.COMZombies;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Each gun's own handling sounds (the guns pack's mzguns:handling.&lt;gun&gt;.&lt;sound&gt;) for players without the client
 * mod: the mod plays them in time with its animations (its GunSounds), so these are played the same way, at the same
 * moments, to everyone near who isn't listening on the mod's channel. Also each gun's own dry fire, for everyone.
 * <p>
 * The styles and magazines are the mod's (GunAnim.STYLES, GunFirstPerson.MAG): keep them in step.
 */
public final class HandlingSounds
{
	private enum Style
	{
		PISTOL, REVOLVER, SMG, RIFLE, BOLT, PUMP, DOUBLE, LMG
	}

	private static final Map<String, Style> STYLES = new HashMap<>();
	/** Guns with a magazine the mod draws (and charges after a reload, unless a pistol). */
	private static final Set<String> MAG = Set.of("m1911", "thompson", "mp40", "stg44", "gewehr43", "bar", "fg42", "type100", "ptrs41",
			"s12", "an94", "m16a1", "fal", "m8a1", "m14", "m27", "mtar", "smr", "type25", "hamr", "lsat", "rpd", "chicom", "mp5", "pdw57",
			"barrett", "dsr50", "svu", "wunderwaffe", "m1_carbine");
	/** How far the handling sounds carry (the pack's attenuation_distance for them). */
	private static final double RANGE = 16;

	static
	{
		put(Style.PISTOL, "m1911", "b23r", "five_seven", "kap40", "ray_gun");
		put(Style.REVOLVER, "executioner", "python");
		put(Style.SMG, "thompson", "mp40", "type100", "chicom", "mp5", "pdw57");
		put(Style.RIFLE, "stg44", "gewehr43", "fg42", "an94", "m16a1", "fal", "m8a1", "m14", "m27", "mtar", "smr", "type25",
				"m1_garand", "m1_carbine", "svu", "barrett", "m1216", "s12", "ptrs41");
		put(Style.BOLT, "kar98k", "springfield", "arisaka", "dsr50");
		put(Style.PUMP, "trench_gun", "r870");
		put(Style.DOUBLE, "double_barrel", "olympia", "sawed_off");
		put(Style.LMG, "bar", "hamr", "lsat", "rpd");
	}

	private HandlingSounds()
	{
	}

	private static void put(Style style, String... ids)
	{
		for(String id : ids)
			STYLES.put(id, style);
	}

	/** The gun's id from its item model (mzguns:kar98k, mzguns:kar98k_pap: kar98k), or null when it isn't a gun model. */
	public static String gunId(ItemStack stack)
	{
		if(stack == null || !stack.hasItemMeta())
			return null;
		ItemMeta meta = stack.getItemMeta();
		NamespacedKey model = meta.hasItemModel() ? meta.getItemModel() : null;
		if(model == null || !model.getNamespace().equals("mzguns"))
			return null;
		String id = model.getKey();
		return id.endsWith("_pap") ? id.substring(0, id.length() - 4) : id;
	}

	/** The gun in the player's hand clicks empty: its own dry fire, heard by everyone near (the shared click without one). */
	public static void dry(Player player)
	{
		String gun = gunId(player.getInventory().getItemInMainHand());
		Location at = player.getLocation().add(0, 1.2, 0);
		if(gun == null)
			player.getWorld().playSound(at, org.bukkit.Sound.UI_BUTTON_CLICK, 1, 1);
		else
			player.getWorld().playSound(at, "mzguns:handling." + gun + ".dry", SoundCategory.PLAYERS, 1f, 0.95f + COMZombies.rand.nextFloat() * 0.1f);
	}

	/** Only to this player (a reload with nothing left to load). */
	public static void dryFor(Player player)
	{
		String gun = gunId(player.getInventory().getItemInMainHand());
		if(gun == null)
			player.playSound(player.getLocation(), org.bukkit.Sound.UI_BUTTON_CLICK, 1, 1);
		else
			player.playSound(player.getLocation(), "mzguns:handling." + gun + ".dry", SoundCategory.PLAYERS, 1f, 1f);
	}

	/** What the mod's GunSounds plays for this animation (GunAnimMessages kind, lasting `ticks`), for the players without it. */
	static void mirror(Player holder, byte kind, long ticks)
	{
		String gun = gunId(holder.getInventory().getItemInMainHand());
		Style style = gun == null ? null : STYLES.getOrDefault(gun, Style.RIFLE);
		if(style == null || kind == GunAnimMessages.DRINK)
			return;
		float t = Math.max(1, ticks);
		if(kind == GunAnimMessages.SHOT)
		{
			// working the action between shots
			if(style == Style.BOLT)
			{
				at(holder, gun, t * 0.32F, "bolt_open");
				at(holder, gun, t * 0.8F, "bolt_close");
			}
			else if(style == Style.PUMP)
				at(holder, gun, t * 0.35F, "pump");
			return;
		}
		if(kind == GunAnimMessages.PICKUP)
		{
			at(holder, gun, t * 0.3F, "inspect");
			at(holder, gun, t * 0.7F, switch(style)
			{
				case BOLT -> "bolt_close";
				case PUMP -> "pump";
				case DOUBLE -> "break_close";
				case REVOLVER -> "cyl_close";
				default -> "charge";
			});
			return;
		}
		switch(style)
		{
			case BOLT ->
			{
				at(holder, gun, t * 0.06F, "bolt_open");
				for(float p : new float[] {0.125F, 0.375F, 0.625F, 0.875F})
					at(holder, gun, t * p, "shell");
				at(holder, gun, t * 0.95F, "bolt_close");
			}
			case PUMP ->
			{
				for(float p : new float[] {0.125F, 0.375F, 0.625F, 0.875F})
					at(holder, gun, t * p, "shell");
				at(holder, gun, t * 0.94F, "pump");
			}
			case DOUBLE ->
			{
				at(holder, gun, t * 0.05F, "break_open");
				at(holder, gun, t * 0.25F, "shell");
				at(holder, gun, t * 0.75F, "shell");
				at(holder, gun, t * 0.92F, "break_close");
			}
			case REVOLVER ->
			{
				at(holder, gun, t * 0.1F, "cyl_open");
				at(holder, gun, t * 0.42F, "shell");
				at(holder, gun, t * 0.55F, "shell");
				at(holder, gun, t * 0.85F, "cyl_close");
			}
			default ->
			{
				at(holder, gun, t * 0.25F, "mag_out");
				at(holder, gun, t * 0.7F, "mag_in");
				if(MAG.contains(gun) && style != Style.PISTOL)
					at(holder, gun, t * 0.86F, "charge");
			}
		}
	}

	private static void at(Player holder, String gun, float ticks, String sound)
	{
		Runnable play = () ->
		{
			if(!holder.isOnline())
				return;
			Location at = holder.getLocation().add(0, 1.2, 0);
			float pitch = 0.95f + COMZombies.rand.nextFloat() * 0.1f;
			for(Player p : holder.getWorld().getPlayers())
				if(!com.theprogrammingturkey.comz.util.ModChannels.has(p, GunAnimMessages.CHANNEL) && p.getLocation().distanceSquared(at) <= RANGE * RANGE)
					p.playSound(at, "mzguns:handling." + gun + "." + sound, SoundCategory.PLAYERS, 0.8f, pitch);
		};
		long delay = Math.round(ticks);
		if(delay <= 0)
			play.run();
		else
			COMZombies.scheduleTask(delay, play);
	}
}
