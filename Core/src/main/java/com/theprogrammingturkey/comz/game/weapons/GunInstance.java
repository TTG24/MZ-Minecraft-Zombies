package com.theprogrammingturkey.comz.game.weapons;

import com.theprogrammingturkey.comz.game.features.PerkType;
import com.theprogrammingturkey.comz.util.CommandUtil;
import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.config.ConfigManager;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.util.Colors;
import net.kyori.adventure.text.Component;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

public class GunInstance extends WeaponInstance
{

	/**
	 * Contains gun ammo, damage, total ammo, and name
	 */
	private BaseGun gun;
	/**
	 * Guns total clip capacity.
	 */
	public int clipAmmo;

	/**
	 * If the reload has been scheduled, reload it true until it the scheduled
	 * reload has been ran
	 */
	private boolean isReloading;
	/** The server tick the reload under way started at, and its length in ticks (for the no-mod HUD's reload bar). */
	private long reloadStart;
	private long reloadLength;
	/** Which reload the scheduled task belongs to: a cancelled or replaced reload leaves it stale, and it does nothing. */
	private long reloadSeq;
	/**
	 * The server tick from which it can fire again. (A tick count, not a task scheduled to free it: such a task ran
	 * before or after the burst loop in its tick by chance, so a burst's shots came 2 or 3 ticks apart.)
	 */
	private int readyAt;

	/** Semi-automatic pistols fire as fast as the trigger is pulled: at most one shot a tick, whatever their fire delay. */
	private static final int PISTOL_DELAY = 1;
	/** Their shot animation still takes this long (a 1-tick kick is hardly seen). */
	private static final int PISTOL_ANIM = 3;

	/**
	 * Constructing a new gun with params.
	 *
	 * @param type   : Type of the gun.
	 * @param player : Player who contains this gun.
	 */
	public GunInstance(BaseGun type, Player player, int slot)
	{
		super(type, player, slot);
		this.gun = type;
		clipAmmo = type.clipAmmo;
		this.readyAt = 0;
		updateWeapon();
	}

	/**
	 * Used to check if a gun is pack-a-punched
	 *
	 * @return If the gun has pack of punch, true.
	 */
	public boolean isPackOfPunched()
	{
		return gun instanceof PackAPunchGun;
	}

	/**
	 * Used to pack-a-punch a gun.
	 */
	public void setPackOfPunch()
	{
		if(gun.isPackAPunchable())
		{
			gun = gun.getPackAPunchGun();
			clipAmmo = gun.clipAmmo;
			totalAmmo = gun.totalAmmo;
			this.readyAt = 0;
			updateWeapon();
		}
	}

	/**
	 * Used to get the guns total damage
	 *
	 * @return Damage dealt by this gun.
	 */
	public int getDamage()
	{
		return gun.damage;
	}

	/**
	 * Used to see if this current instance of a gun is reloading. Non static,
	 * gun is unique.
	 *
	 * @return if the gun is reloading
	 */
	public boolean isReloading()
	{
		return isReloading;
	}

	/**
	 * The gun was put down or switched away from: the reload under way is over. Nothing goes in when it would have
	 * finished, and reloading again is up to the player (R on the gun).
	 */
	public void cancelReload()
	{
		if(!isReloading)
			return;
		isReloading = false;
		reloadSeq++; // the scheduled task finds its turn stale and does nothing
		updateWeapon(); // the item stops saying "Reloading!" (the mod's HUD reads it from the name)
	}

	/** How far the reload under way is, 0..1 (0 when not reloading). */
	public float reloadProgress()
	{
		if(!isReloading || reloadLength <= 0)
			return 0f;
		return Math.max(0f, Math.min(1f, (org.bukkit.Bukkit.getCurrentTick() - reloadStart) / (float) reloadLength));
	}

	/** Rounds in the clip, its size, and the reserve: for the no-mod HUD's weapon card. */
	public int getClip()
	{
		return clipAmmo;
	}

	public int getClipSize()
	{
		return gun.clipAmmo;
	}

	public int getReserve()
	{
		return totalAmmo;
	}

	/**
	 * Used to reload this current weapon.
	 */
	public void reload()
	{
		if(isReloading)
			return;
		if(GameManager.INSTANCE.isPlayerInGame(player))
		{
			// Nothing to reload: say why instead of doing nothing
			if(gun.clipAmmo == clipAmmo)
			{
				player.sendActionBar(com.theprogrammingturkey.comz.util.Colors.legacy(Colors.GRAY + "Clip is full"));
				return;
			}
			if(totalAmmo <= 0)
			{
				player.sendActionBar(com.theprogrammingturkey.comz.util.Colors.legacy(Colors.RED + "No ammo left to reload"));
				com.theprogrammingturkey.comz.util.HandlingSounds.dryFor(player);
				return;
			}

			isReloading = true;
			Game game = GameManager.INSTANCE.getGame(player);
			// Speed Cola: reloads take half as long
			long reloadTicks = ConfigManager.getMainConfig().reloadTime * 20L;
			if(game.perkManager.hasPerk(player, PerkType.SPEED_COLA))
				reloadTicks = Math.max(1, reloadTicks / 2);
			// the gun the reload belongs to: switching weapons ends it (the mod knows a gun by its item model's path)
			com.theprogrammingturkey.comz.util.GunAnimMessages.send(player, com.theprogrammingturkey.comz.util.GunAnimMessages.RELOAD,
					reloadTicks, com.theprogrammingturkey.comz.util.GunAnimMessages.gunId(gun.getStack()));
			reloadStart = org.bukkit.Bukkit.getCurrentTick();
			reloadLength = reloadTicks;
			final var reloadingGun = gun;
			final long seq = ++reloadSeq;
			COMZombies.scheduleTask(reloadTicks, () ->
			{
				// The player left, or this gun was swapped or upgraded meanwhile: nothing to finish (it would overwrite the new gun)
				if(GameManager.INSTANCE.getGame(player) != game || gun != reloadingGun)
				{
					isReloading = false;
					return;
				}
				// Cancelled (the gun was put down or switched away from) or replaced by a newer reload: this one is over
				if(seq != reloadSeq || !isReloading)
					return;
				if(!(totalAmmo - (gun.clipAmmo - clipAmmo) < 0))
				{
					totalAmmo -= (gun.clipAmmo - clipAmmo);
					clipAmmo = gun.clipAmmo;
				}
				else
				{
					// Not enough left to fill the clip: what is left goes in on top of the rounds still in it
					clipAmmo += totalAmmo;
					totalAmmo = 0;
				}
				isReloading = false;
				updateWeapon();
			});
			if(game.perkManager.getPlayersPerks(player).contains(PerkType.ELECTRIC_C))
			{
				if(totalAmmo == 0)
					return;

				double range = 12 * (1 - ((double) clipAmmo / gun.clipAmmo));

				List<Entity> near = player.getNearbyEntities(range, range, range);
				for(Entity ent : near)
				{
					if(ent instanceof Mob mob)
					{
						if(game.spawnManager.getEntities().contains(mob))
						{
							World world = player.getWorld();
							world.strikeLightningEffect(ent.getLocation());
							game.damageMob(mob, player, 10);
						}
					}
				}
			}
		}
	}

	/**
	 * Used to refill the players ammo to the top
	 */
	@Override
	public void maxAmmo()
	{
		// Both the loaded magazine and the reserve, for the gun as it is now (a Pack-a-Punched gun has its own sizes; the
		// base weapon the parent refills from is still the unpunched one)
		clipAmmo = gun.clipAmmo;
		totalAmmo = gun.totalAmmo;
		updateWeapon();
	}

	/**
	 * Used to get the guns type.
	 *
	 * @return Gun type
	 */
	public BaseGun getType()
	{
		return gun;
	}

	/**
	 * Called when the gun was shot, decrements total ammo count and reloads if
	 * the bullet shot was the last in the clip. If the player contained in this gun
	 * has speed cola, fire delay speeds up.
	 */
	/** Whether a shot can go now (not reloading, the fire delay over). */
	public boolean canFireNow()
	{
		return !isReloading && org.bukkit.Bukkit.getCurrentTick() >= readyAt;
	}

	/** It can't fire again for at least this many ticks (the pause after a burst). */
	public void holdFire(int ticks)
	{
		readyAt = Math.max(readyAt, org.bukkit.Bukkit.getCurrentTick() + ticks);
	}

	/** A semi-automatic pistol: fires as fast as the trigger is pulled. */
	private boolean triggerSpeed()
	{
		return gun.getWeaponType() == WeaponType.PISTOLS && (gun.fireMode == null || "semi".equals(gun.fireMode));
	}

	public boolean wasShot()
	{
		if(isReloading)
			return false;

		if(org.bukkit.Bukkit.getCurrentTick() < readyAt)
			return false;

		if(totalAmmo == 0 && clipAmmo == 0)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "No ammo!");
			// the gun's own dry fire (its empty trigger)
			com.theprogrammingturkey.comz.util.HandlingSounds.dry(player);
			return false;
		}

		// Empty clip (e.g. after a max ammo that does not refill it): reload instead of firing a shot with no bullet
		if(clipAmmo <= 0)
		{
			reload();
			return false;
		}

		if(clipAmmo - 1 < 1 && !(totalAmmo == 0))
			reload();

		clipAmmo -= 1;

		World world = player.getWorld();

		if(gun.soundKey != null)
			world.playSound(player.getLocation(), gun.soundKey, org.bukkit.SoundCategory.PLAYERS, 1.6f, 0.95f + COMZombies.rand.nextFloat() * 0.1f);
		else
			world.playSound(player.getLocation(), gun.sound, 1, 1);

		updateWeapon();

		Game game = GameManager.INSTANCE.getGame(player);
		// Double Tap: the gun fires faster (Speed Cola is the reload, above)
		long delay = game.perkManager.hasPerk(player, PerkType.DOUBLE_TAP) ? (long) (this.gun.fireDelay / 1.25) : this.gun.fireDelay;
		long anim = delay;
		if(triggerSpeed())
		{
			delay = Math.min(delay, PISTOL_DELAY);
			anim = Math.min(anim, PISTOL_ANIM);
		}
		com.theprogrammingturkey.comz.util.GunAnimMessages.send(player, com.theprogrammingturkey.comz.util.GunAnimMessages.SHOT, anim,
				com.theprogrammingturkey.comz.util.GunAnimMessages.gunId(gun.getStack()));
		readyAt = org.bukkit.Bukkit.getCurrentTick() + (int) Math.max(1, delay);
		return true;
	}

	/**
	 * Used to change the players gun in slot (slot).
	 *
	 * @param gun : Gun to change to
	 */
	public void changeGun(BasicGun gun)
	{
		this.gun = gun;
		this.gun.updateAmmo(gun.clipAmmo, gun.totalAmmo);
		clipAmmo = gun.clipAmmo;
		totalAmmo = gun.totalAmmo;
		updateWeapon();
	}

	/**
	 * Called whenever guns ammo was modified, or the gun itself was modified.
	 * Used to update the guns material, and name.
	 */
	@Override
	public void updateWeapon()
	{
		if(!GameManager.INSTANCE.isPlayerInGame(player))
			return;
		if(gun == null)
			return;
		ItemStack stack = gun.getStack();
		ItemMeta data = stack.getItemMeta();
		if(data == null)
			return;

		if(isReloading)
		{
			data.displayName(Colors.legacy(Colors.RED + "Reloading!"));
		}
		else if(gun instanceof PackAPunchGun)
		{
			data.displayName(Colors.legacy(Colors.BLUE + gun.getName() + " " + clipAmmo + "/" + totalAmmo));
			data.addEnchant(Enchantment.KNOCKBACK, 1, true);
			List<Component> lore = new ArrayList<>();
			lore.add(Colors.legacy("PACK-A-PUNCHED"));
			data.lore(lore);
		}
		else
		{
			data.displayName(Colors.legacy(Colors.RED + gun.getName() + " " + clipAmmo + "/" + totalAmmo));
		}
		// Marks the item as a gun so the Tactical Movement client mod can skip the left-click swing animation.
		data.getPersistentDataContainer().set(new org.bukkit.NamespacedKey("tacticalmovement", "gun"),
			org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
		stack.setItemMeta(data);
		player.getInventory().setItem(slot, stack);
	}
}