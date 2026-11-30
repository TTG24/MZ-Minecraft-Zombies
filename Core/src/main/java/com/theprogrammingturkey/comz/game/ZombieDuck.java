package com.theprogrammingturkey.comz.game;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.util.ApiCompat;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Zombie;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Zombies duck to get through broken windows: where one climbing through would hit something with its head, but would fit
 * low down, its body shrinks to {@link #SCALE} (under a block tall) and it goes through crouched, then stands up once
 * there is room. config.gameSettings.zombiesDuck turns it off.
 *
 * Only at a broken window, on purpose: allowed everywhere, it opens up gaps all over the maps (out of buildings, and under
 * the boards of windows that are still up). ZombiePathing plans for standing zombies only.
 *
 * How it looks: players with the client mod see its scale (exactly {@link #SCALE}, which the mod knows to mean ducking:
 * it draws it full size in the duck animation); for the rest, TacticalMovementPlugin reads the {@link #META} metadata.
 * Drawn, it is hunched over on its feet, about a block and a half tall: taller than its real body, so that it looks like
 * a crouch and not a crawl. Shots are checked against the body as drawn.
 */
public final class ZombieDuck
{
	public static final String META = "mz_duck";
	/** The size of a ducking zombie. The client mod looks for exactly this value: keep the two in step. */
	public static final double SCALE = 0.49;
	private static final double HALF_WIDTH = 0.3, STAND_HEIGHT = 1.95;
	/** A ducking zombie's height. */
	private static final double HEIGHT = STAND_HEIGHT * SCALE;
	/** A ducking zombie's speed, as a share of what it had standing. */
	private static final double SPEED = 0.6;
	/** How far ahead it looks (blocks). */
	private static final double LOOK = 0.35;
	/** The rises it might make on the way: walking, a step up, and (standing only) a jump. */
	private static final double[] STAND_LIFTS = {0, 0.51, 0.6, 1.0, 1.2}, LOW_LIFTS = {0, 0.51, 0.6};
	/** It stands up once there has been room for this many ticks (so it doesn't bob up between two beams). */
	private static final int CLEAR_TICKS = 6;

	// The crouched zombie as drawn (blocks, along its facing). Its body: legs, hunched back and the arms held out in front.
	private static final double BACK = 0.55, FRONT = 0.85, BODY_HALF_WIDTH = 0.57, BODY_TOP = 1.1;
	// Its head, forward of the back and above the arms
	private static final double HEAD_BACK = 0.05, HEAD_FRONT = 0.78, HEAD_HALF_WIDTH = 0.4, HEAD_BOTTOM = 0.8, TOP = 1.55;
	// Of the head's box, what can only be head: well forward, or over the top of the back
	private static final double FACE_FROM = 0.35, OVER_BACK = 1.04;

	/** Ducking zombies: how many ticks in a row each has had room to stand. */
	private static final Map<UUID, Integer> CLEAR = new HashMap<>();

	private ZombieDuck()
	{
	}

	public static boolean enabled()
	{
		COMZombies plugin = COMZombies.getPlugin();
		return plugin != null && plugin.getConfig().getBoolean("config.gameSettings.zombiesDuck", true);
	}

	public static boolean isDucking(Entity entity)
	{
		return entity.hasMetadata(META);
	}

	/**
	 * Ducks or stands a zombie up, as the way ahead needs.
	 *
	 * @param toward  where it is walking to, or null when it is standing still
	 * @param mayDuck whether it may start ducking (it is at a broken window); one already ducking stands up when it can
	 */
	static void update(Mob mob, Location toward, boolean mayDuck)
	{
		if(!(mob instanceof Zombie zombie) || !zombie.isAdult())
			return;
		boolean ducking = isDucking(mob);
		if(!ducking && (!mayDuck || toward == null || !enabled()))
			return;
		World world = mob.getWorld();
		Location at = mob.getLocation();
		Vector ahead = new Vector();
		if(toward != null)
		{
			ahead.setX(toward.getX() - at.getX()).setZ(toward.getZ() - at.getZ());
			double length = ahead.length();
			ahead = length < 0.05 ? new Vector() : ahead.multiply(Math.min(LOOK, length) / length);
		}
		// Only a gap calls for ducking: where it couldn't get on low down either, it is just a wall
		boolean gap = ahead.lengthSquared() > 0 && !passes(world, at, ahead, STAND_HEIGHT, STAND_LIFTS)
				&& passes(world, at, ahead, HEIGHT, LOW_LIFTS);
		if(!ducking)
		{
			if(gap)
				duck(mob);
			return;
		}
		if(gap || !free(world, at, STAND_HEIGHT, 0, 0, 0))
		{
			CLEAR.put(mob.getUniqueId(), 0);
			return;
		}
		if(CLEAR.merge(mob.getUniqueId(), 1, Integer::sum) >= CLEAR_TICKS)
			stand(mob);
	}

	/** Could a body this tall move on by {@code ahead}, at one of these rises? */
	private static boolean passes(World world, Location at, Vector ahead, double height, double[] lifts)
	{
		for(double lift : lifts)
			if((lift == 0 || free(world, at, height, 0, lift, 0)) && free(world, at, height, ahead.getX(), lift, ahead.getZ()))
				return true;
		return false;
	}

	/** Is there room for a zombie's width at this height, moved this far from where it is? */
	private static boolean free(World world, Location at, double height, double dx, double dy, double dz)
	{
		double x = at.getX() + dx, y = at.getY() + dy, z = at.getZ() + dz, half = HALF_WIDTH - 0.01;
		return !world.hasCollisionsIn(new BoundingBox(x - half, y + 0.01, z - half, x + half, y + height - 0.01, z + half));
	}

	private static void duck(Mob mob)
	{
		CLEAR.put(mob.getUniqueId(), 0);
		mob.setMetadata(META, new FixedMetadataValue(COMZombies.getPlugin(), true));
		AttributeInstance speed = mob.getAttribute(ApiCompat.MOVEMENT_SPEED);
		NamespacedKey key = new NamespacedKey(COMZombies.getPlugin(), "duck");
		if(speed != null && speed.getModifier(key) == null)
			speed.addTransientModifier(new AttributeModifier(key, SPEED - 1, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
		AttributeInstance scale = mob.getAttribute(Attribute.SCALE);
		if(scale != null)
			scale.setBaseValue(SCALE);
	}

	private static void stand(Mob mob)
	{
		CLEAR.remove(mob.getUniqueId());
		mob.removeMetadata(META, COMZombies.getPlugin());
		AttributeInstance speed = mob.getAttribute(ApiCompat.MOVEMENT_SPEED);
		if(speed != null)
			speed.removeModifier(new NamespacedKey(COMZombies.getPlugin(), "duck"));
		AttributeInstance scale = mob.getAttribute(Attribute.SCALE);
		if(scale != null)
			scale.setBaseValue(1.0);
	}

	/** Forgets zombies that are gone. */
	static void prune(java.util.function.Predicate<UUID> gone)
	{
		CLEAR.keySet().removeIf(gone);
	}

	// ------------------------------------------------------------------------------------------------------- hitbox

	/** Where {@code point} is in the zombie's own frame: (forward, sideways, up) from its position. */
	private static double[] local(LivingEntity zombie, Vector point)
	{
		Location at = zombie.getLocation();
		double yaw = Math.toRadians(zombie.getBodyYaw());
		double fx = -Math.sin(yaw), fz = Math.cos(yaw);
		double dx = point.getX() - at.getX(), dz = point.getZ() - at.getZ();
		double size = SpecialZombies.size(zombie);
		return new double[] {(dx * fx + dz * fz) / size, (dx * -fz + dz * fx) / size, (point.getY() - at.getY()) / size};
	}

	/** Is the point inside the ducking zombie's body as drawn? */
	public static boolean contains(LivingEntity zombie, Vector point)
	{
		double[] l = local(zombie, point);
		return inHead(l) || l[0] >= -BACK && l[0] <= FRONT && Math.abs(l[1]) <= BODY_HALF_WIDTH && l[2] >= -0.05 && l[2] <= BODY_TOP;
	}

	private static boolean inHead(double[] l)
	{
		return l[0] >= -HEAD_BACK && l[0] <= HEAD_FRONT && Math.abs(l[1]) <= HEAD_HALF_WIDTH && l[2] >= HEAD_BOTTOM && l[2] <= TOP;
	}

	/** Is a hit at the point (inside its body) on the ducking zombie's head? */
	public static boolean isHeadshot(LivingEntity zombie, Vector point)
	{
		double[] l = local(zombie, point);
		return inHead(l) && (l[0] >= FACE_FROM || l[2] >= OVER_BACK);
	}
}
