package com.theprogrammingturkey.comz.listeners;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;

import com.theprogrammingturkey.comz.game.GameManager;

/**
 * Power-ups are no longer items on the ground (they are floating models, picked up by walking into them: see PowerUpManager);
 * this only keeps the game's zombies from picking up stray items.
 */
public class PowerUpDropListener implements Listener
{
	@EventHandler
	private void onMobPickup(EntityPickupItemEvent event)
	{
		if(!(event.getEntity() instanceof Player) && GameManager.INSTANCE.isEntityInGame(event.getEntity()))
			event.setCancelled(true);
	}
}
