package com.theprogrammingturkey.comz.game.managers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.stream.Collectors;

import org.bukkit.entity.Player;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.config.COMZConfig;
import com.theprogrammingturkey.comz.config.ConfigManager;
import com.theprogrammingturkey.comz.config.CustomConfig;
import com.theprogrammingturkey.comz.game.weapons.BaseGun;
import com.theprogrammingturkey.comz.game.weapons.BasicGun;
import com.theprogrammingturkey.comz.game.weapons.PackAPunchGun;
import com.theprogrammingturkey.comz.game.weapons.Weapon;
import com.theprogrammingturkey.comz.game.weapons.WeaponType;
import com.theprogrammingturkey.comz.util.ApiCompat;
import com.theprogrammingturkey.comz.util.Colors;
import com.theprogrammingturkey.comz.util.CommandUtil;

public class WeaponManager
{
	private static final List<Weapon> weapons = new ArrayList<>();


	public static void registerWeapon(Weapon weapon)
	{
		weapons.add(weapon);
	}

	/** Every gun in guns.json, Pack-a-Punched ones included. */
	public static List<BaseGun> getGuns()
	{
		return weapons.stream().filter(weapon -> weapon instanceof BaseGun).map(weapon -> (BaseGun) weapon).collect(Collectors.toList());
	}

	/** Every weapon that can be given: the guns (Pack-a-Punched ones too) and the throwables (grenade, monkey bomb, Molotov). */
	public static List<Weapon> getGivable()
	{
		return weapons.stream().filter(weapon -> weapon instanceof BaseGun || weapon.getWeaponType().isThrowable()).collect(Collectors.toList());
	}

	/**
	 * Gets a gun based off of the name given
	 *
	 * @param name to get gun from
	 * @return gun based off the name, or a usable default if no gun matches
	 */
	public static BaseGun getGun(String name)
	{
		return weapons.stream().filter(weapon -> weapon instanceof BaseGun && (weapon.getName().equalsIgnoreCase(name))).map(weapon -> (BaseGun) weapon).findFirst().orElseGet(WeaponManager::defaultGun);
	}

	/**
	 * Gets a weapon based off of the name given
	 *
	 * @param name to get weapon from
	 * @return weapon based off the name, or a usable default if no weapon matches
	 */
	public static Weapon getWeapon(String name)
	{
		return weapons.stream().filter(weapon -> weapon.getName().equalsIgnoreCase(name)).findFirst().orElseGet(WeaponManager::defaultGun);
	}

	/** Builds a minimal usable gun so a misconfigured weapon name degrades gracefully instead of throwing. */
	private static BaseGun defaultGun()
	{
		BaseGun fallback = new BasicGun("Unnamed", WeaponType.SPECIAL);
		fallback.clipAmmo = 1;
		fallback.fireDelay = 5;
		fallback.distance = 30;
		fallback.sound = ApiCompat.getSound("BLOCK_LAVA_POP");
		return fallback;
	}

	public static Weapon getRandomWeapon(boolean includePackaPunch, PlayerWeaponManager playerWeaponManager)
	{
		List<Weapon> weaponsToChoose = weapons.stream().filter(weapon ->
		{
			if(weapon instanceof BaseGun && playerWeaponManager.hasGun((BaseGun) weapon))
				return false;
			return includePackaPunch || !(weapon instanceof PackAPunchGun);
		}).collect(Collectors.toList());
		return weaponsToChoose.get(COMZombies.rand.nextInt(weaponsToChoose.size()));
	}

	public static void listGuns(Player player)
	{
		List<BaseGun> guns = weapons.stream().filter(weapon -> weapon instanceof BaseGun).map(weapon -> (BaseGun) weapon).collect(Collectors.toList());
		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "---------" + Colors.RED + " Guns " + Colors.DARK_GREEN + "----------");
		if(guns.isEmpty())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "You have no guns! Make sure MinecraftZombies can read from your " + Colors.GRAY + "guns.json");
			return;
		}

		WeaponType gunClass = guns.get(0).getWeaponType();
		CommandUtil.sendMessageToPlayer(player, Colors.RED + gunClass.toString());
		for(BaseGun gun : guns)
		{
			if(gunClass == gun.getWeaponType())
			{
				CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "  " + gun.getName());
				CommandUtil.sendMessageToPlayer(player, Colors.RED + "     Ammo: " + gun.clipAmmo + "/" + gun.totalAmmo);
				CommandUtil.sendMessageToPlayer(player, Colors.RED + "     Damage: " + gun.damage);
			}
			else
			{
				CommandUtil.sendMessageToPlayer(player, Colors.RED + gun.getWeaponType().toString());
				gunClass = gun.getWeaponType();
			}
		}
	}

	public static void loadGuns()
	{
		weapons.clear();
		Weapon grenade = new Weapon("Grenade", WeaponType.GRENADE);
		grenade.totalAmmo = 4;
		grenade.itemModel = new org.bukkit.NamespacedKey("mzguns", "frag_grenade");
		WeaponManager.registerWeapon(grenade);
		Weapon monkeyBomb = new Weapon("Monkey Bomb", WeaponType.MONKEY_BOMB);
		monkeyBomb.totalAmmo = 4;
		monkeyBomb.itemModel = new org.bukkit.NamespacedKey("mzguns", "monkey_bomb");
		WeaponManager.registerWeapon(monkeyBomb);
		Weapon molotov = new Weapon("Molotov", WeaponType.MOLOTOV);
		molotov.totalAmmo = 4;
		molotov.itemModel = new org.bukkit.NamespacedKey("mzguns", "molotov");
		WeaponManager.registerWeapon(molotov);

		JsonElement jsonElement = ConfigManager.getConfig(COMZConfig.GUNS).getJson();
		if(jsonElement.isJsonNull())
		{
			COMZombies.log.log(Level.SEVERE, "Failed to load in the guns from the guns config!");
			return;
		}
		JsonObject jsonObject = jsonElement.getAsJsonObject();

		for(Map.Entry<String, JsonElement> gunGroupEntry : jsonObject.entrySet())
		{
			JsonObject gunGroup = gunGroupEntry.getValue().getAsJsonObject();
			for(JsonElement gunElem : gunGroup.getAsJsonArray("guns"))
			{
				if(!gunElem.isJsonObject())
					continue;

				JsonObject gun = gunElem.getAsJsonObject();

				BasicGun basicGun = new BasicGun(CustomConfig.getString(gun, "name", "Unnamed"), WeaponType.getWeapon(gunGroupEntry.getKey()));
				basicGun.loadWeapon(gun);
				WeaponManager.registerWeapon(basicGun);

				if(gun.has("pack_a_punch_gun"))
				{
					JsonObject packedGunJson = gun.get("pack_a_punch_gun").getAsJsonObject();
					PackAPunchGun packAPunchGun = new PackAPunchGun(CustomConfig.getString(packedGunJson, "name", "Unnamed"), WeaponType.getWeapon(gunGroupEntry.getKey()));
					packAPunchGun.loadWeapon(packedGunJson);
					basicGun.setPackAPunchGun(packAPunchGun);
					WeaponManager.registerWeapon(packAPunchGun);
				}
			}
		}
	}
}
