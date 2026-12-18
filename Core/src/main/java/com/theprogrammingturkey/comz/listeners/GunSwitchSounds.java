package com.theprogrammingturkey.comz.listeners;

import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.game.managers.PlayerWeaponManager;
import com.theprogrammingturkey.comz.game.weapons.GunInstance;
import com.theprogrammingturkey.comz.util.HandlingSounds;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Taking a gun out (mz:gun_draw) and putting it away (mz:gun_holster) when the player switches slots in a match. The
 * knife has its own grab and put-away sounds (MZMovementPlugin's bowie_start / bowie_putaway). Heard by everyone near.
 */
public class GunSwitchSounds implements Listener
{
	@EventHandler(ignoreCancelled = true)
	public void onSwitch(PlayerItemHeldEvent event)
	{
		Player player = event.getPlayer();
		if(!GameManager.INSTANCE.isPlayerInGame(player))
			return;
		// Switching weapons puts down the gun being reloaded: its reload is over, nothing goes in when it would have
		// finished, and the mod's reload animation stops with it (it belongs to the gun it started on)
		Game game = GameManager.INSTANCE.getGame(player);
		if(game != null)
		{
			PlayerWeaponManager guns = game.getPlayersWeapons(player);
			if(guns != null)
			{
				GunInstance reloading = guns.getGun(event.getPreviousSlot());
				if(reloading != null && reloading.isReloading())
					reloading.cancelReload();
			}
		}
		ItemStack next = player.getInventory().getItem(event.getNewSlot());
		ItemStack previous = player.getInventory().getItem(event.getPreviousSlot());
		boolean drawing = HandlingSounds.gunId(next) != null;
		boolean putting = HandlingSounds.gunId(previous) != null;
		if(!drawing && !putting)
			return;
		var at = player.getLocation().add(0, 1.0, 0);
		// Putting one away and taking another out are one movement: the draw is the sound that matters
		String sound = drawing ? "mz:gun_draw" : "mz:gun_holster";
		player.getWorld().playSound(at, sound, SoundCategory.PLAYERS, 1.0F, 0.95F + (float) Math.random() * 0.1F);
	}
}
