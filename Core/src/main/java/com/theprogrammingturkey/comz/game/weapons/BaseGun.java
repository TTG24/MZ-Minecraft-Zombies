package com.theprogrammingturkey.comz.game.weapons;

import com.google.gson.JsonObject;
import com.theprogrammingturkey.comz.config.CustomConfig;
import com.theprogrammingturkey.comz.util.ApiCompat;
import org.bukkit.Color;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

public abstract class BaseGun extends Weapon
{
	public int fireDelay;
	public double distance;
	public int clipAmmo;
	public Color particleColor = Color.GRAY;
	public boolean multiHit;

	public Sound sound;
	/** A resource pack sound ("mzguns:gun.mp40"), played instead of `sound` when set. */
	public String soundKey;
	/** "semi" (a shot a click), "auto" (fires while the trigger is held: the client mod), or "burst" (`burst` shots a click). */
	public String fireMode = "semi";
	public int burst = 3;
	/**
	 * Pellets a shot fires, each going its own way round the aim (spread like a shotgun's) and doing damage / pellets.
	 * guns.json "pellets"; shotguns default to 7, everything else to 1 (the Executioner, a revolver firing shotgun shells,
	 * sets it).
	 */
	public int pellets = 1;
	/** Chain lightning (the Wunderwaffe, ChainLightning): how many zombies a shot kills in all, jumping up to chainRange blocks. */
	public int chain = 0;
	public double chainRange = 7;
	/**
	 * Splash (the Ray Gun): a shot stops at the first zombie (or wall, or the ground) and hurts every zombie within
	 * splashRadius blocks of where it lands, splashDamage at the middle down to a third of it at the edge. 0: none.
	 */
	public double splashRadius = 0;
	public int splashDamage = 0;
	/** How the shot is drawn: "bullet" (a tracer) or "ray" (the Ray Gun's ringed bolt). */
	public String tracer = "bullet";

	public BaseGun(String name, WeaponType type)
	{
		super(name, type);
	}

	@Override
	public void loadWeapon(JsonObject json)
	{
		super.loadWeapon(json);
		this.clipAmmo = CustomConfig.getInt(json, "clip_ammo", 1);
		this.fireDelay = CustomConfig.getInt(json, "fire_delay", 5);
		this.distance = CustomConfig.getDouble(json, "max_distance", 30);
		this.multiHit = CustomConfig.getBoolean(json, "multi_hit", false);

		String particleColor = CustomConfig.getString(json, "particle_color", "808080");
		if(particleColor.matches("\\A[0-9a-fA-F]{6}$"))
			this.particleColor = Color.fromRGB(Integer.parseInt(particleColor, 16));
		else if(particleColor.matches("\\A\\s*\\d{1,3}\\s*,\\s*\\d{1,3}\\s*,\\s*\\d{1,3}\\s*$"))
		{
			// "168,229,73"
			String[] c = particleColor.split(",");
			this.particleColor = Color.fromRGB(Math.min(255, Integer.parseInt(c[0].trim())), Math.min(255, Integer.parseInt(c[1].trim())),
					Math.min(255, Integer.parseInt(c[2].trim())));
		}

		String defaultSound = this.isPackAPunched() ? "ENTITY_GHAST_SHOOT" : "BLOCK_LAVA_POP";
		String soundName = CustomConfig.getString(json, "sound", defaultSound);
		this.soundKey = soundName.contains(":") ? soundName : null;
		Sound gunSound = this.soundKey != null ? null : ApiCompat.getSound(soundName);
		this.sound = gunSound != null ? gunSound : ApiCompat.getSound(defaultSound);
		this.fireMode = CustomConfig.getString(json, "fire_mode", "semi").toLowerCase(java.util.Locale.ROOT);
		this.burst = Math.max(2, CustomConfig.getInt(json, "burst", 3));
		this.pellets = Math.max(1, Math.min(20, CustomConfig.getInt(json, "pellets", getWeaponType() == WeaponType.SHOTGUNS ? 7 : 1)));
		this.chain = Math.max(0, CustomConfig.getInt(json, "chain", 0));
		this.chainRange = CustomConfig.getDouble(json, "chain_range", 7);
		this.splashRadius = Math.max(0, CustomConfig.getDouble(json, "splash_radius", 0));
		this.splashDamage = Math.max(0, CustomConfig.getInt(json, "splash_damage", this.damage / 2));
		this.tracer = CustomConfig.getString(json, "tracer", "bullet").toLowerCase(java.util.Locale.ROOT);
	}

	public void updateAmmo(int clip, int total)
	{
		clipAmmo = clip;
		totalAmmo = total;
	}

	public boolean isPackAPunched()
	{
		return false;
	}

	public abstract boolean isPackAPunchable();

	public abstract PackAPunchGun getPackAPunchGun();

	@Override
	public WeaponInstance getNewInstance(Player player, int slot)
	{
		return new GunInstance(this, player, slot);
	}
}
