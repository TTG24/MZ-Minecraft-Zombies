package com.theprogrammingturkey.comz.commands;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.game.Room;
import com.theprogrammingturkey.comz.game.actions.RoomSetupAction;
import com.theprogrammingturkey.comz.game.actions.RoomSpawnsAction;
import com.theprogrammingturkey.comz.game.features.Door;
import com.theprogrammingturkey.comz.game.managers.RoomManager;
import com.theprogrammingturkey.comz.spawning.SpawnPoint;
import com.theprogrammingturkey.comz.util.COMZPermission;
import com.theprogrammingturkey.comz.util.Colors;
import com.theprogrammingturkey.comz.util.CommandUtil;
import com.theprogrammingturkey.comz.util.Highlight;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The room commands (the arena can be left out when standing in it). Rooms tell where a player is, so zombies spawn only
 * where they can reach that player (see RoomManager).
 * <ul>
 * <li>/z roomadd (ar) [arena] &lt;name&gt; - draw a room; again with the same name to redraw it</li>
 * <li>/z editroom (er) [arena] &lt;name&gt; - change a room: its parts' corners and heights</li>
 * <li>/z roomremove [arena] &lt;name&gt;</li>
 * <li>/z rooms [arena] - list the rooms, their spawns and doors, and outline them (toggle)</li>
 * <li>/z roomspawns [arena] &lt;name&gt; - pick a room's spawns by hand</li>
 * <li>/z renameroom (rn) [arena] [name] &lt;new name&gt; - rename a room (no old name: the one you are in)</li>
 * </ul>
 */
public class RoomCommand extends SubCommand
{
	public enum Mode
	{
		ADD, EDIT, REMOVE, SHOW, SPAWNS, RENAME
	}

	private static final Set<UUID> SHOWING = new HashSet<>();
	private final Mode mode;

	public RoomCommand(COMZPermission permission, Mode mode)
	{
		super(permission);
		this.mode = mode;
	}

	@Override
	public boolean onCommand(Player player, String[] args)
	{
		if(!COMZPermission.EDIT_ARENA.hasPerm(player))
		{
			CommandUtil.noPermission(player, "edit rooms");
			return true;
		}
		if(mode == Mode.SHOW && SHOWING.remove(player.getUniqueId()))
		{
			CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Room outlines turned off.");
			return true;
		}
		Game game = args.length > 1 ? GameManager.INSTANCE.getGame(args[1]) : null;
		if(game == null)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + usage() + " (the arena can be left out while standing in it)");
			return true;
		}
		COMZombies plugin = COMZombies.getPlugin();
		switch(mode)
		{
			case ADD ->
			{
				if(plugin.activeActions.containsKey(player))
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "You are currently performing another action! Finish it first (type done or cancel).");
					return true;
				}
				if(args.length < 3 || !args[2].matches("[A-Za-z0-9_-]{1,24}"))
				{
					List<Room> here = args.length < 3 ? game.roomManager.roomsAt(player.getLocation()) : List.of();
					CommandUtil.sendMessageToPlayer(player, Colors.RED + usage() + Colors.GRAY + " (name: letters, numbers, - or _)"
							+ (here.isEmpty() ? "" : Colors.YELLOW + " You are in room " + RoomManager.names(here) + ": /z er changes it."));
					return true;
				}
				if(game.roomManager.getRoom(args[2]) != null)
					CommandUtil.sendMessageToPlayer(player, Colors.YELLOW + "Room " + args[2] + " exists: finishing this replaces its shape (hand-picked spawns are kept).");
				plugin.activeActions.put(player, new RoomSetupAction(player, game, args[2].toLowerCase()));
			}
			case EDIT ->
			{
				if(plugin.activeActions.containsKey(player))
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "You are currently performing another action! Finish it first (type done or cancel).");
					return true;
				}
				Room room = roomFor(player, game, args);
				if(room == null)
					return true;
				plugin.activeActions.put(player, new RoomSetupAction(player, game, room.getName(), room));
			}
			case REMOVE ->
			{
				Room room = roomFor(player, game, args);
				if(room == null)
					return true;
				// Without a name it removes the room you stand in, which can't be undone: run it twice to confirm
				String key = game.getName() + "/" + room.getName();
				Long asked = REMOVE_ASKED.remove(player.getUniqueId() + key);
				if(args.length < 3 && (asked == null || System.currentTimeMillis() - asked > CONFIRM_MS))
				{
					REMOVE_ASKED.put(player.getUniqueId() + key, System.currentTimeMillis());
					CommandUtil.sendMessageToPlayer(player, Colors.YELLOW + "Remove room " + room.getName() + " (the one you are in)? Run the command again within "
							+ CONFIRM_MS / 1000 + " seconds to confirm.");
					return true;
				}
				game.roomManager.removeRoom(room.getName());
				GameManager.INSTANCE.saveAllGames();
				CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Room " + room.getName() + " removed.");
			}
			case SPAWNS ->
			{
				if(plugin.activeActions.containsKey(player))
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "You are currently performing another action! Finish it first (type done or cancel).");
					return true;
				}
				Room room = roomFor(player, game, args);
				if(room == null)
					return true;
				plugin.activeActions.put(player, new RoomSpawnsAction(player, game, room));
			}
			case RENAME ->
			{
				if(args.length < 3)
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + usage());
					return true;
				}
				// One name: the new name of the room you are in; two: old name, then new name
				String newName = args.length >= 4 ? args[3] : args[2];
				Room room = roomFor(player, game, args.length >= 4 ? args : new String[]{args[0], args[1]});
				if(room == null)
					return true;
				if(!newName.matches("[A-Za-z0-9_-]{1,24}"))
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + usage() + Colors.GRAY + " (name: letters, numbers, - or _)");
					return true;
				}
				String oldName = room.getName();
				Room taken = game.roomManager.getRoom(newName);
				if(taken != null && taken != room)
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "There is already a room called " + taken.getName() + ".");
					return true;
				}
				// Someone drawing or changing this room saves it under its name on "done": that would bring the old name back
				for(var entry : plugin.activeActions.entrySet())
					if(entry.getValue() instanceof RoomSetupAction setup && setup.getKind() == RoomSetupAction.Kind.ROOM && setup.getGame() == game
								&& setup.getRoomName().equalsIgnoreCase(oldName))
					{
						CommandUtil.sendMessageToPlayer(player, Colors.RED + entry.getKey().getName() + " is changing room " + oldName + ": rename it once they type done or cancel.");
						return true;
					}
				game.roomManager.renameRoom(oldName, newName);
				GameManager.INSTANCE.saveAllGames();
				CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Room " + oldName + " is now called " + room.getName() + ".");
			}
			case SHOW ->
			{
				game.roomManager.relayout();
				List<Room> rooms = new ArrayList<>(game.roomManager.getRooms());
				List<Room> here = game.roomManager.roomsAt(player.getLocation());
				CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "" + rooms.size() + " room(s) in " + game.getName()
						+ (rooms.isEmpty() ? Colors.GRAY + ": zombies spawn near the players anywhere. Add one with /z roomadd." : "")
						+ Colors.GRAY + " You are " + (here.isEmpty() ? "in no room." : "in " + Colors.GREEN + RoomManager.names(here) + Colors.GRAY
						+ (here.size() > 1 ? " (they overlap here: zombies come from all of them)." : "."))
						+ " Run it again to turn the outlines off.");
				for(Room r : rooms)
					describe(player, game, r);
				SHOWING.add(player.getUniqueId()); com.theprogrammingturkey.comz.util.Highlight.restart(player, "Room");
				loop(player, game);
			}
		}
		return true;
	}

	private static final long CONFIRM_MS = 10_000;
	/** When each player asked to remove the room they stand in (by player + arena/room), to confirm by running it again. */
	private static final java.util.Map<String, Long> REMOVE_ASKED = new java.util.HashMap<>();

	/**
	 * The room the command is for: the one named, or (no name given) the one the player is standing in. Null after telling
	 * the player why when there is none.
	 */
	private Room roomFor(Player player, Game game, String[] args)
	{
		if(args.length >= 3)
		{
			Room room = game.roomManager.getRoom(args[2]);
			if(room == null)
				CommandUtil.sendMessageToPlayer(player, Colors.RED + "No room called " + args[2] + "! See /z rooms" + (mode == Mode.EDIT ? ", or draw it with /z roomadd." : "."));
			return room;
		}
		List<Room> here = game.roomManager.roomsAt(player.getLocation());
		if(here.isEmpty())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "You are not in a room of " + game.getName() + ": stand in one, or name it. " + usage());
			return null;
		}
		if(here.size() > 1)
		{
			// Overlapping rooms: don't guess which one is meant
			CommandUtil.sendMessageToPlayer(player, Colors.YELLOW + "You are in rooms " + RoomManager.names(here) + " (they overlap here): name the one you mean, e.g. /z "
					+ args[0] + " " + here.get(0).getName() + ".");
			return null;
		}
		return here.get(0);
	}

	private static void describe(Player player, Game game, Room r)
	{
		Set<SpawnPoint> spawns = game.roomManager.spawnsOf(r);
		String spawnList = spawns.stream().map(SpawnPoint::getID).collect(Collectors.joining(", "));
		List<String> doors = new ArrayList<>();
		for(Door d : game.doorManager.getDoors())
		{
			Set<Room> touched = game.roomManager.roomsOf(d);
			if(!touched.contains(r))
				continue;
			String others = touched.stream().filter(o -> o != r).map(Room::getName).collect(Collectors.joining("/"));
			doors.add(d.doorID + (others.isEmpty() ? "" : " to " + others));
		}
		player.sendMessage(Colors.GRAY + " - " + Colors.GREEN + r.getName() + Colors.GRAY + ": " + r.getParts().size() + " part(s), "
				+ game.roomManager.barriersOf(r).size() + " barrier(s), "
				+ (spawns.isEmpty() ? Colors.RED + "no spawns" + Colors.GRAY : spawns.size() + " spawn(s) " + (r.hasManualSpawns() ? "(by hand)" : "(from barriers)") + " [" + spawnList + "]")
				+ ", doors: " + (doors.isEmpty() ? "none" : String.join(", ", doors)));
	}

	private String usage()
	{
		return switch(mode)
		{
			case ADD -> "Usage: /z roomadd [arena] <name>";
			case EDIT -> "Usage: /z editroom [arena] [name] (no name: the room you are in)";
			case REMOVE -> "Usage: /z roomremove [arena] [name] (no name: the room you are in, run twice)";
			case SHOW -> "Usage: /z rooms [arena]";
			case SPAWNS -> "Usage: /z roomspawns [arena] [name] (no name: the room you are in)";
			case RENAME -> "Usage: /z renameroom [arena] [name] <new name> (one name: renames the room you are in)";
		};
	}

	private static void loop(Player player, Game game)
	{
		if(!SHOWING.contains(player.getUniqueId()) || !player.isOnline() || com.theprogrammingturkey.comz.util.Highlight.stale(game))
		{
			SHOWING.remove(player.getUniqueId());
			return;
		}
		drawRooms(player, game);
		com.theprogrammingturkey.comz.util.Highlight.redraw(player, "Room", () -> loop(player, game));
	}

	/** Turns this outline off for the player (used by /z showall to turn every outline off). */
	public static boolean stopShowing(UUID id)
	{
		return SHOWING.remove(id);
	}

	/** One frame of the room outlines: each room green (the ones you are in white), and their spawns. */
	public static void drawRooms(Player player, Game game)
	{
		List<Room> here = game.roomManager.roomsAt(player.getLocation());
		for(Room r : game.roomManager.getRooms())
		{
			boolean in = here.contains(r);
			for(Room.Part p : r.getParts())
				RoomSetupAction.drawPart(player, game.getWorld(), p, in ? RoomSetupAction.EDITING : RoomSetupAction.ROOM);
			if(in)
				for(SpawnPoint sp : game.roomManager.spawnsOf(r))
					Highlight.box(player, sp.getLocation(), Highlight.LINKED_SPAWN, 2);
		}
	}

	@Override
	public List<String> onTabComplete(Player player, String[] args)
	{
		if(args.length == 2)
			return GameManager.INSTANCE.getArenas().stream().filter(s -> s.toLowerCase().startsWith(args[1].toLowerCase())).collect(Collectors.toList());
		Game game = GameManager.INSTANCE.getGame(args[1]);
		if(game == null || args.length != 3 || mode == Mode.SHOW)
			return new ArrayList<>();
		return game.roomManager.getRooms().stream().map(Room::getName).filter(n -> n.startsWith(args[2].toLowerCase())).collect(Collectors.toList());
	}
}
