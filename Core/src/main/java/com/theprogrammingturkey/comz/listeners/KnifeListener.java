package com.theprogrammingturkey.comz.listeners;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.config.ConfigManager;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.hit.HitResolver;
import com.theprogrammingturkey.comz.util.ApiCompat;
import com.theprogrammingturkey.comz.util.BloodMessages;
import com.theprogrammingturkey.comz.util.ImpactMessages;
import com.theprogrammingturkey.comz.util.RayTrace;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The knife: a swing cuts the zombie whose model is in the way within reach (config.gameSettings.MeleeRange), its arms and
 * legs included, wherever Minecraft's own hitbox is; with no zombie there, it leaves a cut on the block it meets.
 * <p>
 * Every left click swings the arm, whether it was aimed at a zombie, a block or the air, so the swing is what counts;
 * Minecraft's own attack on a mob is called off. A swing another plugin cancels (MZMovementPlugin's cooldown)
 * does nothing.
 */
public class KnifeListener implements Listener
{
	/** How far past MeleeRange a swing still reaches, from the eyes to the point cut. */
	private static final double REACH_SLACK = 0.2;
	private final Map<UUID, Integer> lastSwing = new HashMap<>();
	/** Tick of each player's last right click or drop: those swing the arm too. */
	private final Map<UUID, Integer> lastOther = new HashMap<>();

	private static Game knifeGame(Player player)
	{
		if(player.getInventory().getItemInMainHand().getType() != Material.END_ROD || !GameManager.INSTANCE.isPlayerInGame(player))
			return null;
		Game game = GameManager.INSTANCE.getGame(player);
		return game.getStatus() == Game.GameStatus.INGAME && game.getPlayersInGame().contains(player) ? game : null;
	}

	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onAttack(PrePlayerAttackEntityEvent event)
	{
		Game game = knifeGame(event.getPlayer());
		if(game == null || !(event.getAttacked() instanceof Mob))
			return;
		event.setCancelled(true);
		swing(event.getPlayer(), game);
	}

	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onSwing(PlayerAnimationEvent event)
	{
		if(event.getAnimationType() != PlayerAnimationType.ARM_SWING)
			return;
		Player player = event.getPlayer();
		Game game = knifeGame(player);
		if(game != null && lastOther.getOrDefault(player.getUniqueId(), -10) < Bukkit.getCurrentTick() - 1)
			swing(player, game);
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onRightClick(PlayerInteractEvent event)
	{
		if(event.getAction().isRightClick())
			lastOther.put(event.getPlayer().getUniqueId(), Bukkit.getCurrentTick());
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onRightClickEntity(PlayerInteractEntityEvent event)
	{
		lastOther.put(event.getPlayer().getUniqueId(), Bukkit.getCurrentTick());
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onDrop(PlayerDropItemEvent event)
	{
		lastOther.put(event.getPlayer().getUniqueId(), Bukkit.getCurrentTick());
	}

	@EventHandler
	public void onQuit(PlayerQuitEvent event)
	{
		lastSwing.remove(event.getPlayer().getUniqueId());
		lastOther.remove(event.getPlayer().getUniqueId());
	}

	/** One swing of the knife (once a tick: an attack and its arm swing are the same one). */
	private void swing(Player player, Game game)
	{
		int tick = Bukkit.getCurrentTick();
		Integer last = lastSwing.put(player.getUniqueId(), tick);
		if(last != null && last == tick)
			return;
		// A denizen on their head: the swing goes at it, wherever they aim
		if(com.theprogrammingturkey.comz.game.Denizens.knife(player, game))
			return;
		Location eye = player.getEyeLocation();
		Vector from = eye.toVector(), dir = eye.getDirection().normalize();
		double reach = ConfigManager.getMainConfig().meleeRange + REACH_SLACK;
		RayTrace.BlockHit wall = new RayTrace(from, dir).blockHit(player.getWorld(), reach, game, true);
		HitResolver.Ray ray = new HitResolver.Ray(from, dir, wall == null ? reach : wall.distance());
		HitResolver.resolve(player, game, List.of(ray), met ->
		{
			for(HitResolver.Hit hit : met.get(0))
			{
				Mob mob = hit.mob();
				AttributeInstance maxHealth = mob.getAttribute(ApiCompat.MAX_HEALTH);
				if(!mob.isValid() || mob.isDead() || maxHealth == null)
					continue;
				BloodMessages.nextHit(hit.point().clone(), dir.clone(), BloodMessages.SLASH);
				game.damageMob(mob, player, (float) (maxHealth.getValue() / game.getWave()), false, true);
				// The cut landed: play the slash, and tell other plugins so they do not also play the "swing" sound
				player.getWorld().playSound(player.getLocation(), "mz:knife_slash", SoundCategory.PLAYERS, 1.0F, 1.0F);
				player.setMetadata("mz_melee_hit", new org.bukkit.metadata.FixedMetadataValue(COMZombies.getPlugin(), Bukkit.getCurrentTick()));
				return;
			}
			if(wall != null)
			{
				// The blade hits something solid: a scrape of steel over the material's own hit sound (and no air swing on top)
				org.bukkit.Location spot = from.clone().add(dir.clone().multiply(wall.distance())).toLocation(player.getWorld());
				player.getWorld().playSound(spot, "mz:knife_clash", SoundCategory.PLAYERS, 1.0F, 0.95F + (float) Math.random() * 0.1F);
				player.getWorld().playSound(spot, wall.block().getBlockData().getSoundGroup().getHitSound(), SoundCategory.BLOCKS, 1.0F, 0.8F);
				player.setMetadata("mz_melee_hit", new org.bukkit.metadata.FixedMetadataValue(COMZombies.getPlugin(), Bukkit.getCurrentTick()));
			}
			if(wall != null)
				ImpactMessages.send(wall.block(), from.clone().add(dir.clone().multiply(wall.distance())), wall.face(),
						ImpactMessages.KNIFE, dir);
		});
	}
}
