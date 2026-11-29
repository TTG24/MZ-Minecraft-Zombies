package com.theprogrammingturkey.comz.game.weapons;

import org.bukkit.Material;

public enum WeaponType
{
	GRENADE(Material.SLIME_BALL),
	MONKEY_BOMB(Material.MAGMA_CREAM),
	MOLOTOV(Material.BRICK),
	ASSAULT_RIFLES(Material.GOLDEN_HOE),
	SUB_MACHINE_GUNS(Material.STICK),
	LIGHT_MACHINE_GUNS(Material.IRON_HOE),
	PISTOLS(Material.WOODEN_HOE),
	SNIPER_RIFLES(Material.BLAZE_ROD),
	SHOTGUNS(Material.STONE_HOE),
	SPECIAL(Material.DIAMOND_HOE);

	private final Material material;

	WeaponType(Material material)
	{
		this.material = material;
	}

	public Material getMaterial()
	{
		return this.material;
	}

	/** Thrown from the grenade slot: the grenade, the monkey bomb, the Molotov (a player has one kind at a time). */
	public boolean isThrowable()
	{
		return this == GRENADE || this == MONKEY_BOMB || this == MOLOTOV;
	}

	/** The throwable whose item this is (by its material), or null. */
	public static WeaponType throwableOf(Material material)
	{
		for(WeaponType type : values())
			if(type.isThrowable() && type.material == material)
				return type;
		return null;
	}

	public static WeaponType getWeapon(String name)
	{
		for(WeaponType type : values())
			if(type.toString().toLowerCase().equalsIgnoreCase(name))
				return type;
		return SPECIAL;
	}
}
