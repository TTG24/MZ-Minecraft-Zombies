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
 * <p>
 * Its sound plays on the tick of the swing: the slash when the blade meets a zombie, the clash on a block, else the
 * swing through the air. Which one is the server's own look at the zombies as the player saw them
 * ({@link HitResolver#predict}): for a player with the client mod the cut itself waits for their client to say what it
 * hit (a round trip, and more when the client is slow to answer), and the sound used to wait with it. Should the client's
 * answer differ (rare), a cut the guess missed still gets its slash. The swing through the air was MZMovementPlugin's,
 * played two ticks late (it waits to see whether the swing hit); with that plugin on, it is played here at once, and the
 * mz_melee_hit mark (set on every swing that made a sound) tells it not to play its own.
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
		List<HitResolver.Ray> rays = List.of(ray);
		// The sound now, on the swing's own tick (see the class comment): slash, clash or the swing through the air
		boolean slashed = false;
		for(HitResolver.Hit hit : HitResolver.predict(player, game, rays).get(0))
			if(cuttable(hit.mob()))
			{
				slashed = true;
				break;
			}
		if(slashed)
			slash(player);
		else if(wall != null)
			clash(player, from, dir, wall);
		else
			swingThroughAir(player);
		final boolean heardSlash = slashed;
		HitResolver.resolve(player, game, rays, met ->
		{
			for(HitResolver.Hit hit : met.get(0))
			{
				Mob mob = hit.mob();
				if(!cuttable(mob))
					continue;
				AttributeInstance maxHealth = mob.getAttribute(ApiCompat.MAX_HEALTH);
				BloodMessages.nextHit(hit.point().clone(), dir.clone(), BloodMessages.SLASH);
				game.damageMob(mob, player, (float) (maxHealth.getValue() / game.getWave()), false, true);
				if(!heardSlash)
					slash(player); // the cut landed where the guess saw none: late, but it still gets its sound
				return;
			}
			if(wall != null)
				ImpactMessages.send(wall.block(), from.clone().add(dir.clone().multiply(wall.distance())), wall.face(),
						ImpactMessages.KNIFE, dir);
		});
	}

	private static boolean cuttable(Mob mob)
	{
		return mob.isValid() && !mob.isDead() && mob.getAttribute(ApiCompat.MAX_HEALTH) != null;
	}

	/** The cut landing: the slash, and the mark that tells other plugins a sound was played for this swing. */
	private static void slash(Player player)
	{
		player.getWorld().playSound(player.getLocation(), "mz:knife_slash", SoundCategory.PLAYERS, 1.0F, 1.0F);
		markSounded(player);
	}

	/** The blade hitting something solid: a scrape of steel over the material's own hit sound. */
	private static void clash(Player player, Vector from, Vector dir, RayTrace.BlockHit wall)
	{
		Location spot = from.clone().add(dir.clone().multiply(wall.distance())).toLocation(player.getWorld());
		player.getWorld().playSound(spot, "mz:knife_clash", SoundCategory.PLAYERS, 1.0F, 0.95F + (float) Math.random() * 0.1F);
		player.getWorld().playSound(spot, wall.block().getBlockData().getSoundGroup().getHitSound(), SoundCategory.BLOCKS, 1.0F, 0.8F);
		markSounded(player);
	}

	/**
	 * The swing through the air: MZMovementPlugin's sound (mz:bowie_swing, as it plays it: on the player, at its default
	 * sounds.swordVolume of 1), played here on the swing's tick instead of two ticks after. Without that plugin, none.
	 */
	private static void swingThroughAir(Player player)
	{
		if(!Bukkit.getPluginManager().isPluginEnabled("MZMovementPlugin"))
			return;
		player.getWorld().playSound(player, "mz:bowie_swing", SoundCategory.PLAYERS, 1.0F, 1.0F);
		markSounded(player);
	}

	/** MZMovementPlugin plays its swing sound two ticks after a swing unless this mark is from that swing's tick or later. */
	private static void markSounded(Player player)
	{
		player.setMetadata("mz_melee_hit", new org.bukkit.metadata.FixedMetadataValue(COMZombies.getPlugin(), Bukkit.getCurrentTick()));
	}
}
