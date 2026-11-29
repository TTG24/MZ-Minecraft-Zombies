package com.theprogrammingturkey.comz.game.managers;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.Room;
import com.theprogrammingturkey.comz.game.features.Barrier;
import com.theprogrammingturkey.comz.game.features.Door;
import com.theprogrammingturkey.comz.spawning.SpawnPoint;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The rooms of an arena (see {@link Room}) and what they mean for spawning. With no rooms set up nothing changes.
 * <p>
 * When a player is in a room, the zombies spawned for them come only from the spawns of that room and of the rooms joined
 * to it by a door that is open (the area the player can walk to). A room's spawns are the spawns of the barriers in or
 * touching it, plus any spawn inside it, unless they were picked by hand (/z roomspawns). Those spawns and barriers are
 * in use while a player can reach them, even when a door lists them as behind it (a second player start behind a closed
 * door still gets its zombies).
 * <p>
 * A player where rooms overlap is in all of them (zombies come from each). A player who is in no room (a gap between two
 * rooms, a doorway) counts as in the last rooms they were in; one who was never in a room, or whose area has no spawns,
 * gets zombies as before (the nearest open spawns, anywhere).
 */
public class RoomManager
{
	/** How far (in blocks) a barrier or door may be from a room's outline to belong to it (a window in the room's wall). */
	private static final int TOUCH = 1;

	private final Game game;
	private final Map<String, Room> rooms = new LinkedHashMap<>();
	/** The rooms each player was last seen in (more than one where rooms overlap). */
	private final Map<UUID, Set<Room>> lastRooms = new HashMap<>();

	// Worked out from the map once a match runs, and dropped when it ends or a room changes (doors, barriers and spawns
	// are only edited outside matches)
	private Map<Door, Set<Room>> doorRooms;
	private Map<Room, Set<SpawnPoint>> roomSpawns;
	private Map<Room, Set<Barrier>> roomBarriers;

	// The rooms some player can walk to right now, and their spawns and barriers (see refresh)
	private Set<Room> occupied = Set.of();
	private Set<SpawnPoint> occupiedSpawns = Set.of();
	private Set<Barrier> occupiedBarriers = Set.of();
	private final Set<Room> noSpawnWarned = new HashSet<>();

	public RoomManager(Game game)
	{
		this.game = game;
	}

	public void load(JsonArray json)
	{
		rooms.clear();
		for(JsonElement e : json)
		{
			try
			{
				Room room = Room.load(e.getAsJsonObject());
				rooms.put(room.getName().toLowerCase(), room);
			}
			catch(RuntimeException ex)
			{
				COMZombies.log.log(Level.WARNING, "Skipped a broken room in {0}: {1}", new Object[]{game.getName(), e});
			}
		}
		forgetLayout();
	}

	public JsonArray save()
	{
		JsonArray json = new JsonArray();
		for(Room room : rooms.values())
			json.add(room.save());
		return json;
	}

	public Collection<Room> getRooms()
	{
		return rooms.values();
	}

	public boolean hasRooms()
	{
		return !rooms.isEmpty();
	}

	public Room getRoom(String name)
	{
		return rooms.get(name.toLowerCase());
	}

	/** Adds the room, or replaces the one with the same name (keeping its hand-picked spawns). */
	public void setRoom(Room room)
	{
		Room old = rooms.get(room.getName().toLowerCase());
		if(old != null && old.hasManualSpawns() && !room.hasManualSpawns())
			room.setManualSpawns(old.getManualSpawns());
		rooms.put(room.getName().toLowerCase(), room);
		relayout();
	}

	/**
	 * Renames a room, keeping its place in the list, its shape and its hand-picked spawns. False when there is no room
	 * called from, or another room is already called to.
	 */
	public boolean renameRoom(String from, String to)
	{
		Room room = rooms.get(from.toLowerCase());
		Room taken = rooms.get(to.toLowerCase());
		if(room == null || (taken != null && taken != room))
			return false;
		Map<String, Room> renamed = new LinkedHashMap<>();
		for(Map.Entry<String, Room> e : rooms.entrySet())
			if(e.getValue() == room)
				renamed.put(to.toLowerCase(), room);
			else
				renamed.put(e.getKey(), e.getValue());
		room.setName(to.toLowerCase());
		rooms.clear();
		rooms.putAll(renamed);
		return true;
	}

	public boolean removeRoom(String name)
	{
		boolean removed = rooms.remove(name.toLowerCase()) != null;
		relayout();
		return removed;
	}

	/** The room's spawns changed (hand-picked or back to automatic). */
	public void spawnsChanged()
	{
		relayout();
	}

	/** Drops everything worked out from the map, and who was in which room (the match ended). */
	public void reset()
	{
		lastRooms.clear();
		noSpawnWarned.clear();
		forgetLayout();
	}

	private void forgetLayout()
	{
		doorRooms = null;
		roomSpawns = null;
		roomBarriers = null;
		occupied = Set.of();
		occupiedSpawns = Set.of();
		occupiedBarriers = Set.of();
	}

	/**
	 * Every room at this spot (more than one where rooms overlap), oldest first: the ones holding the block of the feet, or
	 * failing that the ones holding the block under them (a room drawn on its floor). Empty when in none.
	 */
	public List<Room> roomsAt(Location loc)
	{
		List<Room> out = new ArrayList<>();
		if(rooms.isEmpty() || loc == null || loc.getWorld() == null || !loc.getWorld().equals(game.getWorld()))
			return out;
		int x = loc.getBlockX(), y = loc.getBlockY(), z = loc.getBlockZ();
		for(Room room : rooms.values())
			if(room.contains(x, y, z))
				out.add(room);
		if(out.isEmpty())
			for(Room room : rooms.values())
				if(room.contains(x, y - 1, z))
					out.add(room);
		return out;
	}

	/** The (oldest) room at this spot, or null; see {@link #roomsAt} for all of them. */
	public Room roomAt(Location loc)
	{
		List<Room> here = roomsAt(loc);
		return here.isEmpty() ? null : here.get(0);
	}

	/** The rooms the player is in, or the last ones they were in (between rooms); empty when they were never in one. */
	public Set<Room> roomsOf(Player player)
	{
		if(rooms.isEmpty())
			return Set.of();
		List<Room> now = roomsAt(player.getLocation());
		if(!now.isEmpty())
		{
			Set<Room> set = new LinkedHashSet<>(now);
			lastRooms.put(player.getUniqueId(), set);
			return set;
		}
		return lastRooms.getOrDefault(player.getUniqueId(), Set.of());
	}

	/** The room and every room joined to it by an open door (and so on, through further open doors). */
	public Set<Room> reachableFrom(Room start)
	{
		return start == null ? new LinkedHashSet<>() : reachableFrom(List.of(start));
	}

	/** The rooms and every room joined to any of them by an open door (and so on, through further open doors). */
	public Set<Room> reachableFrom(Collection<Room> starts)
	{
		Set<Room> seen = new LinkedHashSet<>();
		Map<Door, Set<Room>> doors = doorRooms();
		Deque<Room> todo = new ArrayDeque<>();
		for(Room start : starts)
			if(seen.add(start))
				todo.add(start);
		while(!todo.isEmpty())
		{
			Room room = todo.poll();
			for(Map.Entry<Door, Set<Room>> e : doors.entrySet())
			{
				if(!e.getKey().isOpened() || !e.getValue().contains(room))
					continue;
				for(Room other : e.getValue())
					if(seen.add(other))
						todo.add(other);
			}
		}
		return seen;
	}

	/** The first leg of a walk from room to room: through this open door into that room. */
	public record DoorStep(Door door, Room from, Room into) {}

	/**
	 * The first door on the shortest walk (fewest doors) from any of the rooms {@code from} to any of {@code to}, through
	 * open doors only; null when they are not joined that way, or already share a room.
	 */
	public DoorStep firstDoorTowards(Collection<Room> from, Collection<Room> to)
	{
		if(from.isEmpty() || to.isEmpty())
			return null;
		for(Room r : from)
			if(to.contains(r))
				return null;
		Map<Door, Set<Room>> doors = doorRooms();
		// (each room reached remembers the first step that led to it)
		Map<Room, DoorStep> first = new HashMap<>();
		Deque<Room> todo = new ArrayDeque<>();
		Set<Room> seen = new HashSet<>(from);
		todo.addAll(from);
		while(!todo.isEmpty())
		{
			Room room = todo.poll();
			for(Map.Entry<Door, Set<Room>> e : doors.entrySet())
			{
				if(!e.getKey().isOpened() || !e.getValue().contains(room))
					continue;
				for(Room other : e.getValue())
				{
					if(!seen.add(other))
						continue;
					DoorStep step = first.containsKey(room) ? first.get(room) : new DoorStep(e.getKey(), room, other);
					first.put(other, step);
					if(to.contains(other))
						return step;
					todo.add(other);
				}
			}
		}
		return null;
	}

	/** The rooms each door touches (a door between two rooms joins them once it is open). */
	public Set<Room> roomsOf(Door door)
	{
		return doorRooms().getOrDefault(door, Set.of());
	}

	/** The zombie spawns of the room: picked by hand, or those of its barriers plus any inside it. */
	public Set<SpawnPoint> spawnsOf(Room room)
	{
		if(roomSpawns == null)
			buildLayout();
		return roomSpawns.getOrDefault(room, Set.of());
	}

	/** The barriers in or touching the room's outline. */
	public Set<Barrier> barriersOf(Room room)
	{
		if(roomBarriers == null)
			buildLayout();
		return roomBarriers.getOrDefault(room, Set.of());
	}

	/**
	 * The spawns zombies for this player may come from: those of the rooms the player can walk to. null = any spawn (the
	 * player was never in a room, or those rooms have no spawns: then spawning works as without rooms).
	 */
	public Set<SpawnPoint> allowedSpawnsFor(Player player)
	{
		Set<Room> in = roomsOf(player);
		if(in.isEmpty())
			return null;
		Set<SpawnPoint> allowed = new HashSet<>();
		for(Room r : reachableFrom(in))
			allowed.addAll(spawnsOf(r));
		if(allowed.isEmpty())
		{
			if(noSpawnWarned.addAll(in))
				COMZombies.log.log(Level.WARNING, "[MZ] {0}: room {1} (and the rooms open to it) has no zombie spawns; its players get zombies from the nearest spawns anywhere. Check /z rooms.",
						new Object[]{game.getName(), names(in)});
			return null;
		}
		return allowed;
	}

	/**
	 * Works out which rooms the players can walk to right now (and so which spawns and barriers are in use). Called by the
	 * spawn loop while a match runs.
	 */
	public void refresh()
	{
		if(rooms.isEmpty())
			return;
		Set<Room> now = new HashSet<>();
		for(Player p : game.getPlayersInGame())
			now.addAll(reachableFrom(roomsOf(p)));
		Set<SpawnPoint> spawns = new HashSet<>();
		Set<Barrier> barriers = new HashSet<>();
		for(Room r : now)
		{
			spawns.addAll(spawnsOf(r));
			barriers.addAll(barriersOf(r));
		}
		occupied = now;
		occupiedSpawns = spawns;
		occupiedBarriers = barriers;
	}

	/** Is the spawn in a room some player can walk to right now? Then it is in use, whatever the doors say. */
	public boolean isSpawnInOccupiedArea(SpawnPoint point)
	{
		return occupiedSpawns.contains(point);
	}

	/** Is the barrier in a room some player can walk to right now? Then zombies may go for it, whatever the doors say. */
	public boolean isBarrierInOccupiedArea(Barrier barrier)
	{
		return occupiedBarriers.contains(barrier);
	}

	public Set<Room> getOccupiedRooms()
	{
		return occupied;
	}

	/** "a", "a and b", "a, b and c". */
	public static String names(Collection<Room> rooms)
	{
		List<String> n = new ArrayList<>();
		for(Room r : rooms)
			n.add(r.getName());
		if(n.size() <= 1)
			return n.isEmpty() ? "" : n.get(0);
		return String.join(", ", n.subList(0, n.size() - 1)) + " and " + n.get(n.size() - 1);
	}

	private Map<Door, Set<Room>> doorRooms()
	{
		if(doorRooms == null)
			buildLayout();
		return doorRooms;
	}

	private void buildLayout()
	{
		Map<Door, Set<Room>> doors = new HashMap<>();
		for(Door door : game.doorManager.getDoors())
		{
			Set<Room> touched = new LinkedHashSet<>();
			for(Room room : rooms.values())
				if(touches(room, door.getBlocks()))
					touched.add(room);
			if(!touched.isEmpty())
				doors.put(door, touched);
		}

		Map<Room, Set<Barrier>> barriers = new HashMap<>();
		Map<Room, Set<SpawnPoint>> spawns = new HashMap<>();
		for(Room room : rooms.values())
		{
			Set<Barrier> own = new LinkedHashSet<>();
			for(Barrier b : game.barrierManager.getBarriers())
				if(touches(room, b.getBlocks()))
					own.add(b);
			barriers.put(room, own);

			Set<SpawnPoint> sp = new LinkedHashSet<>();
			if(room.hasManualSpawns())
			{
				for(String id : room.getManualSpawns())
				{
					SpawnPoint p = game.spawnManager.getSpawnPoint(id);
					if(p != null)
						sp.add(p);
				}
			}
			else
				sp.addAll(automaticSpawns(room, own));
			spawns.put(room, sp);
		}
		doorRooms = doors;
		roomBarriers = barriers;
		roomSpawns = spawns;
	}

	/** Re-reads the doors, barriers and spawns around the rooms (they may have been edited since). */
	public void relayout()
	{
		forgetLayout();
		// (a match running meanwhile keeps its rooms open)
		refresh();
	}

	private static boolean touches(Room room, List<Block> blocks)
	{
		for(Block b : blocks)
			if(room.isNear(b.getX(), b.getY(), b.getZ(), TOUCH))
				return true;
		return false;
	}

	/** The spawns the room would get on its own (from its barriers and inside it), to show next to hand-picked ones. */
	public List<SpawnPoint> automaticSpawnsOf(Room room)
	{
		return new ArrayList<>(automaticSpawns(room, barriersOf(room)));
	}

	private Set<SpawnPoint> automaticSpawns(Room room, Collection<Barrier> barriers)
	{
		Set<SpawnPoint> sp = new LinkedHashSet<>();
		for(Barrier b : barriers)
			sp.addAll(game.barrierManager.spawnsFeeding(b));
		for(SpawnPoint p : game.spawnManager.getPoints())
		{
			Location l = p.getLocation();
			if(l != null && room.contains(l.getBlockX(), l.getBlockY(), l.getBlockZ()))
				sp.add(p);
		}
		return sp;
	}
}
