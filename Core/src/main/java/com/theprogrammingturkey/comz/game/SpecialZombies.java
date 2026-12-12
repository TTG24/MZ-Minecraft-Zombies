package com.theprogrammingturkey.comz.game;

import com.theprogrammingturkey.comz.COMZombies;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The special zombies, mixed in with the ordinary ones from a round on (config.gameSettings.specialZombies):
 * <ul>
 * <li><b>screamer</b>: when it sees a player it screams, and every ordinary zombie (soldiers too) within screamRange starts
 * sprinting for alertSeconds. It spits bile at a player within spitRange (not in clawing reach): a hit of damage and
 * a few seconds of blurred (nauseous) vision, unless they step out of the way. Never sprints.</li>
 * <li><b>giant</b>: drawn 1.2x the size (its body is a zombie's, so it fits through windows and doors; shots count
 * against its drawn size), with giantHealth times the health. Never sprints.</li>
 * <li><b>soldier</b>: an ordinary zombie in armour: body hits do soldierBodyArmor of their damage, headshots the full.
 * May sprint like any zombie.</li>
 * <li><b>denizen</b>: a fast crawling fog creature, never in a round's roll: {@link Denizens} brings them out of thick fog.</li>
 * </ul>
 * How each looks: its kind is the "mz_kind" metadata (MZMovementPlugin gives players without the mod the BetterModel
 * mz_&lt;kind&gt; model) and an item in its head slot whose model is mz:special_&lt;kind&gt; (empty in the pack, never seen;
 * the client mod reads it, as equipment reaches every client by itself). Their own animations (scream, spit): the
 * "tacticalmovement:zombie_act" message to players with the mod (entity id int, action byte: 1 scream, 2 spit, 3 the
 * denizen's latch_leap), and the
 * "mz_act" metadata ("scream@tick") for MZMovementPlugin.
 */
public final class SpecialZombies
{
	public static final String SCREAMER = "screamer", GIANT = "giant", SOLDIER = "soldier", DENIZEN = "denizen";
	public static final String META = "mz_kind";
	public static final String ACT_META = "mz_act";
	public static final String CHANNEL = "tacticalmovement:zombie_act";
	private static final String[] KINDS = {GIANT, SCREAMER, SOLDIER};
	/** The giant is drawn this much bigger than its body (the mod's ZombieKinds.scale, MZMovementPlugin's scaleFor). */
	public static final double GIANT_SIZE = 1.2;
	private static final double SEND_RANGE = 96;
	private static final int SCREAM_TICKS = 36, SPIT_TICKS = 14, SPIT_LAUNCH = 6;

	private static final class State
	{
		long busyUntil;
		long nextScream;
		long nextSpit;
		Player facing;
	}

	private static final Map<UUID, State> STATES = new HashMap<>();
	/** Zombies a scream set sprinting: until when (server tick). */
	private static final Map<Mob, Long> ALERTED = new HashMap<>();
	/** The next zombie's kind, whatever the roll says ("" = an ordinary one): /z debug zombie. */
	public static String forceNext;
	/** Every kind there is. */
	public static final java.util.List<String> ALL = java.util.List.of(SCREAMER, GIANT, SOLDIER, DENIZEN);
	/** True while a spit's damage is being dealt (EntityListener: no claw growl for it). */
	public static boolean spitting;

	private SpecialZombies()
	{
	}

	public static void start(Plugin plugin)
	{
		plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
		Bukkit.getScheduler().runTaskTimer(plugin, SpecialZombies::tick, 20L, 2L);
	}

	// ---------------------------------------------------------------------------------------------------- settings

	private static ConfigurationSection settings()
	{
		return COMZombies.getPlugin().getConfig().getConfigurationSection("config.gameSettings.specialZombies");
	}

	private static double setting(String key, double def)
	{
		ConfigurationSection s = settings();
		return s == null ? def : s.getDouble(key, def);
	}

	// ---------------------------------------------------------------------------------------------------- spawning

	/** The kind a zombie spawning in this round should be (by each kind's chance), or null for an ordinary one. */
	public static String roll(Game game, int wave)
	{
		if(forceNext != null)
		{
			String kind = forceNext;
			forceNext = null;
			return kind.isEmpty() ? null : kind;
		}
		ConfigurationSection s = settings();
		if(s == null || !s.getBoolean("enabled", true))
			return null;
		double r = COMZombies.rand.nextDouble() * 100;
		for(String kind : KINDS)
		{
			ConfigurationSection k = s.getConfigurationSection(kind);
			if(k == null)
				continue;
			int from = k.getInt("fromRound", 5);
			if(wave < from)
				continue;
			double chance = Math.min(k.getDouble("maxChance", 20), k.getDouble("chance", 3) + k.getDouble("chancePerRound", 0.5) * (wave - from));
			int maxAlive = k.getInt("maxAlive", 0);
			if(r < chance && (maxAlive <= 0 || alive(game, kind) < maxAlive))
				return kind;
			r -= chance;
		}
		return null;
	}

	private static int alive(Game game, String kind)
	{
		int n = 0;
		for(Mob m : game.spawnManager.getEntities())
			if(kind.equals(kindOf(m)))
				n++;
		return n;
	}

	/** Makes a just-spawned zombie this kind: marked, toughened, and given its head marker. */
	public static void apply(Zombie zombie, String kind, float health)
	{
		zombie.setMetadata(META, new FixedMetadataValue(COMZombies.getPlugin(), kind));
		if(SCREAMER.equals(kind))
			SCREAMERS.add(zombie.getUniqueId());
		if(GIANT.equals(kind))
		{
			float h = (float) (health * setting("giantHealth", 1.5));
			var attr = zombie.getAttribute(com.theprogrammingturkey.comz.util.ApiCompat.MAX_HEALTH);
			if(attr != null)
				attr.setBaseValue(Math.min(h, 1024));
			zombie.setHealth(Math.min(h, 1024));
			// A slower swing (Mining Fatigue lengthens it): the mod plays its overhead smash over the swing
			zombie.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, PotionEffect.INFINITE_DURATION, 2, false, false, false));
		}
		mark(zombie);
	}

	/** Puts its kind's marker in its head slot (again, after its equipment is cleared). */
	public static void mark(Zombie zombie)
	{
		String kind = kindOf(zombie);
		EntityEquipment eq = zombie.getEquipment();
		if(kind == null || eq == null)
			return;
		ItemStack marker = new ItemStack(Material.PAPER);
		ItemMeta meta = marker.getItemMeta();
		meta.setItemModel(new NamespacedKey("mz", "special_" + kind));
		marker.setItemMeta(meta);
		eq.setHelmet(marker);
		eq.setHelmetDropChance(0f);
	}

	/** Screamers' ids: the tick only looks at these, instead of reading every zombie's metadata. */
	private static final java.util.Set<java.util.UUID> SCREAMERS = new java.util.HashSet<>();

	/** Its kind (screamer, giant, soldier), or null for an ordinary zombie. */
	public static String kindOf(Entity e)
	{
		for(var v : e.getMetadata(META))
			return v.asString();
		return null;
	}

	/** May this zombie be made a sprinter (by the round's roll, or a scream)? Screamers and giants never sprint. */
	public static boolean maySprint(Entity e)
	{
		String kind = kindOf(e);
		return kind == null || SOLDIER.equals(kind);
	}

	/** How much bigger it is drawn than its body (1 but for the giant). */
	public static double size(Entity e)
	{
		return GIANT.equals(kindOf(e)) ? GIANT_SIZE : 1.0;
	}

	/** The damage a hit does to it: a soldier's armour takes part of a body hit (headshots land in full). */
	public static float armoured(Mob mob, float damage, boolean headshot)
	{
		if(headshot || !SOLDIER.equals(kindOf(mob)))
			return damage;
		if(COMZombies.rand.nextInt(3) == 0)
			mob.getWorld().playSound(mob.getLocation(), "mz:soldier_armor_hit", SoundCategory.HOSTILE, 0.9f,
					0.9f + COMZombies.rand.nextFloat() * 0.2f);
		return (float) (damage * setting("soldierBodyArmor", 0.5));
	}

	/** Busy with its own act (screaming, spitting): it stands still, facing who it is at. */
	public static boolean isBusy(Mob mob)
	{
		State s = STATES.get(mob.getUniqueId());
		if(s == null || Bukkit.getCurrentTick() >= s.busyUntil)
			return false;
		if(s.facing != null && s.facing.isValid() && s.facing.getWorld() == mob.getWorld())
			mob.lookAt(s.facing);
		return true;
	}

	// ------------------------------------------------------------------------------------------------------ ticking

	private static void tick()
	{
		long now = Bukkit.getCurrentTick();
		for(Game game : GameManager.INSTANCE.getGames())
		{
			if(game.getStatus() != Game.GameStatus.INGAME)
				continue;
			for(Mob mob : new java.util.ArrayList<>(game.spawnManager.getEntities()))
				if(SCREAMERS.contains(mob.getUniqueId()) && SCREAMER.equals(kindOf(mob)) && mob.isValid() && mob.hasAI() && !Crawlers.isCrawler(mob))
					screamer(game, mob, now);
		}
		if(now % 200 == 0)
			SCREAMERS.removeIf(id -> !(Bukkit.getEntity(id) instanceof Mob m) || !m.isValid());
		// Alerted zombies calm down again
		for(var it = ALERTED.entrySet().iterator(); it.hasNext(); )
		{
			var e = it.next();
			Mob m = e.getKey();
			if(!m.isValid())
			{
				it.remove();
				continue;
			}
			if(now >= e.getValue())
			{
				it.remove();
				setSpeed(m, 1 / 1.25f);
				m.removeMetadata(ZombieSounds.SPRINTER, COMZombies.getPlugin());
			}
		}
		if(now % 200 == 0)
			STATES.keySet().removeIf(id -> !(Bukkit.getEntity(id) instanceof Mob m) || !m.isValid());
	}

	private static void screamer(Game game, Mob mob, long now)
	{
		State s = STATES.computeIfAbsent(mob.getUniqueId(), k -> new State());
		if(now < s.busyUntil)
			return;
		Location eye = mob.getEyeLocation();
		double screamRange = setting("screamRange", 16), spitRange = setting("spitRange", 5);
		Player target = null;
		double best = Double.MAX_VALUE;
		for(Player p : game.getPlayersInGame())
		{
			if(!p.isOnline() || p.getWorld() != mob.getWorld() || game.downedPlayerManager.isDownedPlayer(p)
					|| p.getGameMode() == org.bukkit.GameMode.SPECTATOR)
				continue;
			double d = p.getEyeLocation().distance(eye);
			if(d < best && d <= screamRange && sees(eye, p.getEyeLocation()))
			{
				best = d;
				target = p;
			}
		}
		if(target == null)
			return;
		if(now >= s.nextScream)
		{
			s.nextScream = now + (long) (setting("screamCooldownSeconds", 20) * 20);
			s.nextSpit = Math.max(s.nextSpit, now + SCREAM_TICKS + 10);
			scream(game, mob, target, s, now);
			return;
		}
		// Spits at a player near enough, but not one it could just claw
		if(now >= s.nextSpit && best <= spitRange && !ZombiePathing.inReach(mob, target))
		{
			s.nextSpit = now + (long) (setting("spitCooldownSeconds", 4) * 20);
			spit(game, mob, target, s, now);
		}
	}

	private static boolean sees(Location from, Location to)
	{
		Vector d = to.toVector().subtract(from.toVector());
		double len = d.length();
		if(len < 0.1)
			return true;
		RayTraceResult r = from.getWorld().rayTraceBlocks(from, d.normalize(), len, org.bukkit.FluidCollisionMode.NEVER, true);
		return r == null || r.getHitBlock() == null;
	}

	/** Screams: stands still, rears back; every ordinary zombie and soldier near enough starts sprinting for a while. */
	private static void scream(Game game, Mob mob, Player at, State s, long now)
	{
		s.busyUntil = now + SCREAM_TICKS;
		s.facing = at;
		act(mob, 1, "scream");
		mob.getWorld().playSound(mob.getLocation(), "mz:screamer_scream", SoundCategory.HOSTILE, 3.0f, 0.95f + COMZombies.rand.nextFloat() * 0.1f);
		final long match = game.getMatchGeneration();
		COMZombies.scheduleTask(8, () ->
		{
			if(!mob.isValid() || game.getMatchGeneration() != match || game.getStatus() != Game.GameStatus.INGAME)
				return;
			Location mouth = mob.getEyeLocation();
			mob.getWorld().spawnParticle(Particle.SONIC_BOOM, mouth.clone().add(mouth.getDirection().multiply(0.6)), 1);
			double range = setting("screamRange", 16);
			long until = Bukkit.getCurrentTick() + (long) (setting("alertSeconds", 15) * 20);
			for(Mob other : game.spawnManager.getEntities())
			{
				if(other == mob || !other.isValid() || !(other instanceof Zombie z) || !maySprint(other) || Crawlers.isCrawler(other)
						|| other.getWorld() != mob.getWorld() || other.getLocation().distanceSquared(mob.getLocation()) > range * range)
					continue;
				if(ALERTED.containsKey(other))
				{
					ALERTED.put(other, until); // screamed at again: longer
					continue;
				}
				if(other.hasMetadata(ZombieSounds.SPRINTER))
					continue; // a sprinter already
				setSpeed(other, 1.25f);
				ZombieSounds.markSprinter(z);
				ALERTED.put(other, until);
			}
		});
	}

	/** Spits: pulls back, thrusts its head forward and a glob of bile flies at the player. Step aside and it misses. */
	private static void spit(Game game, Mob mob, Player at, State s, long now)
	{
		s.busyUntil = now + SPIT_TICKS;
		s.facing = at;
		act(mob, 2, "spit");
		final long match = game.getMatchGeneration();
		COMZombies.scheduleTask(SPIT_LAUNCH, () ->
		{
			if(!mob.isValid() || !at.isOnline() || game.getMatchGeneration() != match || game.getStatus() != Game.GameStatus.INGAME
					|| at.getWorld() != mob.getWorld())
				return;
			mob.getWorld().playSound(mob.getLocation(), "mz:screamer_spit", SoundCategory.HOSTILE, 1.4f, 0.95f + COMZombies.rand.nextFloat() * 0.1f);
			Location from = mob.getEyeLocation().add(mob.getEyeLocation().getDirection().multiply(0.4)).add(0, -0.25, 0);
			Location aim = at.getLocation().add(0, at.getHeight() * 0.7, 0);
			fly(game, mob, at, from.toVector(), aim.toVector(), match);
		});
	}

	/** The glob in flight (0.7 blocks a tick); a hit if the player is still within a block of where it was aimed. */
	private static void fly(Game game, Mob mob, Player target, Vector from, Vector to, long match)
	{
		Vector step = to.clone().subtract(from);
		double len = step.length();
		int ticks = Math.max(1, (int) Math.ceil(len / 0.7));
		step.multiply(1.0 / ticks);
		Particle.DustOptions bile = new Particle.DustOptions(Color.fromRGB(150, 190, 40), 1.4f);
		org.bukkit.World world = mob.getWorld();
		int[] n = {0};
		int[] task = new int[1];
		Vector pos = from.clone();
		task[0] = COMZombies.scheduleTask(0, 1, () ->
		{
			if(game.getMatchGeneration() != match || game.getStatus() != Game.GameStatus.INGAME)
			{
				Bukkit.getScheduler().cancelTask(task[0]);
				return;
			}
			for(int i = 0; i < 3; i++)
			{
				Vector p = pos.clone().add(step.clone().multiply(i / 3.0));
				world.spawnParticle(Particle.DUST, p.getX(), p.getY(), p.getZ(), 2, 0.04, 0.04, 0.04, 0, bile);
			}
			pos.add(step);
			if(++n[0] < ticks)
				return;
			Bukkit.getScheduler().cancelTask(task[0]);
			world.spawnParticle(Particle.ITEM_SLIME, pos.getX(), pos.getY(), pos.getZ(), 14, 0.25, 0.25, 0.25, 0.05);
			world.playSound(pos.toLocation(world), org.bukkit.Sound.BLOCK_SLIME_BLOCK_BREAK, SoundCategory.HOSTILE, 0.8f, 1.3f);
			boolean hit = target.isOnline() && target.getWorld() == world && !game.downedPlayerManager.isDownedPlayer(target)
					&& target.getBoundingBox().expand(0.5).contains(pos);
			if(!hit || !mob.isValid())
				return;
			DamageSource source = DamageSource.builder(DamageType.SPIT).withDirectEntity(mob).build();
			spitting = true;
			com.theprogrammingturkey.comz.util.PeacefulArenaMobs.dealingCheckedHit = true;
			try
			{
				target.damage(1, source); // EntityListener applies the arena's zombie damage, perks and downing
			}
			finally
			{
				spitting = false;
				com.theprogrammingturkey.comz.util.PeacefulArenaMobs.dealingCheckedHit = false;
			}
			int seconds = (int) setting("spitBlurSeconds", 5);
			if(seconds > 0)
				blur(target, seconds * 20 + 40);
			game.spawnManager.markActive(mob);
		});
	}

	/**
	 * Nausea at full strength at once. Minecraft fades nausea in over 7.5 seconds, longer than a spit's lasts, so the
	 * screen never got much past half green. A client skips the fade only for an "effect changed" message about an effect
	 * it doesn't have yet: so one tick short is given first, taken off the client alone, then lengthened.
	 */
	private static void blur(Player player, int ticks)
	{
		player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, ticks - 1, 0, false, false, true));
		player.sendPotionEffectChangeRemove(player, PotionEffectType.NAUSEA);
		player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, ticks, 0, false, false, true));
	}

	/** Plays its act for everyone: the mod's animation, and the BetterModel one (metadata) for the rest. */
	public static void act(Mob mob, int action, String name)
	{
		mob.setMetadata(ACT_META, new FixedMetadataValue(COMZombies.getPlugin(), name + "@" + Bukkit.getCurrentTick()));
		byte[] data = ByteBuffer.allocate(5).putInt(mob.getEntityId()).put((byte) action).array();
		for(Player p : mob.getWorld().getPlayers())
			if(com.theprogrammingturkey.comz.util.ModChannels.has(p, CHANNEL) && p.getLocation().distanceSquared(mob.getLocation()) <= SEND_RANGE * SEND_RANGE)
				p.sendPluginMessage(COMZombies.getPlugin(), CHANNEL, data);
	}

	private static void setSpeed(Mob mob, float mult)
	{
		var attr = mob.getAttribute(com.theprogrammingturkey.comz.util.ApiCompat.MOVEMENT_SPEED);
		if(attr != null)
			attr.setBaseValue(attr.getBaseValue() * mult);
	}

	/** Forgets a zombie (it died, or the match ended). */
	public static void forget(Mob mob)
	{
		STATES.remove(mob.getUniqueId());
		ALERTED.remove(mob);
	}
}
