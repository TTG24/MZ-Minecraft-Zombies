package com.theprogrammingturkey.comz.game.managers;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.google.gson.JsonObject;
import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.config.ConfigManager;
import com.theprogrammingturkey.comz.config.CustomConfig;
import com.theprogrammingturkey.comz.economy.PointManager;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.game.features.Barrier;
import com.theprogrammingturkey.comz.game.features.PowerUp;
import com.theprogrammingturkey.comz.util.Colors;
import com.theprogrammingturkey.comz.util.PowerUpHud;
import com.theprogrammingturkey.comz.listeners.ResourcePackListener;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;

/**
 * Power-ups for one game: when zombies drop them, the floating models on the ground, picking them up, and the timed ones
 * (Insta-kill, Double points, Fire sale) running out.
 * <p>
 * <b>Drops</b> follow World at War: a zombie killed by a player drops one when a 3% roll comes up, or when the players' points
 * earned together have passed the next mark (2000 at first, the gap growing by 14% after each), with no limit a round (World at War had 4; maxPerRound sets one). The kind
 * goes round a shuffled list of the arena's power-ups. A drop only appears inside a room (when the arena has rooms: where
 * the players can reach it); a mark that comes due elsewhere waits for the next kill.
 * <p>
 * <b>On the ground</b> a drop is a gold model (mzguns:powerup_* in the server pack) on an item display, with a red outline,
 * a red haze and red sparks, spinning, bobbing and drifting a little. It stays 15 seconds, then blinks, faster and faster,
 * and is gone after 26.5 seconds. Walking into it picks it up.
 */
public class PowerUpManager
{
	/** Ticks a drop stays solid, then its blinks (ticks each, shown/hidden in turn): 15 x 0.5 s, 10 x 0.25 s, 15 x 0.1 s. */
	private static final int SOLID_TICKS = 300;
	private static final int[] BLINKS;

	static
	{
		List<Integer> b = new ArrayList<>();
		for(int i = 0; i < 40; i++)
			b.add(i < 15 ? 10 : i < 25 ? 5 : 2);
		BLINKS = b.stream().mapToInt(Integer::intValue).toArray();
	}

	private static final double PICKUP_RANGE = 1.4;
	private static final float SIZE = 1.15f;
	private static final Color RED = Color.fromRGB(255, 30, 20);

	private final Game game;
	private final Map<PowerUp, Boolean> powerups = new HashMap<>();

	/** One power-up on the ground. */
	private final class Drop
	{
		final PowerUp type;
		final Location anchor;
		final ItemDisplay model, aura;
		final ItemStack item, auraItem;
		int age;
		boolean hidden;
		double spin;
		/** Where it drifts to (offset from the anchor), and where it is now. */
		double tx, ty, tz, x, y, z;
		int nextTarget;

		Drop(PowerUp type, Location anchor)
		{
			this.type = type;
			this.anchor = anchor;
			item = modelItem(type);
			auraItem = new ItemStack(org.bukkit.Material.PAPER);
			ItemMeta meta = auraItem.getItemMeta();
			meta.setItemModel(new NamespacedKey("mzguns", "fx_powerup_aura"));
			auraItem.setItemMeta(meta);
			spin = COMZombies.rand.nextDouble() * Math.PI * 2;
			aura = anchor.getWorld().spawn(anchor, ItemDisplay.class, d ->
			{
				d.setPersistent(false);
				d.setItemStack(auraItem);
				d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
				d.setBillboard(Display.Billboard.CENTER);
				d.setBrightness(new Display.Brightness(15, 15));
				d.setTransformation(new Transformation(new Vector3f(0, 0, -0.15f), new Quaternionf(), new Vector3f(1.9f, 1.9f, 1.9f), new Quaternionf()));
				d.setTeleportDuration(3);
			});
			model = anchor.getWorld().spawn(anchor, ItemDisplay.class, d ->
			{
				d.setPersistent(false);
				d.setItemStack(item);
				d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
				d.setBrightness(new Display.Brightness(15, 15));
				d.setGlowing(true);
				d.setGlowColorOverride(RED);
				d.setTransformation(transform());
				d.setInterpolationDuration(3);
				d.setTeleportDuration(3);
			});
		}

		Transformation transform()
		{
			return new Transformation(new Vector3f(), new Quaternionf().rotateY((float) spin), new Vector3f(SIZE, SIZE, SIZE), new Quaternionf());
		}

		Location where()
		{
			return anchor.clone().add(x, y, z);
		}

		/** One tick. False once it has run out (and been removed). */
		boolean tick()
		{
			age++;
			int left = age - SOLID_TICKS;
			if(left >= 0)
			{
				// blinking: find which blink this tick is in
				int i = 0;
				while(i < BLINKS.length && left >= BLINKS[i])
					left -= BLINKS[i++];
				if(i >= BLINKS.length)
				{
					remove();
					return false;
				}
				show(i % 2 == 0);
			}
			if(!model.isValid())
			{
				remove();
				return false;
			}
			// Drift: towards a random spot near where it dropped, a new one every second or two; bob and spin on top
			if(age >= nextTarget)
			{
				double a = COMZombies.rand.nextDouble() * Math.PI * 2, r = 0.15 + COMZombies.rand.nextDouble() * 0.35;
				tx = Math.cos(a) * r;
				tz = Math.sin(a) * r;
				ty = (COMZombies.rand.nextDouble() - 0.5) * 0.2;
				nextTarget = age + 20 + COMZombies.rand.nextInt(25);
			}
			x += (tx - x) * 0.04;
			y += (ty - y) * 0.04;
			z += (tz - z) * 0.04;
			spin += Math.PI * 2 / 80; // a turn every 4 seconds
			if(age % 3 == 0)
			{
				Location at = where().add(0, Math.sin(age * 0.1) * 0.12, 0);
				model.teleport(at);
				aura.teleport(at);
				model.setInterpolationDelay(0);
				model.setTransformation(transform());
			}
			if(!hidden && age % 2 == 0)
			{
				Location at = where().add(0, 0.1, 0);
				at.getWorld().spawnParticle(Particle.DUST, at, 2, 0.35, 0.35, 0.35, 0, new Particle.DustOptions(RED, 0.9f));
				if(age % 10 == 0)
					at.getWorld().spawnParticle(Particle.END_ROD, at, 1, 0.25, 0.25, 0.25, 0.01);
			}
			return true;
		}

		void show(boolean on)
		{
			if(on == !hidden)
				return;
			hidden = !on;
			model.setItemStack(on ? item : null);
			model.setGlowing(on);
			aura.setItemStack(on ? auraItem : null);
		}

		void remove()
		{
			model.remove();
			aura.remove();
		}
	}

	private final List<Drop> drops = new ArrayList<>();
	private int taskId = -1;

	// World at War drop rules
	private int dropsThisRound;
	private double scoreIncrement, scoreToDrop;
	private boolean scoreDropDue;
	private final Deque<PowerUp> cycle = new ArrayDeque<>();

	/** Timed power-ups running: the tick each ends and how long it was. */
	private final Map<PowerUp, Long> endsAt = new EnumMap<>(PowerUp.class);
	private final Map<PowerUp, Integer> lengths = new EnumMap<>(PowerUp.class);

	public PowerUpManager(Game game)
	{
		this.game = game;
		resetDropRules();
	}

	// ------------------------------------------------------------------------------------------------------ settings

	public void loadAllPowerUps(JsonObject powerUpSettings)
	{
		// (drop_percentage was saved as 0 by every arena, as it started at 0: drops never happened. The chance is now the
		// World at War rules in config.yml; the arena keeps which power-ups it has.)
		JsonObject powerUpsJson = powerUpSettings.get("powerups").getAsJsonObject();
		for(PowerUp powerUp : PowerUp.values())
			if(powerUp != PowerUp.NONE)
				powerups.put(powerUp, CustomConfig.getBoolean(powerUpsJson, powerUp.name().toLowerCase(), true));
	}

	public JsonObject save()
	{
		JsonObject saveJson = new JsonObject();
		JsonObject powerUpsJson = new JsonObject();
		for(PowerUp powerUp : PowerUp.values())
			if(powerUp != PowerUp.NONE)
				powerUpsJson.addProperty(powerUp.name().toLowerCase(), powerups.getOrDefault(powerUp, true));
		saveJson.add("powerups", powerUpsJson);
		return saveJson;
	}

	private static double setting(String key, double fallback)
	{
		return COMZombies.getPlugin().getConfig().getDouble("config.gameSettings.powerUps." + key, fallback);
	}

	// ---------------------------------------------------------------------------------------------------- match state

	/** Everything back to a new match: drops gone, timers stopped and their effects off, the drop rules from the start. */
	public void clear()
	{
		for(Drop d : drops)
			d.remove();
		drops.clear();
		endsAt.clear();
		lengths.clear();
		// (and their effects off: a timer dropped here without this left an Insta-kill on into the next match)
		game.setInstaKill(false);
		game.setDoublePoints(false);
		game.setFireSale(false);
		PowerUpHud.clear(game);
		resetDropRules();
		stopTask();
	}

	private void resetDropRules()
	{
		dropsThisRound = 0;
		scoreIncrement = setting("firstScoreDrop", 2000);
		scoreToDrop = scoreIncrement;
		scoreDropDue = false;
		cycle.clear();
	}

	/** A round starts: up to the round's maximum of drops again. */
	public void newRound()
	{
		dropsThisRound = 0;
	}

	/** The display entities of the drops on the ground. */
	public List<Entity> getCurrentPowerUps()
	{
		List<Entity> out = new ArrayList<>();
		for(Drop d : drops)
		{
			out.add(d.model);
			out.add(d.aura);
		}
		return out;
	}

	// ----------------------------------------------------------------------------------------------------------- drops

	/** A zombie was killed by a player: maybe it drops a power-up (World at War rules, see the class comment). */
	public void powerUpDrop(Entity mob, Entity entPlayer)
	{
		if(!(entPlayer instanceof Player) || !GameManager.INSTANCE.isEntityInGame(mob) || game.getStatus() != Game.GameStatus.INGAME)
			return;
		// The players' points earned together passing the next mark makes a drop due
		int earned = 0;
		for(Player p : game.getPlayersInGame())
			earned += PointManager.INSTANCE.getPlayersEarned(p);
		if(earned > scoreToDrop)
		{
			scoreIncrement *= setting("scoreDropGrowth", 1.14);
			scoreToDrop = earned + scoreIncrement;
			scoreDropDue = true;
		}
		int max = (int) setting("maxPerRound", 0);
		if(max > 0 && dropsThisRound >= max)
			return;
		boolean random = COMZombies.rand.nextDouble() * 100 < setting("randomDropPercent", 3);
		if(!random && !scoreDropDue)
			return;
		Location at = mob.getLocation();
		// Only where players can get to it: inside a room (arenas without rooms: anywhere)
		if(game.roomManager.hasRooms() && game.roomManager.roomsAt(at).isEmpty())
			return;
		PowerUp next = nextPowerUp();
		if(next == null)
			return;
		spawn(at, next);
		dropsThisRound++;
		scoreDropDue = false;
	}

	/** The next kind in the shuffled list (shuffled again each time round); null when the arena has none. */
	private PowerUp nextPowerUp()
	{
		for(int tries = 0; tries < 2; tries++)
		{
			if(cycle.isEmpty())
			{
				List<PowerUp> all = new ArrayList<>();
				for(PowerUp p : PowerUp.values())
					if(p != PowerUp.NONE && powerups.getOrDefault(p, true))
						all.add(p);
				Collections.shuffle(all, COMZombies.rand);
				cycle.addAll(all);
			}
			while(!cycle.isEmpty())
			{
				PowerUp p = cycle.poll();
				// A fire sale does nothing while every box is out already
				if(p == PowerUp.FIRE_SALE && game.boxManager.isMultiBox())
					continue;
				return p;
			}
		}
		return null;
	}

	/** Drops this power-up where the mob is (the dog round's Max Ammo; no rules). */
	public void dropPowerUp(Entity mob, PowerUp powerUp)
	{
		spawn(mob.getLocation(), powerUp);
	}

	/** Drops this power-up standing at these feet (/z debug powerup; no rules, rooms or round limit). */
	public void dropPowerUp(Location feet, PowerUp powerUp)
	{
		spawn(feet, powerUp);
	}

	private void spawn(Location feet, PowerUp type)
	{
		if(feet.getWorld() == null || type == PowerUp.NONE)
			return;
		Location at = feet.clone().add(0, 1.0, 0);
		at.setYaw(0);
		at.setPitch(0);
		drops.add(new Drop(type, at));
		startTask();
	}

	/** The power-up's model, for clients with the server pack; the plain item (glinting) for those without. */
	private static ItemStack modelItem(PowerUp type)
	{
		ItemStack item = new ItemStack(type.getMaterial());
		ItemMeta meta = item.getItemMeta();
		meta.setItemModel(new NamespacedKey("mzguns", "powerup_" + type.name().toLowerCase()));
		meta.setEnchantmentGlintOverride(true);
		item.setItemMeta(meta);
		return item;
	}

	// ------------------------------------------------------------------------------------------------------ ticking

	private void startTask()
	{
		if(taskId == -1)
			taskId = COMZombies.scheduleTask(1, 1, this::tick);
	}

	private void stopTask()
	{
		if(taskId != -1)
		{
			Bukkit.getScheduler().cancelTask(taskId);
			taskId = -1;
		}
	}

	private void tick()
	{
		if(game.getStatus() != Game.GameStatus.INGAME)
		{
			clear();
			return;
		}
		for(Iterator<Drop> it = drops.iterator(); it.hasNext(); )
		{
			Drop d = it.next();
			if(!d.tick())
			{
				it.remove();
				continue;
			}
			Player taker = takerOf(d);
			if(taker != null)
			{
				d.remove();
				it.remove();
				collect(taker, d.type);
			}
		}
		long now = Bukkit.getCurrentTick();
		for(Iterator<Map.Entry<PowerUp, Long>> it = endsAt.entrySet().iterator(); it.hasNext(); )
		{
			Map.Entry<PowerUp, Long> e = it.next();
			if(now >= e.getValue())
			{
				// (the key read before the entry is removed: an EnumMap's entry can't be read after, and that threw before
				// end() ran, so an Insta-Kill, Double Points or Fire Sale stayed on for the rest of the match)
				PowerUp ended = e.getKey();
				it.remove();
				lengths.remove(ended);
				end(ended);
			}
		}
		PowerUpHud.update(game, endsAt, lengths, now);
		if(drops.isEmpty() && endsAt.isEmpty())
		{
			PowerUpHud.clear(game);
			stopTask();
		}
	}

	/** A player alive in the game close enough to the drop to pick it up. */
	private Player takerOf(Drop d)
	{
		Location at = d.where();
		for(Player p : game.getPlayersInGame())
		{
			if(!p.isValid() || p.isDead() || p.getGameMode() == GameMode.SPECTATOR || game.isPlayerDeath(p) || game.isPlayerSpectating(p)
					|| game.downedPlayerManager.isDownedPlayer(p) || !p.getWorld().equals(at.getWorld()))
				continue;
			Location body = p.getLocation().add(0, 0.9, 0);
			double dx = body.getX() - at.getX(), dz = body.getZ() - at.getZ(), dy = Math.abs(body.getY() - at.getY());
			if(dx * dx + dz * dz <= PICKUP_RANGE * PICKUP_RANGE && dy <= 1.6)
				return p;
		}
		return null;
	}

	// --------------------------------------------------------------------------------------------------------- effects

	/** The player picked up this power-up. */
	public void collect(Player player, PowerUp powerUp)
	{
		for(Player pl : game.getPlayersAndSpectators())
		{
			pl.sendMessage(Colors.RED + powerUp.getDisplay() + "!");
			// Its own pickup sound, and the announcer calling it out (server pack: mz:powerup_grab_*, mz:announcer_*);
			// without the pack, the old vanilla sound
			if(ResourcePackListener.hasPack(pl))
			{
				String name = powerUp.name().toLowerCase();
				float grab = ConfigManager.getMainConfig().powerUpGrabVolume, announcer = ConfigManager.getMainConfig().powerUpAnnouncerVolume;
				if(grab > 0)
					pl.playSound(pl, "mz:powerup_grab_" + name, SoundCategory.MASTER, grab, 1f);
				if(announcer > 0)
					pl.playSound(pl, "mz:announcer_" + name, SoundCategory.MASTER, announcer, 1f);
			}
			else
				pl.playSound(pl.getLocation(), powerUp.getSound(), 1, 1);
		}
		if(powerUp == PowerUp.NUKE)
			flash();
		switch(powerUp)
		{
			case MAX_AMMO ->
			{
				for(Player pl : game.getPlayersInGame())
					game.getPlayersWeapons(pl).maxAmmo();
			}
			case INSTA_KILL ->
			{
				game.setInstaKill(true);
				startTimer(powerUp, ConfigManager.getMainConfig().instaKillTimer);
			}
			case DOUBLE_POINTS ->
			{
				game.setDoublePoints(true);
				startTimer(powerUp, ConfigManager.getMainConfig().doublePointsTimer);
			}
			case FIRE_SALE ->
			{
				if(!game.isFireSale())
				{
					game.setFireSale(true);
					game.boxManager.FireSale();
				}
				startTimer(powerUp, ConfigManager.getMainConfig().fireSaleTimer);
			}
			case CARPENTER ->
			{
				for(Barrier barrier : game.barrierManager.getBarriers())
					barrier.repairFull();
				// Every player gets 200, as in World at War (doubled during Double points)
				int points = game.isDoublePoints() ? 400 : 200;
				for(Player pl : game.getPlayersInGame())
				{
					PointManager.INSTANCE.addPoints(pl, points);
					PointManager.INSTANCE.notifyPlayer(pl);
				}
			}
			case NUKE ->
			{
				// Every player gets 400 (doubled during Double points)
				int points = game.isDoublePoints() ? 800 : 400;
				for(Player pl : game.getPlayersInGame())
				{
					PointManager.INSTANCE.addPoints(pl, points);
					PointManager.INSTANCE.notifyPlayer(pl);
				}
				game.spawnManager.nuke();
			}
			default ->
			{
			}
		}
	}

	/**
	 * The nuke's white flash: fades in fast, holds a moment, fades away. A title of the pack's full-screen white square
	 * (font mz:flash, glyph U+E000, 256 high: three of them cover any screen); the title's own fade does the rest. Players
	 * without the pack would see boxes instead, so they get no flash.
	 */
	private void flash()
	{
		Title title = Title.title(Component.text("").font(Key.key("mz", "flash")).color(NamedTextColor.WHITE),
				Component.empty(), Title.Times.times(Duration.ofMillis(120), Duration.ofMillis(150), Duration.ofMillis(900)));
		for(Player pl : game.getPlayersAndSpectators())
			if(ResourcePackListener.hasPack(pl))
				pl.showTitle(title);
	}

	/** Runs (or, picked up again while it runs, starts over) for this many seconds: never longer than one full timer. */
	private void startTimer(PowerUp powerUp, int seconds)
	{
		int ticks = Math.max(1, seconds) * 20;
		endsAt.put(powerUp, (long) Bukkit.getCurrentTick() + ticks);
		lengths.put(powerUp, ticks);
		startTask();
	}

	private void end(PowerUp powerUp)
	{
		switch(powerUp)
		{
			case INSTA_KILL -> game.setInstaKill(false);
			case DOUBLE_POINTS -> game.setDoublePoints(false);
			case FIRE_SALE ->
			{
				game.setFireSale(false);
				game.boxManager.FireSale();
			}
			default ->
			{
			}
		}
	}
}
