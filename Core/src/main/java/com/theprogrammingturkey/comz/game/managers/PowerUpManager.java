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
 * <p>
 * <b>Its hum</b>: each kind has its own looping hum (mz:powerup_hum_&lt;power-up&gt;_* in the server pack; made by
 * resourcepack/make_powerup_hums.py), heard by players with the pack from where the drop is. Minecraft can't change the
 * volume of a playing sound, so, like the barrier repair loop, it is half-second pieces played back to back: _in fades it in
 * over the first two, then _seg_k, and when it is picked up or gone _out_k fades it away from where it got to.
 * <p>
 * <b>In effect</b>, each power-up has its own sound too, for everyone in the match with the pack (mz:powerup_active_*;
 * resourcepack/make_powerup_active.py): Max Ammo (the shortest) and Carpenter play once; Insta-kill, Double points and
 * Fire sale loop for as long as their timer runs; the Nuke loops until the last zombie it set alight has dropped. The
 * loops are pieces played back to back like the hum, fading out (_out_k) when the power-up ends. Each starts once the
 * announcer has called the power-up out ({@link #announcerTicks}), so the two don't talk over each other.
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

	/** The hum: ticks per piece, pieces in the loop, and pieces the fade-in covers: must match make_powerup_hums.py. */
	private static final int HUM_SEGMENT_TICKS = 10, HUM_SEGMENTS = 8, HUM_IN_SEGMENTS = 2;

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
		/** The hum's next piece (-1 before it has started) and the age it is due at; stopped once it has faded out. */
		int humSegment = -1;
		int humDue;
		boolean humStopped;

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
			hum();
			return true;
		}

		/** Its hum: faded in, then one half-second piece after another, from where it is now. */
		void hum()
		{
			if(humStopped || age < humDue)
				return;
			String base = "mz:powerup_hum_" + type.name().toLowerCase();
			if(humSegment < 0)
			{
				hear(where(), base + "_in");
				humSegment = HUM_IN_SEGMENTS;
				humDue = age + HUM_IN_SEGMENTS * HUM_SEGMENT_TICKS;
				return;
			}
			hear(where(), base + "_seg_" + humSegment);
			humSegment = (humSegment + 1) % HUM_SEGMENTS;
			humDue = age + HUM_SEGMENT_TICKS;
		}

		/** Picked up or gone: the piece playing runs out, and in place of the next one the hum fades away. */
		void humOut()
		{
			if(humStopped)
				return;
			humStopped = true;
			if(humSegment < 0)
				return; // it never started
			Location at = where();
			String sound = "mz:powerup_hum_" + type.name().toLowerCase() + "_out_" + humSegment;
			int wait = Math.max(0, humDue - age);
			if(wait == 0)
				hear(at, sound);
			else
				Bukkit.getScheduler().runTaskLater(COMZombies.getPlugin(), () -> hear(at, sound), wait);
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
			humOut();
			model.remove();
			aura.remove();
		}
	}

	/**
	 * A piece of a drop's hum, for the players near it with the server pack (without it there is nothing to hear, and the
	 * client would only log that the sound is missing). powerUps.humVolume: Minecraft hears a sound out to 16 x its volume
	 * blocks, so below 1 it also carries less far.
	 */
	private static void hear(Location at, String sound)
	{
		float volume = (float) setting("humVolume", 1.0);
		org.bukkit.World world = at.getWorld();
		if(volume <= 0 || world == null || Bukkit.getWorld(world.getUID()) == null)
			return; // off, or the arena copy is gone
		double range = 16 * Math.max(1, volume) + 2;
		for(Player p : world.getPlayers())
			if(ResourcePackListener.hasPack(p) && p.getLocation().distanceSquared(at) <= range * range)
				p.playSound(at, sound, SoundCategory.MASTER, volume, 1f);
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

	/** A power-up's sound while it is in effect: when it begins (once the announcer is done), the next piece (-1 before
	 * it has started), when it is due, whether it is to fade out there, and whether it is a one-shot (played once). */
	private static final class Active
	{
		final long begins;
		final boolean once;
		int segment = -1;
		long due;
		boolean stopping;

		Active(long begins, boolean once)
		{
			this.begins = begins;
			this.once = once;
			this.due = begins;
		}
	}

	/**
	 * How long each power-up's announcer line runs (ticks): its sound in effect waits for it, so the two don't talk over
	 * each other. Measured from the pack's mz:announcer_* (resourcepack/make_announcer.py): where the voice and its echo
	 * have fallen 30 dB, the loop's own one-second fade-in covering what is left. Measure again if the lines are remade.
	 * No wait when the announcer is turned off (powerUpAnnouncerVolume 0).
	 */
	private static int announcerTicks(PowerUp powerUp)
	{
		if(ConfigManager.getMainConfig().powerUpAnnouncerVolume <= 0)
			return 0;
		return switch(powerUp)
		{
			case MAX_AMMO -> 75;
			case INSTA_KILL -> 67;
			case DOUBLE_POINTS -> 76;
			case NUKE -> 73;
			case CARPENTER -> 66;
			case FIRE_SALE -> 61;
			default -> 0;
		};
	}

	/** The power-ups sounding now (the looping ones). */
	private final Map<PowerUp, Active> active = new EnumMap<>(PowerUp.class);
	/** The Nuke's sound runs at least this long, even with nothing to burn. */
	private static final int NUKE_SOUND_MIN_TICKS = 40;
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
		active.clear();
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
				// its sprite left where it was, popping up and fading away
				com.theprogrammingturkey.comz.game.features.PowerUpPickupFx.play(d.where(), d.type, game.getPlayersAndSpectators());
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
		tickActive(now);
		if(drops.isEmpty() && endsAt.isEmpty() && active.isEmpty())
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
				// every zombie out set alight, one after another, burning a moment, then dropping (ZombieBurn)
				com.theprogrammingturkey.comz.game.features.ZombieBurn.nuke(game);
			}
			default ->
			{
			}
		}
		startActive(powerUp);
	}

	// ---------------------------------------------------------------------------------------------- sounds in effect

	/** Its sound in effect starts once the announcer is done (Max Ammo and Carpenter: plays once). Picked up again while
	 * it plays (or waits to), it carries on. */
	private void startActive(PowerUp powerUp)
	{
		switch(powerUp)
		{
			case MAX_AMMO, CARPENTER, INSTA_KILL, DOUBLE_POINTS, FIRE_SALE, NUKE ->
			{
				Active a = active.get(powerUp);
				if(a == null)
					active.put(powerUp, new Active(Bukkit.getCurrentTick() + announcerTicks(powerUp),
							powerUp == PowerUp.MAX_AMMO || powerUp == PowerUp.CARPENTER));
				else
					a.stopping = false;
				startTask();
			}
			default ->
			{
			}
		}
	}

	/** Each sounding power-up's next piece, when it is due; the Nuke's ends once nothing it set alight is left burning. */
	private void tickActive(long now)
	{
		for(Iterator<Map.Entry<PowerUp, Active>> it = active.entrySet().iterator(); it.hasNext(); )
		{
			Map.Entry<PowerUp, Active> e = it.next();
			PowerUp powerUp = e.getKey();
			Active a = e.getValue();
			if(powerUp == PowerUp.NUKE && !a.stopping && now - a.begins >= NUKE_SOUND_MIN_TICKS
					&& !com.theprogrammingturkey.comz.game.features.ZombieBurn.nuking(game))
				a.stopping = true;
			if(now < a.due)
				continue;
			String base = "mz:powerup_active_" + powerUp.name().toLowerCase();
			if(a.once)
			{
				hearActive(base);
				it.remove();
				continue;
			}
			if(a.stopping)
			{
				// The piece playing runs out, and in place of the next one the sound fades away
				if(a.segment >= 0)
					hearActive(base + "_out_" + a.segment);
				it.remove();
				continue;
			}
			if(a.segment < 0)
			{
				hearActive(base + "_in");
				a.segment = HUM_IN_SEGMENTS;
				a.due = now + (long) HUM_IN_SEGMENTS * HUM_SEGMENT_TICKS;
				continue;
			}
			hearActive(base + "_seg_" + a.segment);
			a.segment = (a.segment + 1) % HUM_SEGMENTS;
			a.due += HUM_SEGMENT_TICKS;
			if(a.due <= now)
				a.due = now + HUM_SEGMENT_TICKS; // the server stalled: carry on from here rather than catch up
		}
	}

	/** One piece of a power-up's sound for everyone in the match with the pack, following each of them around. */
	private void hearActive(String sound)
	{
		float volume = (float) setting("activeVolume", 0.8);
		if(volume <= 0)
			return;
		for(Player pl : game.getPlayersAndSpectators())
			if(pl.isOnline() && ResourcePackListener.hasPack(pl))
				pl.playSound(pl, sound, SoundCategory.MASTER, volume, 1f);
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
		Active a = active.get(powerUp);
		if(a != null)
			a.stopping = true;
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
