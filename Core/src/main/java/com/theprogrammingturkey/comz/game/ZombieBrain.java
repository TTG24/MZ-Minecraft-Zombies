package com.theprogrammingturkey.comz.game;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.features.Barrier;
import com.theprogrammingturkey.comz.util.PeacefulArenaMobs;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The arena mobs' AI (zombies and hellhounds). Minecraft's AI goals are taken off each mob and this decides everything it
 * does each tick:
 * <ul>
 * <li>where to go: the barrier it is held to (BarrierManager / Barrier decide which, and when it is through), otherwise
 * the nearest player;</li>
 * <li>how to get there: always a route from {@link ZombiePathing}'s planner, which knows what Minecraft's pathfinder
 * doesn't (BlockBlocker barriers are solid like stone, with tops to stand on; deep drops; stairs and slabs; fences and walls
 * are 1.5 high), re-planned when the goal moves or the zombie stops getting anywhere;</li>
 * <li>walking it: Minecraft's own movement control is given the next step of the route, so it turns, walks and jumps up
 * steps like a normal mob;</li>
 * <li>hitting: a player within reach with nothing in between (ZombiePathing.canHit) is hit about once a second (a
 * denizen leaps onto them instead: Denizens, which moves it while it is on them).</li>
 * </ul>
 * Rising zombies (no AI while they dig out) and zombies held still (a crawler falling) are left alone. Hellhounds are
 * never held at barriers: they go straight for the nearest player.
 */
public final class ZombieBrain
{
	private static final int SEARCHES_PER_TICK = 4;
	private static final int REPLAN_TICKS = 40;
	private static final int FAILED_RETRY_TICKS = 60;
	private static final int ATTACK_TICKS = 20;

	private static final class State
	{
		/** The block its rooms were last worked out for: the answer only changes when it steps to another block. */
		boolean roomsKnown;
		int roomX, roomY, roomZ;
		org.bukkit.World roomWorld;
		List<int[]> route;
		int index;
		Location routeGoal;
		long routeTick = Long.MIN_VALUE / 2;
		long failedUntil;
		Location stuckFrom;
		long stuckSince;
		long lastAttack = Long.MIN_VALUE / 2;
		/** What it is doing (for /zombies debug zombies and the stuck log), and where it is going. */
		String job = "";
		Location goal;
		/** Where it last made real progress (a block), and when; whether this lack of progress has been logged. */
		Location progressFrom;
		long progressSince;
		boolean reported;
		/** Whether it was walked this tick (it has somewhere to go, as opposed to waiting); the last route point it stood on;
		 *  when it was last put back there. */
		boolean walking;
		Location lastGood;
		long lastRecover = Long.MIN_VALUE / 2;
		/** Hunting a player it has no route to, by way of a door on the walk from room to room: the point just past that door,
		 *  the room it leads into, and since when. */
		Location via;
		Room viaRoom;
		long viaSince;
		/** The rooms it was last in (between rooms, in a doorway, it is in none). */
		java.util.Set<Room> lastRooms = java.util.Set.of();
		/** Since when it has had no route all the way to its player and no door to go by (-1: it has one); when it may next be
		 *  sent elsewhere (a window into the player's area, or respawned near them). */
		long unreachableSince = -1;
		long nextRedirect;
		/** Following a route planned because it was stuck: no walking straight at the goal until then. */
		long followUntil;
		/** At a broken window, so it may duck to get through (ZombieDuck). */
		boolean mayDuck;
		/** Getting nowhere by a bus: going round it by this corner first, since when. */
		Location round;
		long roundSince;
	}

	/** Going by a door for this long at most before it looks again (doors open, the player moves on). */
	private static final int VIA_TICKS = 200;
	/** No way to its player for this long (and no door to go by): it goes for a window into their area, or is respawned. */
	private static final int REDIRECT_TICKS = 60;
	private static final int REDIRECT_GAP_TICKS = 200;

	/** A mob's AI as /zombies debug zombies shows it. {@code route} null: none (straight to its goal, or no way there). */
	public record View(String job, Location goal, List<int[]> route, int index, boolean noRoute, long stuckTicks) {}

	/** What the mob's AI is doing now, or null if it has none yet. */
	public static View view(Mob mob, long tick)
	{
		State s = STATES.get(mob.getUniqueId());
		if(s == null)
			return null;
		return new View(s.job, s.goal, s.route, s.index, s.route == null && tick < s.failedUntil, tick - s.progressSince);
	}

	/** No progress (a block) for this long, while not where it means to be: logged once, with what it was doing. */
	private static final int STUCK_REPORT_TICKS = 100;

	private static final Map<UUID, State> STATES = new HashMap<>();
	private static long budgetTick = -1;
	private static int searchesLeft;

	private ZombieBrain()
	{
	}

	public static void start(Plugin plugin)
	{
		Bukkit.getScheduler().runTaskTimer(plugin, ZombieBrain::tick, 1L, 1L);
		// Pressed into iron bars (its middle in their block), Minecraft's movement jumps a mob up onto them: where the bars
		// are a railing under a BlockBlocker barrier, that would leave it stuck on top. No jump from there.
		Bukkit.getPluginManager().registerEvents(new org.bukkit.event.Listener()
		{
			@org.bukkit.event.EventHandler(ignoreCancelled = true)
			public void onJump(com.destroystokyo.paper.event.entity.EntityJumpEvent event)
			{
				if(event.getEntity() instanceof Mob mob && STATES.containsKey(mob.getUniqueId()) && ZombiePathing.inRailUnderBarrier(mob))
					event.setCancelled(true);
			}
		}, plugin);
	}

	/** Forget its route (it was teleported somewhere else, e.g. respawned near a player). */
	public static void forget(Mob mob)
	{
		STATES.remove(mob.getUniqueId());
	}

	private static void tick()
	{
		long tick = Bukkit.getCurrentTick();
		// Zombies far from every player are kept running too (the server would barely update them)
		if(tick % ZombieAwake.EVERY == 0)
		{
			List<Mob> live = new ArrayList<>();
			for(Game game : GameManager.INSTANCE.getGames())
				if(game.getStatus() == Game.GameStatus.INGAME)
					for(Mob mob : game.spawnManager.getEntities())
						if(!mob.isDead()) // (one not in the world yet too: its chunk is what it is waiting for)
							live.add(mob);
			ZombieAwake.keep(live);
		}
		for(Game game : GameManager.INSTANCE.getGames())
		{
			if(game.getStatus() != Game.GameStatus.INGAME)
				continue;
			for(Mob mob : new ArrayList<>(game.spawnManager.getEntities()))
				if(mob.isValid())
					think(game, mob, tick);
		}
		if(tick % 100 == 0)
		{
			STATES.keySet().removeIf(id -> !(Bukkit.getEntity(id) instanceof Mob m) || !m.isValid());
			ZombieDuck.prune(id -> !STATES.containsKey(id));
		}
		if(tick % 5 == 0)
			ZombieDebug.update(tick);
	}

	private static void think(Game game, Mob mob, long tick)
	{
		State s = STATES.get(mob.getUniqueId());
		if(s == null)
		{
			s = new State();
			STATES.put(mob.getUniqueId(), s);
			// Minecraft's own AI off for good: nothing else picks its targets or walks it
			Bukkit.getMobGoals().removeAllGoals(mob);
			mob.getPathfinder().stopPathfinding();
		}
		if(mob.getTarget() != null)
			mob.setTarget(null);
		if(!mob.hasAI())
			return; // digging itself up (ZombieRise)
		// A special zombie busy with its own act (screaming, spitting): stands still, facing who it is at
		if(SpecialZombies.isBusy(mob))
		{
			s.route = null;
			return;
		}
		// A denizen leaping onto or riding on a player's head, or running off back into the ground: Denizens moves it
		if(Denizens.isLatched(mob) || Denizens.isRetreating(mob))
		{
			s.route = null;
			s.walking = false;
			return;
		}
		// Climbing in over a barrier's fence: BarrierClimbs moves it
		if(BarrierClimbs.holds(mob))
		{
			s.route = null;
			s.walking = false;
			return;
		}
		// Hanging on the bus at a window, or broken into it: the bus moves it
		if(game.busManager.holds(mob))
		{
			s.route = null;
			s.walking = false;
			return;
		}
		// Never riding anything (e.g. a chicken jockey Minecraft rolled): off it, and the mount goes
		if(mob.getVehicle() != null)
		{
			org.bukkit.entity.Entity mount = mob.getVehicle();
			mob.leaveVehicle();
			if(!(mount instanceof Player))
				mount.remove();
		}

		// Up on a railing under a BlockBlocker barrier (iron bars it was pushed onto): nowhere to go from there, so straight back
		// down beside it
		if(mob.isOnGround() && ZombiePathing.onRailUnderBarrier(mob))
		{
			Location from = mob.getLocation();
			Location to = ZombiePathing.nearestStandable(from);
			if(to != null)
			{
				to.setYaw(from.getYaw());
				COMZombies.log.info(String.format("[ZombieBrain] %s up on a railing under a barrier at %.2f %.2f %.2f: put down at %.2f %.2f %.2f",
						mob.getType().name().toLowerCase(), from.getX(), from.getY(), from.getZ(), to.getX(), to.getY(), to.getZ()));
				mob.teleport(to);
				s.route = null;
				s.stuckFrom = null;
				return;
			}
		}

		// Standing still (at a window, in reach of its player, nowhere to go): it stands up once there is room
		if(!s.walking)
			ZombieDuck.update(mob, null, false);

		Barrier held = game.barrierManager.heldBy(mob);
		// A monkey bomb going off: every zombie that is in (not held at a window: those break in first) goes for it and
		// leaves the players alone
		Location lure = held == null ? game.lureFor(mob) : null;
		Player player = held == null && lure == null ? game.spawnManager.getNearestPlayer(mob) : null;
		// Its player on the bus: it goes for a window of the bus (to hang on and break in), not at them through its walls
		Location bus = player != null ? game.busManager.goalFor(mob, player) : null;
		if(bus != null)
			player = null;
		Location goal = held != null ? held.approachFor(mob) : lure != null ? lure : bus != null ? bus : player != null ? player.getLocation() : null;
		if(goal == null || goal.getWorld() != mob.getWorld())
		{
			s.walking = false;
			return;
		}
		Location at = mob.getLocation();
		String notOver = held != null ? BarrierClimbs.waitingWhy(mob) : null;
		s.job = held != null ? (held.getStage() >= 5 && held.getZombieSide() != null ? "climbing in at " : "window ") + held.getID()
				+ (notOver != null ? " (not starting: " + notOver + ")" : "")
				: lure != null ? "after the monkey bomb" : bus != null ? "after the bus" : player != null ? "hunting " + player.getName() : "idle";
		// Who is at the goal, for "is it in reach from there": the player's real size (crouched, prone), or a zombie's at
		// a window spot
		double[] goalBody = player != null ? new double[] {player.getHeight(), player.getEyeHeight()} : ZombiePathing.ZOMBIE;
		Set<Room> here = roomsHere(game, s, at);
		if(player == null)
			s.via = null;
		else if(s.via != null)
		{
			// Going by a door to a player it has no route to: until it is through (in the room past the door), or it has taken
			// too long
			if(tick - s.viaSince > VIA_TICKS || s.via.getWorld() != at.getWorld() || at.distanceSquared(s.via) < 2.25
					|| here.contains(s.viaRoom))
			{
				s.via = null;
				s.route = null;
			}
			else
			{
				goal = s.via;
				goalBody = ZombiePathing.ZOMBIE;
				s.job += " by way of a door";
			}
		}
		// Getting nowhere by a bus (it is between it and where it is going): round the bus by its nearest end first
		// (given up once it's at the corner, after 5 seconds, or once the bus isn't in the way any more: it may have driven off)
		if(s.round != null && (tick - s.roundSince > 100 || s.round.getWorld() != at.getWorld() || at.distanceSquared(s.round) < 1.0
				|| !com.theprogrammingturkey.comz.game.bus.Buses.inWay(at, goal)))
			s.round = null;
		if(s.round == null && s.progressFrom != null && tick - s.progressSince > 40 && at.distanceSquared(goal) > 4)
		{
			Location corner = com.theprogrammingturkey.comz.game.bus.Buses.cornerToward(at, goal);
			if(corner != null)
			{
				s.round = corner;
				s.roundSince = tick;
				s.route = null;
				s.progressSince = tick;
			}
		}
		if(s.round != null)
		{
			goal = s.round;
			goalBody = ZombiePathing.ZOMBIE;
			s.job += " round the bus";
		}
		s.goal = goal;
		watchProgress(mob, s, at, goal, held, player, tick);

		boolean walkedBefore = s.walking;
		s.walking = false;
		// (not at a fence it climbs over: it stays on its feet for that)
		s.mayDuck = held != null && held.getStage() >= 5 && !BarrierFences.keepsFence(held);

		if(player != null)
		{
			attack(game, mob, player, s, tick);
			if(at.distanceSquared(player.getLocation()) < 64)
				face(mob, player.getLocation());
			// In reach with nothing in between: it stands and hits (walking on into the player only shoved them about)
			if(ZombiePathing.inReach(mob, player) && ZombiePathing.canHit(mob, player, null))
			{
				s.route = null;
				return;
			}
		}
		else if(lure != null)
		{
			// Crowded round it: stands there facing it (the ones behind get as near as they can)
			double fx = at.getX() - goal.getX(), fz = at.getZ() - goal.getZ();
			if(fx * fx + fz * fz <= 2.25 && Math.abs(at.getY() - goal.getY()) < 1.5)
			{
				s.route = null;
				s.progressFrom = at.clone();
				s.progressSince = tick;
				mob.lookAt(goal.getX(), goal.getY() + 0.3, goal.getZ());
				return;
			}
		}
		else if(bus != null)
		{
			// (walks right up to the window spot: the bus takes it on from there)
		}
		else if(!held.isClimbGoal(goal))
		{
			// (Not when climbing through: the window spot to wait at is outside; the inside cell it climbs to is walked into
			// all the way, as stopping half a block short left it standing in the window, not far enough in to be released.)
			// At its window spot: stand still facing the boards. Walking on to a point it is already on made Minecraft's
			// movement overshoot and flip its heading every tick, so it spun on the spot. (Level distance: on a half slab it
			// stands half a block below its spot, which is at the window's floor.)
			double fx = at.getX() - goal.getX(), fz = at.getZ() - goal.getZ();
			if(fx * fx + fz * fz <= 0.25 && Math.abs(at.getY() - goal.getY()) < 1.2)
			{
				s.route = null;
				Location face = held.getNearestBlockCenter(mob);
				if(face != null)
					mob.lookAt(face.getX(), face.getY() + 0.5, face.getZ());
				return;
			}
		}

		// Caught for a while although it had a way to follow: back to the last point of its route it stood on
		if(walkedBefore && recover(mob, s, at, tick))
			return;

		// Right there with nothing in between: straight to it (a player is a moving target; a barrier spot is just reached)
		// ...unless it has stopped moving: the line was clear but its body is caught on something, so it plans a way round
		boolean stuck = isStuck(s, at, tick) && at.distanceSquared(goal) > 1.0;
		if(!stuck && tick >= s.followUntil && at.distanceSquared(goal) < 6.25 && ZombiePathing.arrivesAt(at, goal, goalBody))
		{
			s.route = null;
			walkTo(mob, s, goal.getX(), goal.getY(), goal.getZ());
			return;
		}

		boolean replan = s.route == null || s.routeGoal == null || s.routeGoal.getWorld() != goal.getWorld()
				|| s.routeGoal.distanceSquared(goal) > 4 || tick - s.routeTick > REPLAN_TICKS || stuck;
		if(replan && tick >= s.failedUntil && mob.isOnGround() && takeSearch(tick))
		{
			int maxDrop = Math.max(3, Math.min(32, COMZombies.getPlugin().getConfig().getInt("config.gameSettings.zombieSafeFallDistance", 16)));
			List<int[]> route = ZombiePathing.search(mob.getWorld(), at.getBlockX(), ZombiePathing.feetCell(at), at.getBlockZ(), at,
					goal.getBlockX(), ZombiePathing.feetCell(goal), goal.getBlockZ(), maxDrop, goal, goalBody, true);
			boolean reached = ZombiePathing.lastReached;
			// No route all the way to its player (walled off by bars, or the way round is longer than the planner looks): the
			// next door on the walk from room to room, or failing that a window into their area, not the spot nearest them
			// through the wall
			if(player != null && !reached && unreachable(game, mob, s, player, here, tick))
				return;
			if(reached)
				s.unreachableSince = -1;
			s.routeTick = tick;
			s.routeGoal = goal.clone();
			s.stuckFrom = null;
			if(route == null || route.size() < 2)
			{
				// No way there from here (walled in, or too far round): try again in a while, standing still meanwhile
				s.route = null;
				s.failedUntil = tick + FAILED_RETRY_TICKS;
			}
			else
			{
				s.route = route;
				s.index = 1;
				// (walking straight at it got it stuck: the route gets a while, or the next tick would drop it again)
				if(stuck)
					s.followUntil = tick + REPLAN_TICKS;
				if(mob.isOnGround())
					s.lastGood = at.clone();
			}
		}
		if(s.route == null)
			return;

		// The next step it hasn't reached yet
		while(s.index < s.route.size())
		{
			int[] n = s.route.get(s.index);
			double dx = n[0] + 0.5 - at.getX(), dz = n[2] + 0.5 - at.getZ();
			// Where the route turns, it walks nearer the middle of the step before heading on: turning early cut the corner,
			// it scraped along the block there and slowed down
			boolean turns = s.index > 0 && s.index + 1 < s.route.size() && turnsAt(s.route, s.index);
			// The last step all the way to its middle: that is where the planner found the goal in reach, and stopping 0.6 short
			// (beside a wall corner) could leave it where it isn't
			boolean last = s.index == s.route.size() - 1;
			double near = last ? 0.2 * 0.2 : turns ? 0.3 * 0.3 : 0.36;
			if(dx * dx + dz * dz < near && Math.abs(ZombiePathing.floorOf(n) - at.getY()) < 1.0)
			{
				// a point of its route it really stood on: where it goes back to if it gets caught further on
				if(mob.isOnGround())
					s.lastGood = new Location(at.getWorld(), n[0] + 0.5, ZombiePathing.floorOf(n), n[2] + 0.5);
				s.index++;
			}
			else
				break;
		}
		if(s.index >= s.route.size())
		{
			s.route = null; // there; the next tick goes straight to the goal or plans again
			return;
		}
		// The furthest of the next few steps on the same level that it can walk to in a straight line: smoother than going
		// block by block (which zig-zags on a diagonal)
		int aim = s.index;
		int[] first = s.route.get(s.index);
		for(int k = s.index + 1; k < Math.min(s.route.size(), s.index + 5); k++)
		{
			int[] n = s.route.get(k);
			// (on one level: no step it would have to jump between them)
			if(Math.abs(ZombiePathing.floorOf(n) - ZombiePathing.floorOf(first)) > ZombiePathing.STEP
					|| !ZombiePathing.walkableLine(mob.getWorld(), at, n))
				break;
			aim = k;
		}
		int[] next = s.route.get(aim);
		// to its real floor: Minecraft's movement jumps when that is more than a step above its feet, and only then
		walkTo(mob, s, next[0] + 0.5, ZombiePathing.floorOf(next), next[2] + 0.5);
	}

	/** The rooms the mob is in, or (in none: a doorway, a gap) the ones it was last in. */
	private static Set<Room> roomsHere(Game game, State s, Location at)
	{
		if(!game.roomManager.hasRooms())
			return Set.of();
		int x = at.getBlockX(), y = at.getBlockY(), z = at.getBlockZ();
		if(s.roomsKnown && s.roomX == x && s.roomY == y && s.roomZ == z && s.roomWorld == at.getWorld())
			return s.lastRooms;
		s.roomsKnown = true;
		s.roomX = x;
		s.roomY = y;
		s.roomZ = z;
		s.roomWorld = at.getWorld();
		List<Room> now = game.roomManager.roomsAt(at);
		if(!now.isEmpty())
			s.lastRooms = new java.util.HashSet<>(now);
		return s.lastRooms;
	}

	/**
	 * A hunting mob found no route all the way to its player. If the rooms say the way there is through an open door, it
	 * goes to just past the next door on that walk (and on from there). With none, after {@link #REDIRECT_TICKS} still
	 * without a way it goes for a window into the player's area that it can walk up to (zombies only), and failing that is
	 * respawned near the player.
	 *
	 * @return true if it was sent somewhere else (nothing more to do this tick)
	 */
	private static boolean unreachable(Game game, Mob mob, State s, Player player, Set<Room> here, long tick)
	{
		if(s.via == null)
		{
			com.theprogrammingturkey.comz.game.managers.RoomManager.DoorStep step = game.roomManager.hasRooms()
					? game.roomManager.firstDoorTowards(here, game.roomManager.roomsOf(player)) : null;
			Location past = step == null ? null : pastDoor(mob.getWorld(), step, mob.getLocation());
			if(past != null)
			{
				s.via = past;
				s.viaRoom = step.into();
				s.viaSince = tick;
				s.route = null;
				s.unreachableSince = -1;
				return true; // (it plans the way to the door next tick)
			}
		}
		// (with a door to go by that it has no route to either: it walks as near it as it can, and is sent elsewhere after
		// twice as long)
		int wait = s.via == null ? REDIRECT_TICKS : 2 * REDIRECT_TICKS;
		if(s.unreachableSince < 0)
		{
			s.unreachableSince = tick;
			return false;
		}
		if(tick - s.unreachableSince < wait || tick < s.nextRedirect)
			return false;
		s.nextRedirect = tick + REDIRECT_GAP_TICKS;
		s.unreachableSince = -1;
		s.via = null;
		Location at = mob.getLocation();
		if(!(mob instanceof org.bukkit.entity.Wolf))
		{
			Barrier window = game.barrierManager.windowTowards(mob, player);
			if(window != null)
			{
				for(Barrier b : game.barrierManager.getBarriers())
					b.forget(mob);
				window.initBarrier(mob);
				forget(mob);
				COMZombies.log.info(String.format("[ZombieBrain] %s at %.1f %.1f %.1f has no way to %s: going for window %s",
						mob.getType().name().toLowerCase(), at.getX(), at.getY(), at.getZ(), player.getName(), window.getID()));
				return true;
			}
		}
		if(game.spawnManager.respawnTowards(mob, player))
		{
			COMZombies.log.info(String.format("[ZombieBrain] %s at %.1f %.1f %.1f has no way to %s, nor to a window: respawned near them",
					mob.getType().name().toLowerCase(), at.getX(), at.getY(), at.getZ(), player.getName()));
			return true;
		}
		return false;
	}

	/**
	 * A place to stand just past an open door, in the room it leads into (two blocks out from the doorway, so walking there
	 * takes it all the way through): of those, the one nearest the mob. Null if there is none.
	 */
	private static Location pastDoor(org.bukkit.World world, com.theprogrammingturkey.comz.game.managers.RoomManager.DoorStep step, Location from)
	{
		Map<Long, Double> floors = new HashMap<>();
		Location best = null, fallback = null;
		double bestD = Double.MAX_VALUE, fallbackD = Double.MAX_VALUE;
		int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
		for(Location door : step.door().getDoorwayLocations())
		{
			if(door.getWorld() != null && door.getWorld() != world)
				continue;
			for(int[] d : dirs)
				for(int dy = -1; dy <= 1; dy++)
				{
					int x = door.getBlockX() + 2 * d[0], y = door.getBlockY() + dy, z = door.getBlockZ() + 2 * d[1];
					if(!step.into().contains(x, y, z))
						continue;
					double floor = ZombiePathing.floorAt(world, x, y, z, floors);
					if(Double.isNaN(floor))
						continue;
					Location c = new Location(world, x + 0.5, floor, z + 0.5);
					double dist = c.distanceSquared(from);
					if(!step.from().contains(x, y, z))
					{
						if(dist < bestD)
						{
							bestD = dist;
							best = c;
						}
					}
					else if(dist < fallbackD)
					{
						fallbackD = dist;
						fallback = c;
					}
				}
		}
		return best != null ? best : fallback;
	}

	/**
	 * Heading diagonally into a wall, Minecraft drops the part of the move that goes into it and the mob slides along at a
	 * fraction of its speed. When a short step towards the point would hit a block but a step along x or along z alone
	 * would not, it is aimed straight along the wall instead (as far as the point is along that way), so it slides at full
	 * speed. Not for a step up (a block it is about to jump onto is not a wall).
	 *
	 * @return the x and z to walk to
	 */
	private static double[] alongWall(Mob mob, double x, double y, double z)
	{
		Location at = mob.getLocation();
		double dx = x - at.getX(), dz = z - at.getZ();
		double len = Math.sqrt(dx * dx + dz * dz);
		if(len < 0.3 || y > at.getY() + 0.5)
			return new double[] {x, z};
		org.bukkit.World world = mob.getWorld();
		// its real box, a hair above the floor and a hair narrower (so the floor and a wall it already touches don't count)
		org.bukkit.util.BoundingBox box = mob.getBoundingBox().expand(-0.01, -0.01, -0.01);
		double step = 0.2;
		if(free(world, box, dx / len * step, dz / len * step))
			return new double[] {x, z};
		boolean xFree = Math.abs(dx) > 1.0E-3 && free(world, box, Math.signum(dx) * step, 0);
		boolean zFree = Math.abs(dz) > 1.0E-3 && free(world, box, 0, Math.signum(dz) * step);
		double[] slid;
		if(xFree && (!zFree || Math.abs(dx) >= Math.abs(dz)))
			slid = new double[] {x, at.getZ()};
		else if(zFree)
			slid = new double[] {at.getX(), z};
		else
			return new double[] {x, z};
		// Aimed at a point right beside itself it would overshoot and turn on the spot every tick: keep the real aim
		double sx = slid[0] - at.getX(), sz = slid[1] - at.getZ();
		if(sx * sx + sz * sz < 0.3 * 0.3)
			return new double[] {x, z};
		return slid;
	}

	/**
	 * Can its body make this small move, the way Minecraft moves a mob: straight on, or lifted by a step's height (0.6) when
	 * that is in the way (a slab, stair or snow it walks up onto is not a wall)? Its real box is tested both times, so a
	 * low ceiling it fits under never counts as a wall (testing a box simply raised 0.6 hit such ceilings, and zombies in a
	 * low passage circled on the spot).
	 */
	private static boolean free(org.bukkit.World world, org.bukkit.util.BoundingBox box, double mx, double mz)
	{
		org.bukkit.util.BoundingBox moved = box.clone().shift(mx, 0, mz);
		if(!world.hasCollisionsIn(moved))
			return true;
		// stepping up: room above where it stands, then room for the move up there (a half-block step only needs a half
		// block of lift, so a low lintel over a window it fits through does not count either)
		for(double lift : new double[] {0.51, 0.6})
			if(!world.hasCollisionsIn(box.clone().shift(0, lift, 0)) && !world.hasCollisionsIn(moved.clone().shift(0, lift, 0)))
				return true;
		return false;
	}

	/** Does the route change direction at step i (the way in differs from the way out)? */
	private static boolean turnsAt(List<int[]> route, int i)
	{
		int[] a = route.get(i - 1), b = route.get(i), c = route.get(i + 1);
		return Integer.signum(b[0] - a[0]) != Integer.signum(c[0] - b[0]) || Integer.signum(b[2] - a[2]) != Integer.signum(c[2] - b[2]);
	}

	/** No progress for this long while it had a way to follow: put back on its route. Not more often than every 10 s. */
	private static final int RECOVER_TICKS = 120, RECOVER_GAP_TICKS = 200;

	/**
	 * A zombie that has had somewhere to walk but made no progress for {@link #RECOVER_TICKS} (its route was planned again
	 * after a second, and that did not free it either) is put back on the last point of its route it really stood on, and
	 * plans from there. Logged. A zombie waiting (at its window spot, in reach of its player, or with no way to its player at
	 * all) is never moved.
	 *
	 * @return true if it was moved
	 */
	private static boolean recover(Mob mob, State s, Location at, long tick)
	{
		if(tick - s.progressSince < RECOVER_TICKS || tick - s.lastRecover < RECOVER_GAP_TICKS || s.lastGood == null
				|| s.lastGood.getWorld() != at.getWorld() || s.lastGood.distanceSquared(at) < 1.0)
			return false;
		Location to = s.lastGood.clone();
		to.setYaw(at.getYaw());
		to.setPitch(0);
		COMZombies.log.info(String.format("[ZombieBrain] %s caught for %ds at %.2f %.2f %.2f (%s): put back on its route at %.2f %.2f %.2f",
				mob.getType().name().toLowerCase(), (tick - s.progressSince) / 20, at.getX(), at.getY(), at.getZ(), s.job, to.getX(), to.getY(), to.getZ()));
		mob.teleport(to);
		s.route = null;
		s.stuckFrom = null;
		s.progressFrom = to.clone();
		s.progressSince = tick;
		s.reported = false;
		s.lastRecover = tick;
		return true;
	}

	/** Hasn't moved half a block in the last second although it is trying to: its route needs redoing. */
	private static boolean isStuck(State s, Location at, long tick)
	{
		if(s.stuckFrom == null || s.stuckFrom.getWorld() != at.getWorld() || s.stuckFrom.distanceSquared(at) > 0.25)
		{
			s.stuckFrom = at.clone();
			s.stuckSince = tick;
			return false;
		}
		return tick - s.stuckSince > 20;
	}

	/**
	 * Watches that the mob gets somewhere: a block of progress, or being where it means to be (waiting at its window spot,
	 * or within reach of its player), counts. {@link #STUCK_REPORT_TICKS} without either and it is logged once, with what it
	 * was doing and what is in its way, so a zombie that got stuck can be explained from the log alone.
	 */
	private static void watchProgress(Mob mob, State s, Location at, Location goal, Barrier held, Player player, long tick)
	{
		double fx = at.getX() - goal.getX(), fz = at.getZ() - goal.getZ();
		// (in reach of its player only counts if it can really hit them: beside a corner it can be in reach and blocked)
		// (climbing through, being near its goal is not enough: it should be released on the way in, so one that stays there is caught)
		boolean content = (held != null && fx * fx + fz * fz < 0.36 && !held.isClimbGoal(goal))
				|| (player != null && ZombiePathing.inReach(mob, player) && ZombiePathing.canHit(mob, player, null));
		if(content || s.progressFrom == null || s.progressFrom.getWorld() != at.getWorld() || s.progressFrom.distanceSquared(at) > 1.0)
		{
			s.progressFrom = at.clone();
			s.progressSince = tick;
			s.reported = false;
			return;
		}
		if(s.reported || tick - s.progressSince < STUCK_REPORT_TICKS)
			return;
		s.reported = true;
		COMZombies.log.warning(stuckReport(mob, s, at, goal, tick));
	}

	private static String stuckReport(Mob mob, State s, Location at, Location goal, long tick)
	{
		StringBuilder r = new StringBuilder("[ZombieBrain] ");
		r.append(mob.getType().name().toLowerCase()).append(String.format(" no progress for %ds at %.2f %.2f %.2f (%s)", (tick - s.progressSince) / 20,
				at.getX(), at.getY(), at.getZ(), at.getWorld().getName()));
		r.append(" | ").append(s.job).append(String.format(", goal %.2f %.2f %.2f (%.1f away)", goal.getX(), goal.getY(), goal.getZ(),
				Math.sqrt(at.distanceSquared(goal))));
		double aimX = goal.getX(), aimZ = goal.getZ();
		if(s.route != null && s.index < s.route.size())
		{
			int[] n = s.route.get(s.index);
			aimX = n[0] + 0.5;
			aimZ = n[2] + 0.5;
			r.append(String.format(" | route step %d/%d: %d %.2f %d", s.index, s.route.size() - 1, n[0], ZombiePathing.floorOf(n), n[2]));
		}
		else
			r.append(tick < s.failedUntil ? " | no way there found (waiting to try again)" : " | going straight to it");
		// What is in front of it, towards where it is heading
		double dx = aimX - at.getX(), dz = aimZ - at.getZ(), len = Math.sqrt(dx * dx + dz * dz);
		if(len > 1.0E-3)
		{
			org.bukkit.block.Block ahead = at.getWorld().getBlockAt((int) Math.floor(at.getX() + dx / len * 0.6), (int) Math.floor(at.getY() + 0.01),
					(int) Math.floor(at.getZ() + dz / len * 0.6));
			r.append(" | ahead: below=").append(name(ahead.getRelative(0, -1, 0))).append(", feet=").append(name(ahead))
					.append(", head=").append(name(ahead.getRelative(0, 1, 0))).append(", above=").append(name(ahead.getRelative(0, 2, 0)));
		}
		r.append(" | standing on ").append(name(at.getWorld().getBlockAt(at.getBlockX(), (int) Math.floor(at.getY() - 0.01), at.getBlockZ())));
		return r.toString();
	}

	private static String name(org.bukkit.block.Block b)
	{
		return b.getBlockData().getAsString().replace("minecraft:", "");
	}

	private static boolean takeSearch(long tick)
	{
		if(budgetTick != tick)
		{
			budgetTick = tick;
			searchesLeft = SEARCHES_PER_TICK;
		}
		if(searchesLeft <= 0)
			return false;
		searchesLeft--;
		return true;
	}

	/** Hits the player when they are within reach with nothing in between, about once a second. */
	private static void attack(Game game, Mob mob, Player player, State s, long tick)
	{
		if(tick - s.lastAttack < ATTACK_TICKS || game.downedPlayerManager.isDownedPlayer(player) || game.busManager.shields(mob, player)
				|| !ZombiePathing.inReach(mob, player) || !ZombiePathing.canHit(mob, player, null))
			return;
		s.lastAttack = tick;
		game.spawnManager.markActive(mob);
		if(Denizens.is(mob))
			Denizens.attack(game, mob, player); // it never claws: it leaps onto their head
		else
			PeacefulArenaMobs.attackPlayer(mob, player);
	}

	// ---------------------------------------------------------------------------------------------------- facing

	/** How far the head turns toward its player in a tick, in degrees (Minecraft's own: Mob.getHeadRotSpeed). */
	private static final float HEAD_TURN = 10f;

	private static Field headRot;
	private static boolean headRotBroken;

	/**
	 * Turns a mob's head toward a point, a little at a time.
	 *
	 * Not {@code lookAt}, which turns the whole mob at once and is what made zombies spin. LivingEntity.lookAt sets
	 * yRot, yHeadRot and yBodyRot to the same angle and resets all three of their previous values, so there is nothing
	 * left for the client to interpolate between; and the client puts yRot straight onto the body of any mob that is
	 * moving (BodyRotationControl.clientTick). A zombie walking anywhere but at its player was therefore thrown round
	 * to face them every tick, twenty times a second. Writing yHeadRot on its own leaves yRot to Minecraft's move
	 * control, which points the mob where it is walking, and the body to tickHeadTurn - how a vanilla zombie glances
	 * at a player it is walking past.
	 *
	 * Falls back to lookAt if the field cannot be reached, so a mapping change costs the smoothness and not the heads.
	 */
	private static void face(Mob mob, Location target)
	{
		Location at = mob.getLocation();
		double dx = target.getX() - at.getX(), dz = target.getZ() - at.getZ();
		if(dx * dx + dz * dz < 1.0E-4)
			return; // standing on the spot: there is no direction to turn toward
		try
		{
			if(headRot == null && !headRotBroken)
				headRot = Class.forName("net.minecraft.world.entity.LivingEntity").getField("yHeadRot");
			if(headRot == null)
				throw new ReflectiveOperationException("no head rotation field");
			if(getHandle == null)
				getHandle = mob.getClass().getMethod("getHandle");
			Object handle = getHandle.invoke(mob);
			// the same way round as MoveControl and LookControl: atan2(z, x) turned a quarter round
			float wanted = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
			float head = headRot.getFloat(handle);
			float diff = wrap(wanted - head);
			headRot.setFloat(handle, head + Math.max(-HEAD_TURN, Math.min(HEAD_TURN, diff)));
		}
		catch(ReflectiveOperationException | RuntimeException e)
		{
			if(!headRotBroken)
			{
				headRotBroken = true;
				COMZombies.log.warning("[ZombieBrain] a mob's head rotation can't be reached (" + e
						+ "); zombies turn all at once again, and spin while they walk");
			}
			mob.lookAt(target);
		}
	}

	/** An angle in -180..180 (Mth.wrapDegrees). */
	private static float wrap(float a)
	{
		a %= 360f;
		return a >= 180f ? a - 360f : a < -180f ? a + 360f : a;
	}

	// ------------------------------------------------------------------------------------------- Minecraft's movement

	private static Method getHandle, getMoveControl, setWantedPosition;
	private static boolean moveControlBroken;

	/**
	 * Walks the mob towards a point with Minecraft's own movement control (it turns to it, walks at the mob's speed and
	 * jumps when the point is a step up), or, if that can't be reached on this server, by setting its velocity directly.
	 */
	private static void walkTo(Mob mob, State s, double x, double y, double z)
	{
		s.walking = true;
		// (first: a low gap it can duck under is no wall to slide along)
		ZombieDuck.update(mob, new Location(mob.getWorld(), x, y, z), s.mayDuck);
		double[] slid = alongWall(mob, x, y, z);
		x = slid[0];
		z = slid[1];
		if(!moveControlBroken)
		{
			try
			{
				if(getHandle == null)
					getHandle = mob.getClass().getMethod("getHandle");
				Object handle = getHandle.invoke(mob);
				if(getMoveControl == null)
					getMoveControl = handle.getClass().getMethod("getMoveControl");
				Object control = getMoveControl.invoke(handle);
				if(setWantedPosition == null)
					setWantedPosition = control.getClass().getMethod("setWantedPosition", double.class, double.class, double.class, double.class);
				setWantedPosition.invoke(control, x, y, z, 1.0);
				throughFluid(mob, x, z);
				return;
			}
			catch(ReflectiveOperationException | RuntimeException e)
			{
				// Only a method that could not be found rules it out for good; one mob failing once just moves directly this time
				if(setWantedPosition == null)
				{
					moveControlBroken = true;
					COMZombies.log.warning("[ZombieBrain] Minecraft's movement control can't be used (" + e + "); zombies are moved directly");
				}
			}
		}
		Location at = mob.getLocation();
		Vector dir = new Vector(x - at.getX(), 0, z - at.getZ());
		if(dir.lengthSquared() < 1.0E-4)
			return;
		var speed = mob.getAttribute(com.theprogrammingturkey.comz.util.ApiCompat.MOVEMENT_SPEED);
		double perTick = (speed != null ? speed.getValue() : 0.23) * 0.5;
		dir.normalize().multiply(perTick);
		boolean jump = y > at.getY() + 0.6 && mob.isOnGround() && dir.lengthSquared() > 0
				&& (x - at.getX()) * (x - at.getX()) + (z - at.getZ()) * (z - at.getZ()) < 1.6 * 1.6;
		mob.setVelocity(new Vector(dir.getX(), jump ? 0.42 : mob.getVelocity().getY(), dir.getZ()));
		mob.setRotation((float) Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ())), 0);
	}

	/** How much of its speed a mob keeps from one tick to the next walking on the ground (Minecraft: 0.6 x 0.91). */
	private static final double GROUND_DRAG = 0.546;

	/**
	 * In water or lava Minecraft slows a mob to a crawl (water to about a sixth of its speed on land, lava to about a
	 * twelfth), so there it is pushed straight along to the point at its speed on land instead. Its height is left to
	 * Minecraft (sinking, swimming up, climbing out at the edge). On land a mob covers speed squared / (1 - GROUND_DRAG) a
	 * tick: Minecraft uses its speed both as the push and as how hard it pushes.
	 */
	private static void throughFluid(Mob mob, double x, double z)
	{
		if(!mob.isInWater() && !mob.isInLava())
			return;
		Location at = mob.getLocation();
		double dx = x - at.getX(), dz = z - at.getZ(), dist = Math.sqrt(dx * dx + dz * dz);
		if(dist < 0.05)
			return;
		var attribute = mob.getAttribute(com.theprogrammingturkey.comz.util.ApiCompat.MOVEMENT_SPEED);
		double speed = attribute != null ? attribute.getValue() : 0.23;
		double perTick = Math.min(dist, speed * speed / (1 - GROUND_DRAG));
		mob.setVelocity(new Vector(dx / dist * perTick, mob.getVelocity().getY(), dz / dist * perTick));
	}
}
