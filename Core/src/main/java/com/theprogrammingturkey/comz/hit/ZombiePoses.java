package com.theprogrammingturkey.comz.hit;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Crawlers;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.game.SpecialZombies;
import com.theprogrammingturkey.comz.game.ZombieDuck;
import com.theprogrammingturkey.comz.game.ZombieRise;
import com.theprogrammingturkey.comz.game.features.ZombieShock;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Zombie;
import org.bukkit.metadata.MetadataValue;

import java.io.File;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * How every zombie in a match looks, tick by tick, for the last second or so: where it stood and what it was doing, so a
 * shot can be tested against it as the shooter saw it (a moment ago, over the network). The model is the one BetterModel
 * draws (plugins/BetterModel/models), posed the way TacticalMovementPlugin plays it: that plugin says which animation
 * is playing and how far in ("mz_anim"); without it, the same choice is made here.
 */
public final class ZombiePoses
{
	/** The ticks of history kept. */
	static final int HISTORY = 24;
	/** The metadata TacticalMovementPlugin keeps on a zombie: {String[] {anim, overlay}, float[] {time, overlay time, weight}}. */
	public static final String ANIM_META = "mz_anim";

	/** One zombie at one tick. */
	static final class Snap
	{
		int tick;
		double x, y, z, size;
		float bodyYaw, headYaw, pitch;
		String anim = "", overlay;
		float time, overlayTime, overlayWeight;
		ModelFile model;
		private float[] pose;

		float[] pose()
		{
			if(pose == null)
				pose = ZombiePoses.pose(this);
			return pose;
		}
	}

	static final class State
	{
		final Deque<Snap> history = new ArrayDeque<>();
		private String anim = "";
		private float time;
		private double smoothed;
		private Location last;
		private int crawlSince = -1, riseSince = -1, shockSince = -1;
		private int seen;
	}

	private static final Map<UUID, State> STATES = new HashMap<>();
	private static final Map<String, Loaded> MODELS = new HashMap<>();

	private record Loaded(ModelFile model, long modified)
	{
	}

	private ZombiePoses()
	{
	}

	static void start()
	{
		// read the models now, not at the first shot of a match
		COMZombies.scheduleTask(40, () ->
		{
			for(String name : new String[] {"mz_zombie_1", "mz_zombie_2", "mz_zombie_3", "mz_zombie_4", "mz_zombie_5", "mz_giant",
					"mz_screamer", "mz_soldier"})
				model(name);
			long found = MODELS.values().stream().filter(l -> l.model != null).count();
			COMZombies.log.info(found > 0 ? "Shots and the knife are tested against " + found + " zombie models (BetterModel)."
					: "No zombie models in BetterModel/models: shots and the knife use the plain hitbox for players without the mod.");
		});
		COMZombies.scheduleTask(1, 1, ZombiePoses::tick);
	}

	// ------------------------------------------------------------------------------------------------------- models

	private static File modelFolder()
	{
		return new File(COMZombies.getPlugin().getDataFolder().getAbsoluteFile().getParentFile(), "BetterModel/models");
	}

	/** A model by file name, read when first wanted and again if the file changes; null if it isn't there or can't be read. */
	private static ModelFile model(String name)
	{
		Loaded loaded = MODELS.get(name);
		int now = Bukkit.getCurrentTick();
		if(loaded != null && now % 200 != 0)
			return loaded.model;
		File file = new File(modelFolder(), name + ".bbmodel");
		long modified = file.isFile() ? file.lastModified() : 0;
		if(loaded != null && loaded.modified == modified)
			return loaded.model;
		ModelFile model = null;
		if(modified != 0)
		{
			try(Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8))
			{
				model = ModelFile.read(reader);
			}
			catch(Exception e)
			{
				COMZombies.log.warning("Could not read the zombie model " + file + " (shots use the plain hitbox): " + e);
			}
		}
		MODELS.put(name, new Loaded(model, modified));
		return model;
	}

	/** The model this zombie wears: its kind's own, or one of the five looks by its entity id (as the mod and plugin pick). */
	private static ModelFile modelFor(Zombie zombie)
	{
		String kind = SpecialZombies.kindOf(zombie);
		ModelFile model = kind == null ? null : model("mz_" + kind);
		if(model == null)
			model = model("mz_zombie_" + variant(zombie.getEntityId(), 5, 7));
		return model != null ? model : model("mz_zombie");
	}

	/** Which of an animation's styles a zombie uses (1..count), as the mod and TacticalMovementPlugin choose. */
	static int variant(int entityId, int count, int salt)
	{
		return Math.floorMod(entityId * 31 + salt * 17, count) + 1;
	}

	// ------------------------------------------------------------------------------------------------------- history

	private static void tick()
	{
		int now = Bukkit.getCurrentTick();
		for(Game game : GameManager.INSTANCE.getGames())
		{
			if(game.getStatus() != Game.GameStatus.INGAME)
				continue;
			for(Mob mob : game.spawnManager.getEntities())
				if(mob instanceof Zombie zombie && zombie.isValid() && !zombie.isDead() && zombie.isAdult())
					record(zombie, now);
		}
		for(Iterator<State> it = STATES.values().iterator(); it.hasNext(); )
			if(now - it.next().seen > HISTORY)
				it.remove();
	}

	/** Notes how a zombie is this tick (once a tick). */
	static State record(Zombie zombie, int now)
	{
		State s = STATES.computeIfAbsent(zombie.getUniqueId(), k -> new State());
		Snap last = s.history.peekLast();
		if(last != null && last.tick == now)
			return s;
		s.seen = now;
		Location at = zombie.getLocation();
		double moved = s.last == null || s.last.getWorld() != at.getWorld() ? 0
				: Math.hypot(at.getX() - s.last.getX(), at.getZ() - s.last.getZ());
		s.last = at;
		s.smoothed += ((moved > 1.5 ? 0 : moved) - s.smoothed) * 0.35;

		Snap snap = s.history.size() >= HISTORY ? s.history.pollFirst() : new Snap();
		snap.pose = null;
		snap.tick = now;
		snap.x = at.getX();
		snap.y = at.getY();
		snap.z = at.getZ();
		snap.bodyYaw = zombie.getBodyYaw();
		snap.headYaw = wrap(at.getYaw() - zombie.getBodyYaw());
		snap.pitch = at.getPitch();
		AttributeInstance scale = zombie.getAttribute(Attribute.SCALE);
		// (a ducking zombie is shrunk to get through, but drawn full size)
		double own = ZombieDuck.isDucking(zombie) || scale == null ? 1 : scale.getValue();
		snap.size = own * SpecialZombies.size(zombie);
		snap.model = modelFor(zombie);
		animate(zombie, s, snap, now);
		s.history.addLast(snap);
		return s;
	}

	private static float wrap(float degrees)
	{
		float d = degrees % 360;
		return d >= 180 ? d - 360 : d < -180 ? d + 360 : d;
	}

	/** What it is playing this tick. */
	private static void animate(Zombie zombie, State s, Snap snap, int now)
	{
		snap.overlay = null;
		snap.overlayTime = 0;
		snap.overlayWeight = 0;
		// what TacticalMovementPlugin is playing on it, when it says
		for(MetadataValue value : zombie.getMetadata(ANIM_META))
		{
			if(value.value() instanceof Object[] held && held.length >= 2 && held[0] instanceof String[] names
					&& held[1] instanceof float[] times && names.length >= 2 && times.length >= 3 && names[0] != null
					&& !names[0].isEmpty())
			{
				snap.anim = names[0];
				snap.time = times[0];
				if(names[1] != null && !names[1].isEmpty())
				{
					snap.overlay = names[1];
					snap.overlayTime = times[1];
					snap.overlayWeight = times[2];
				}
				return;
			}
		}

		int id = zombie.getEntityId();
		double spd = s.smoothed;
		boolean crawler = Crawlers.isCrawler(zombie);
		boolean ducking = !crawler && ZombieDuck.isDucking(zombie);
		String shock = null;
		for(MetadataValue value : zombie.getMetadata(ZombieShock.META))
			shock = value.asString();
		String wanted;
		float rate = 1;
		s.riseSince = ZombieRise.isRising(zombie) ? (s.riseSince < 0 ? now : s.riseSince) : -1;
		s.crawlSince = crawler ? (s.crawlSince < 0 ? now : s.crawlSince) : -1;
		s.shockSince = shock != null ? (s.shockSince < 0 ? now : s.shockSince) : -1;
		ModelFile.Animation fall = snap.model == null ? null : snap.model.animations.get("crawl_fall");
		if(s.riseSince >= 0)
			wanted = "rise";
		else if(shock != null && !crawler)
			wanted = shock;
		else if(crawler && fall != null && (now - s.crawlSince) / 20.0F < fall.length)
			wanted = "crawl_fall";
		else if(crawler)
		{
			if(spd < 0.012)
				wanted = "crawl_idle_" + variant(id, 2, 4);
			else if(spd < 0.05)
			{
				wanted = "crawl_" + variant(id, 3, 5);
				rate = clamp(spd / 0.035, 0.4, 2.0);
			}
			else
			{
				wanted = "crawl_fast_" + variant(id, 3, 6);
				rate = clamp(spd / 0.07, 0.6, 2.0);
			}
		}
		else if(ducking)
		{
			wanted = spd < 0.012 ? "duck_idle" : "duck_walk";
			rate = spd < 0.012 ? 1 : clamp(spd / 0.07, 0.5, 2.0);
		}
		else if(spd < 0.012)
			wanted = "idle_" + variant(id, 3, 1);
		else if(spd < 0.15)
		{
			wanted = "walk_" + variant(id, 4, 2);
			rate = clamp(spd / 0.1125, 0.4, 2.0);
		}
		else
		{
			wanted = "sprint_" + variant(id, 4, 3);
			rate = clamp(spd / 0.225, 0.6, 2.0);
		}
		if(wanted.equals(s.anim))
			s.time += rate / 20.0F;
		else
			s.time = 0;
		s.anim = wanted;
		snap.anim = wanted;
		snap.time = wanted.equals("rise") ? (now - s.riseSince) / 20.0F : wanted.equals("crawl_fall") ? (now - s.crawlSince) / 20.0F : s.time;

		if(snap.model == null || ducking || wanted.equals("crawl_fall") || wanted.equals("rise") || shock != null)
			return;
		// a special zombie's act, else the claw
		for(MetadataValue value : zombie.getMetadata(SpecialZombies.ACT_META))
		{
			String[] act = value.asString().split("@");
			ModelFile.Animation a = act.length == 2 ? snap.model.animations.get(act[0]) : null;
			float t = a == null ? -1 : (now - Integer.parseInt(act[1])) / 20.0F;
			if(a != null && !crawler && t >= 0 && t <= a.length)
			{
				snap.overlay = act[0];
				snap.overlayTime = t;
				snap.overlayWeight = smooth(Math.min(1, Math.min(t / 0.12F, (a.length - t) / 0.2F)));
				return;
			}
		}
		for(MetadataValue value : zombie.getMetadata("mz_swing"))
		{
			float swing = (now - value.asInt()) / 6.0F;
			String name = crawler ? "crawl_attack" : "attack";
			ModelFile.Animation a = snap.model.animations.get(name);
			if(a != null && swing > 0 && swing < 1)
			{
				snap.overlay = name;
				snap.overlayTime = swing * a.length;
				snap.overlayWeight = (float) Math.min(1, Math.sin(swing * Math.PI) * 3);
			}
		}
	}

	/** The pose of a snapshot: its animation, whatever plays over it, and its head turned the way it looks. */
	private static float[] pose(Snap s)
	{
		ModelFile m = s.model;
		float[] out = m.restPose();
		ModelFile.Animation anim = m.animations.get(s.anim);
		if(anim != null)
			for(int b = 0; b < m.bones.size(); b++)
				anim.sample(b, s.time, out, b * ModelFile.PER_BONE);
		ModelFile.Animation over = s.overlay == null ? null : m.animations.get(s.overlay);
		if(over != null)
		{
			float[] tmp = new float[ModelFile.PER_BONE];
			for(int b = 0; b < m.bones.size(); b++)
			{
				if(!over.keys(b))
					continue;
				over.sample(b, s.overlayTime, tmp, 0);
				for(int i = 0; i < 6; i++)
					out[b * ModelFile.PER_BONE + i] += (tmp[i] - out[b * ModelFile.PER_BONE + i]) * s.overlayWeight;
			}
		}
		Integer head = m.boneIndex.get("hi_head");
		if(head != null && !s.anim.equals("crawl_fall") && !s.anim.equals("rise"))
		{
			float k = s.anim.startsWith("crawl") || s.anim.startsWith("duck") ? 0.5F : 1.0F;
			out[head * ModelFile.PER_BONE] += -s.pitch * k;
			out[head * ModelFile.PER_BONE + 1] += -Math.max(-70, Math.min(70, s.headYaw)) * k;
		}
		return out;
	}

	/** How a zombie was {@code ticksAgo} ticks ago (as near as is kept), or null when it has no model to be hit on. */
	static Snap snapshot(Zombie zombie, int ticksAgo)
	{
		if(!zombie.isAdult())
			return null;
		int now = Bukkit.getCurrentTick();
		State s = record(zombie, now);
		Snap found = null;
		for(Iterator<Snap> it = s.history.descendingIterator(); it.hasNext(); )
		{
			found = it.next();
			if(found.tick <= now - ticksAgo)
				break;
		}
		return found == null || found.model == null || !found.model.animations.containsKey(found.anim) ? null : found;
	}

	/** Every snapshot kept of a zombie, newest first. */
	static Iterable<Snap> history(Zombie zombie)
	{
		State s = record(zombie, Bukkit.getCurrentTick());
		return () -> s.history.descendingIterator();
	}

	private static float clamp(double v, double lo, double hi)
	{
		return (float) Math.max(lo, Math.min(hi, v));
	}

	private static float smooth(float x)
	{
		x = Math.max(0, Math.min(1, x));
		return x * x * (3 - 2 * x);
	}
}
