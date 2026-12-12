package com.theprogrammingturkey.comz.commands;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.game.Room;
import com.theprogrammingturkey.comz.game.actions.RoomSetupAction;
import com.theprogrammingturkey.comz.util.COMZPermission;
import com.theprogrammingturkey.comz.util.Colors;
import com.theprogrammingturkey.comz.util.CommandUtil;
import org.bukkit.Color;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The extraction point commands (the arena can be left out when standing in it). Extraction points are where a match can
 * be left with bonus money (see ExtractionManager); they are drawn like rooms.
 * <ul>
 * <li>/z extractadd (exa) [arena] &lt;name&gt; - draw a point; again with the same name to redraw it</li>
 * <li>/z editextract (exe) [arena] [name] - change a point's parts (no name: the one you are in)</li>
 * <li>/z extractremove (exr) [arena] &lt;name&gt;</li>
 * <li>/z extracts (exs) [arena] - list the points and outline them (toggle)</li>
 * </ul>
 */
public class ExtractCommand extends SubCommand
{
	public enum Mode
	{
		ADD, EDIT, REMOVE, SHOW
	}

	private static final Color POINT = Color.fromRGB(255, 190, 40);
	private static final Set<UUID> SHOWING = new HashSet<>();
	private final Mode mode;

	public ExtractCommand(COMZPermission permission, Mode mode)
	{
		super(permission);
		this.mode = mode;
	}

	@Override
	public boolean onCommand(Player player, String[] args)
	{
		if(!COMZPermission.EDIT_ARENA.hasPerm(player))
		{
			CommandUtil.noPermission(player, "edit extraction points");
			return true;
		}
		if(mode == Mode.SHOW && SHOWING.remove(player.getUniqueId()))
		{
			CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Extraction point outlines turned off.");
			return true;
		}
		Game game = args.length > 1 ? GameManager.INSTANCE.getGame(args[1]) : null;
		if(game == null)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + usage() + " (the arena can be left out while standing in it)");
			return true;
		}
		COMZombies plugin = COMZombies.getPlugin();
		if((mode == Mode.ADD || mode == Mode.EDIT) && plugin.activeActions.containsKey(player))
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "You are currently performing another action! Finish it first (type done or cancel).");
			return true;
		}
		switch(mode)
		{
			case ADD ->
			{
				if(args.length < 3 || !args[2].matches("[A-Za-z0-9_-]{1,24}"))
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + usage() + Colors.GRAY + " (name: letters, numbers, - or _)");
					return true;
				}
				if(game.extractionManager.getPoint(args[2]) != null)
					CommandUtil.sendMessageToPlayer(player, Colors.YELLOW + "Extraction point " + args[2] + " exists: finishing this replaces its shape.");
				plugin.activeActions.put(player, new RoomSetupAction(player, game, args[2].toLowerCase(), null, RoomSetupAction.Kind.EXTRACTION));
			}
			case EDIT ->
			{
				Room point;
				if(args.length >= 3)
					point = game.extractionManager.getPoint(args[2]);
				else
				{
					List<Room> here = game.extractionManager.pointsAt(player.getLocation());
					point = here.size() == 1 ? here.get(0) : null;
				}
				if(point == null)
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + (args.length >= 3 ? "No extraction point called " + args[2] + "! See /z extracts."
							: "Stand in one extraction point of " + game.getName() + ", or name it. " + usage()));
					return true;
				}
				plugin.activeActions.put(player, new RoomSetupAction(player, game, point.getName(), point, RoomSetupAction.Kind.EXTRACTION));
			}
			case REMOVE ->
			{
				if(args.length < 3 || !game.extractionManager.removePoint(args[2]))
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + (args.length < 3 ? usage() : "No extraction point called " + args[2] + "! See /z extracts."));
					return true;
				}
				GameManager.INSTANCE.saveAllGames();
				CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Extraction point " + args[2].toLowerCase() + " removed.");
			}
			case SHOW ->
			{
				List<Room> points = new ArrayList<>(game.extractionManager.getPoints());
				CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "" + points.size() + " extraction point(s) in " + game.getName()
						+ (points.isEmpty() ? Colors.GRAY + ": extraction is off here. Add one with /z extractadd." : Colors.GRAY + ". Run it again to turn the outlines off."));
				for(Room p : points)
				{
					Room.Part first = p.getParts().get(0);
					player.sendMessage(Colors.GRAY + " - " + Colors.GOLD + p.getName() + Colors.GRAY + ": " + p.getParts().size() + " part(s), x " + first.minX + ".." + first.maxX
							+ ", y " + first.minY + ".." + first.maxY + ", z " + first.minZ + ".." + first.maxZ);
				}
				SHOWING.add(player.getUniqueId()); com.theprogrammingturkey.comz.util.Highlight.restart(player, "Extract");
				loop(player, game);
			}
		}
		return true;
	}

	private static void loop(Player player, Game game)
	{
		if(!SHOWING.contains(player.getUniqueId()) || !player.isOnline() || com.theprogrammingturkey.comz.util.Highlight.stale(game))
		{
			SHOWING.remove(player.getUniqueId());
			return;
		}
		drawPoints(player, game);
		com.theprogrammingturkey.comz.util.Highlight.redraw(player, "Extract", () -> loop(player, game));
	}

	/** Turns this outline off for the player (used by /z showall to turn every outline off). */
	public static boolean stopShowing(UUID id)
	{
		return SHOWING.remove(id);
	}

	/** One frame of the extraction point outlines. */
	public static void drawPoints(Player player, Game game)
	{
		for(Room point : game.extractionManager.getPoints())
			game.extractionManager.drawPoint(player, point, POINT);
	}

	private String usage()
	{
		return switch(mode)
		{
			case ADD -> "Usage: /z extractadd [arena] <name>";
			case EDIT -> "Usage: /z editextract [arena] [name] (no name: the point you are in)";
			case REMOVE -> "Usage: /z extractremove [arena] <name>";
			case SHOW -> "Usage: /z extracts [arena]";
		};
	}

	@Override
	public List<String> onTabComplete(Player player, String[] args)
	{
		if(args.length == 2)
			return GameManager.INSTANCE.getArenas().stream().filter(s -> s.toLowerCase().startsWith(args[1].toLowerCase())).collect(Collectors.toList());
		Game game = GameManager.INSTANCE.getGame(args[1]);
		if(game == null || args.length != 3 || mode == Mode.SHOW)
			return new ArrayList<>();
		return game.extractionManager.getPoints().stream().map(Room::getName).filter(n -> n.startsWith(args[2].toLowerCase())).collect(Collectors.toList());
	}
}
