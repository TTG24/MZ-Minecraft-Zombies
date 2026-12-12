package com.theprogrammingturkey.comz.hit;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Crawlers;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.SpecialZombies;
import com.theprogrammingturkey.comz.game.ZombieDuck;
import com.theprogrammingturkey.comz.util.RayTrace;
import org.bukkit.Bukkit;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.util.Vector;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Which zombies a shot or a knife swing hits, and where, tested against the zombie's model (its arms, legs and head as
 * they are posed) and not Minecraft's box. Nothing here touches the zombies themselves: their size, paths and AI stay as
 * they are.
 * <p>
 * A player with the client mod is asked: their client has every zombie exactly as it was drawn on their screen, so it
 * says which each ray met, how far along and on which part ({@link #QUERY} / {@link #REPLY}). The server keeps its say:
 * the ray and how far it may reach are its own, a hit must be near where the zombie has been in the last second, and a
 * headshot near its head. For everyone else (and when no answer comes) the server tests its own copy of the model, as
 * the zombie stood a moment ago ({@link ZombiePoses}). A zombie without a model (BetterModel missing, a baby, another
 * mob) is hit as before, on its box.
 * <p>
 * Query: id (int), rays (byte), then each ray's origin (3 doubles), direction (3 floats) and reach (float).
 * Reply: id (int), rays (byte), then for each: hits (byte), each entity id (int), distance (float), part (byte); then
 * entities (byte) the client could not tell about, each its id (int).
 */
public final class HitResolver
{
	public static final String QUERY = "tacticalmovement:hitq", REPLY = "tacticalmovement:hita";
	/** The most hits a reply may give for one ray, and the most zombies it may leave to the server. */
	private static final int MAX_HITS = 24, MAX_UNKNOWN = 64;

	/** A shot or swing: from, towards (unit length), and how far it reaches (a wall ends it). */
	public record Ray(Vector origin, Vector dir, double max)
	{
		Vector at(double distance)
		{
			return origin.clone().add(dir.clone().multiply(distance));
		}
	}

	/** A zombie a ray met. */
	public record Hit(Mob mob, double distance, Vector point, boolean headshot)
	{
	}

	private static final class Pending
	{
		int id;
		Game game;
		long match;
		UUID shooter;
		List<Ray> rays;
		/** The server's own hits on mobs the client doesn't draw, one list per ray. */
		List<List<Hit>> own;
		Consumer<List<List<Hit>>> done;
		int deadline;
	}

	private static final Map<Integer, Pending> PENDING = new LinkedHashMap<>();
	private static int nextId;

	private HitResolver()
	{
	}

	public static void register(COMZombies plugin)
	{
		plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, QUERY);
		plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, REPLY,
				(channel, player, message) -> onReply(player, message));
		ZombiePoses.start();
		COMZombies.scheduleTask(1, 1, HitResolver::expire);
	}

	/**
	 * Finds what each ray hits and hands it to {@code done}: one list per ray, nearest first. At once for a player without
	 * the client mod; when their client answers (or shortly after, if it doesn't) for one with it.
	 */
	public static void resolve(Player shooter, Game game, List<Ray> rays, Consumer<List<List<Hit>>> done)
	{
		if(!com.theprogrammingturkey.comz.util.ModChannels.has(shooter, QUERY))
		{
			done.accept(test(shooter, game, rays, mob -> true));
			return;
		}
		Pending p = new Pending();
		p.id = ++nextId;
		p.game = game;
		p.match = game.getMatchGeneration();
		p.shooter = shooter.getUniqueId();
		p.rays = List.copyOf(rays);
		p.own = test(shooter, game, rays, mob -> !modelled(mob));
		p.done = done;
		p.deadline = Bukkit.getCurrentTick() + Math.min(30, 8 + shooter.getPing() / 25);
		PENDING.put(p.id, p);

		ByteBuffer data = ByteBuffer.allocate(5 + rays.size() * 40);
		data.putInt(p.id).put((byte) rays.size());
		for(Ray r : rays)
		{
			data.putDouble(r.origin.getX()).putDouble(r.origin.getY()).putDouble(r.origin.getZ());
			data.putFloat((float) r.dir.getX()).putFloat((float) r.dir.getY()).putFloat((float) r.dir.getZ());
			data.putFloat((float) r.max);
		}
		shooter.sendPluginMessage(COMZombies.getPlugin(), QUERY, data.array());
	}

	/**
	 * The server's own guess, at once, at what each ray hits (every zombie, as the player saw them {@link #lag} ticks ago):
	 * what {@link #resolve} hands over straight away for a player without the mod. For a player with it, resolve waits for
	 * their client's answer, a round trip; this is for what can't wait that long (the knife's sound).
	 */
	public static List<List<Hit>> predict(Player shooter, Game game, List<Ray> rays)
	{
		return test(shooter, game, rays, mob -> true);
	}

	/** A zombie both sides draw from a model, so one the client can answer for. */
	private static boolean modelled(Mob mob)
	{
		return mob instanceof Zombie z && ZombiePoses.snapshot(z, 0) != null;
	}

	/** How many ticks behind the server this player sees the zombies: the trip there and back, and the smoothing. */
	private static int lag(Player player)
	{
		return Math.max(0, Math.min(12, player.getPing() / 50 + 2));
	}

	/** The server's own test of every ray against the zombies that {@code which} picks. */
	private static List<List<Hit>> test(Player shooter, Game game, List<Ray> rays, java.util.function.Predicate<Mob> which)
	{
		List<Mob> mobs = new ArrayList<>();
		for(Mob mob : game.spawnManager.getEntities())
			if(mob != null && mob.isValid() && !mob.isDead() && mob.getWorld() == shooter.getWorld() && which.test(mob)
					&& !com.theprogrammingturkey.comz.game.Denizens.isLatched(mob)
					&& !com.theprogrammingturkey.comz.game.features.ZombieBurn.isBurning(mob))
				mobs.add(mob);
		int ago = lag(shooter);
		List<List<Hit>> out = new ArrayList<>();
		for(Ray ray : rays)
		{
			List<Hit> hits = new ArrayList<>();
			for(Mob mob : mobs)
			{
				Hit hit = test(mob, game, ray, ago);
				if(hit != null)
					hits.add(hit);
			}
			hits.sort(Comparator.comparingDouble(Hit::distance));
			out.add(hits);
		}
		return out;
	}

	/** Where one ray meets one mob as it was {@code ago} ticks back, or null. */
	private static Hit test(Mob mob, Game game, Ray ray, int ago)
	{
		// (nowhere near the ray: no need to look closer)
		Vector to = mob.getLocation().toVector().add(new Vector(0, 1, 0)).subtract(ray.origin);
		double along = Math.max(0, Math.min(ray.max, to.dot(ray.dir)));
		if(to.subtract(ray.dir.clone().multiply(along)).lengthSquared() > 16)
			return null;
		ZombiePoses.Snap snap = mob instanceof Zombie z ? ZombiePoses.snapshot(z, ago) : null;
		if(snap == null)
			return boxHit(mob, game, ray);
		ModelFile.Meet meet = snap.model.hit(snap.pose(), snap.x, snap.y, snap.z, snap.bodyYaw, snap.size,
				new double[] {ray.origin.getX(), ray.origin.getY(), ray.origin.getZ()},
				new double[] {ray.dir.getX(), ray.dir.getY(), ray.dir.getZ()}, ray.max);
		return meet == null ? null : new Hit(mob, meet.distance(), ray.at(meet.distance()), meet.part() == ModelFile.Part.HEAD);
	}

	/** The old hitbox, for a mob with no model. */
	private static Hit boxHit(Mob mob, Game game, Ray ray)
	{
		List<RayTrace.RayEntityIntersection> met = new RayTrace(ray.origin.clone(), ray.dir.clone())
				.getZombieIntersects(mob.getWorld(), List.of(mob), ray.max, game);
		if(met.isEmpty())
			return null;
		Vector point = met.get(0).intersection;
		boolean head;
		if(Crawlers.isCrawler(mob))
			head = Crawlers.isHeadshot(mob, point);
		else if(ZombieDuck.isDucking(mob))
			head = ZombieDuck.isHeadshot(mob, point);
		else
			head = (point.getY() - mob.getLocation().getY()) / SpecialZombies.size(mob)
					> mob.getEyeHeight() - (mob.getHeight() - mob.getEyeHeight());
		return new Hit(mob, point.distance(ray.origin), point, head);
	}

	// ------------------------------------------------------------------------------------------------------- answers

	/** One zombie a client says a ray met. */
	private record Claim(int entity, float distance, int part)
	{
	}

	static void onReply(Player player, byte[] message)
	{
		Pending p;
		List<List<Claim>> claims = new ArrayList<>();
		java.util.Set<Integer> unknown = new java.util.HashSet<>();
		try
		{
			ByteBuffer in = ByteBuffer.wrap(message);
			p = PENDING.get(in.getInt());
			if(p == null || !p.shooter.equals(player.getUniqueId()))
				return;
			int rays = in.get() & 0xFF;
			if(rays != p.rays.size())
				return;
			for(int r = 0; r < rays; r++)
			{
				int n = in.get() & 0xFF;
				if(n > MAX_HITS)
					return;
				List<Claim> list = new ArrayList<>(n);
				for(int i = 0; i < n; i++)
					list.add(new Claim(in.getInt(), in.getFloat(), in.get()));
				claims.add(list);
			}
			int n = in.get() & 0xFF;
			for(int i = 0; i < Math.min(n, MAX_UNKNOWN); i++)
				unknown.add(in.getInt());
		}
		catch(java.nio.BufferUnderflowException e)
		{
			return; // not a reply
		}
		PENDING.remove(p.id);
		if(!stillOn(p, player))
			return;

		Map<Integer, Mob> mobs = new HashMap<>();
		for(Mob mob : p.game.spawnManager.getEntities())
			if(mob != null && mob.isValid() && !mob.isDead() && mob.getWorld() == player.getWorld()
					&& !com.theprogrammingturkey.comz.game.Denizens.isLatched(mob)
					&& !com.theprogrammingturkey.comz.game.features.ZombieBurn.isBurning(mob))
				mobs.put(mob.getEntityId(), mob);
		List<List<Hit>> out = new ArrayList<>();
		int ago = lag(player);
		for(int r = 0; r < p.rays.size(); r++)
		{
			Ray ray = p.rays.get(r);
			Map<Mob, Hit> hits = new LinkedHashMap<>();
			for(Hit hit : p.own.get(r))
				hits.put(hit.mob(), hit);
			for(Claim claim : claims.get(r))
			{
				Mob mob = mobs.get(claim.entity());
				Hit hit = mob == null ? null : checked(mob, ray, claim);
				if(hit != null)
					hits.putIfAbsent(mob, hit);
			}
			// the ones the client couldn't tell about: the server's own test
			for(int id : unknown)
			{
				Mob mob = mobs.get(id);
				if(mob == null || hits.containsKey(mob))
					continue;
				Hit hit = test(mob, p.game, ray, ago);
				if(hit != null)
					hits.put(mob, hit);
			}
			List<Hit> sorted = new ArrayList<>(hits.values());
			sorted.sort(Comparator.comparingDouble(Hit::distance));
			out.add(sorted);
		}
		deliver(p, out);
	}

	/**
	 * A client's hit, if it can be true: within the ray's reach, near somewhere the zombie has been in the last second
	 * and, to count as a headshot, near where its head was. The point is worked out from the server's own ray.
	 */
	private static Hit checked(Mob mob, Ray ray, Claim claim)
	{
		float d = claim.distance();
		if(!(d >= 0 && d <= ray.max + 0.05) || !(mob instanceof Zombie zombie))
			return null;
		Vector point = ray.at(d);
		boolean near = false, head = false, claimsHead = claim.part() == ModelFile.Part.HEAD.ordinal();
		for(ZombiePoses.Snap s : ZombiePoses.history(zombie))
		{
			double dx = point.getX() - s.x, dy = point.getY() - s.y, dz = point.getZ() - s.z;
			// (a lying or reaching zombie goes well past its box)
			if(Math.hypot(dx, dz) > 1.45 * s.size || dy < -0.4 * s.size || dy > 2.45 * s.size)
				continue;
			near = true;
			if(!claimsHead || s.model == null || !s.model.animations.containsKey(s.anim))
				break;
			// (a little room: their animation need not be at the same point as the server's)
			if(s.model.headGap(s.pose(), s.bodyYaw, s.size, dx, dy, dz) <= 0.15 * s.size)
			{
				head = true;
				break;
			}
		}
		return near ? new Hit(mob, d, point, head) : null;
	}

	private static boolean stillOn(Pending p, Player player)
	{
		return player != null && player.isOnline() && p.game.getStatus() == Game.GameStatus.INGAME
				&& p.game.getMatchGeneration() == p.match && p.game.getPlayersInGame().contains(player);
	}

	/** Answers that never came: the server decides. */
	private static void expire()
	{
		if(PENDING.isEmpty())
			return;
		int now = Bukkit.getCurrentTick();
		List<Pending> late = new ArrayList<>();
		for(Iterator<Pending> it = PENDING.values().iterator(); it.hasNext(); )
		{
			Pending p = it.next();
			if(now >= p.deadline)
			{
				it.remove();
				late.add(p);
			}
		}
		for(Pending p : late)
		{
			Player player = Bukkit.getPlayer(p.shooter);
			if(stillOn(p, player))
				deliver(p, test(player, p.game, p.rays, mob -> true));
		}
	}

	private static void deliver(Pending p, List<List<Hit>> hits)
	{
		try
		{
			p.done.accept(hits);
		}
		catch(Exception e)
		{
			COMZombies.log.log(java.util.logging.Level.WARNING, "A hit could not be applied", e);
		}
	}
}
