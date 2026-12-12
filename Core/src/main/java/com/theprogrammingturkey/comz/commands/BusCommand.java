package com.theprogrammingturkey.comz.commands;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.ArenaInstances;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.game.bus.BusPath;
import com.theprogrammingturkey.comz.game.bus.BusRoute;
import com.theprogrammingturkey.comz.game.bus.Buses;
import com.theprogrammingturkey.comz.util.COMZPermission;
import com.theprogrammingturkey.comz.util.Colors;
import com.theprogrammingturkey.comz.util.CommandUtil;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * An arena's bus route: the points the bus drives through in order (round and back to the first), some of them stops
 * where it waits for players. In a match the bus starts at the first stop. The arena can be left out when standing in it.
 * <pre>
 * /z bus [arena]                       the route, and these commands
 * /z bus [arena] point                 a point where you stand, after the last one
 * /z bus [arena] stop [name]           a stop where you stand, after the last point (the bus's front door stops there)
 * /z bus [arena] insert [stop [name]]  a point (or stop) where you stand, between the two points it is nearest
 * /z bus [arena] move                  the nearest point to where you stand
 * /z bus [arena] delete                the nearest point
 * /z bus [arena] rename &lt;name&gt;          the nearest stop
 * /z bus [arena] clear                 the whole route (run it twice)
 * /z bus [arena] show                  draws the route (again to stop)
 * /z bus [arena] test                  a bus on the route now, to try it (again to take it away); F starts it
 * /z bus [arena] tool                  a tool: left-click a point, right-click a stop, shift + left-click deletes the nearest
 * /z bus [arena] timer [seconds|off]   how long it waits at each stop before leaving by itself
 * /z bus [arena] link [clear]          links (or unlinks) the door looked at: the countdown waits until one is opened
 * </pre>
 */
public class BusCommand extends SubCommand
{
	private static final Set<UUID> SHOWING = new HashSet<>();
	private static final Map<UUID, Long> CLEARING = new HashMap<>();
	private static final Set<String> ACTIONS = Set.of("point", "stop", "insert", "move", "delete", "rename", "clear", "show", "test", "tool",
			"timer", "link");
	private static final Color PATH = Color.fromRGB(255, 170, 40), POINT = Color.fromRGB(255, 60, 40), STOP = Color.fromRGB(60, 255, 90);

	public BusCommand(COMZPermission permission)
	{
		super(permission);
	}

	@Override
	public boolean onCommand(Player player, String[] args)
	{
		if(!COMZPermission.EDIT_ARENA.hasPerm(player))
		{
			CommandUtil.noPermission(player, "edit arenas");
			return true;
		}
		// "/z bus test" (or show, stop...) with nothing after: the action, in the arena they're in, even with an arena that
		// has the action's name (an arena called "test" took "/z bus test" for "/z bus test" + no action)
		if(args.length == 2 && ACTIONS.contains(args[1].toLowerCase(Locale.ROOT)))
		{
			Game here = CommandManager.detectArena(player);
			if(here != null && !here.getName().equalsIgnoreCase(args[1]))
				args = new String[]{args[0], here.getName(), args[1]};
		}
		Game game = args.length > 1 ? GameManager.INSTANCE.getGame(args[1]) : null;
		if(game == null)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "/z bus [arena] <point|stop|insert|move|delete|rename|clear|show|test|tool|timer|link> (the arena can be left out while standing in it)");
			return true;
		}
		if(ArenaInstances.INSTANCE.isInstanceWorld(game.getWorld()) || game.isInstance())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "This is a copy of the arena for a match: lay the route out in the arena itself.");
			return true;
		}
		String action = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
		BusRoute route = game.busManager.getRoute();
		boolean sameWorld = player.getWorld().equals(game.getWorld());
		if(!sameWorld && List.of("point", "stop", "insert", "move", "delete", "rename").contains(action))
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Stand in " + game.getName() + "'s world to change its bus route.");
			return true;
		}
		Location here = player.getLocation();
		if(List.of("point", "stop", "insert", "move").contains(action) && game.arena.areMinAndMaxSet() && !game.arena.containsCopySelection(here))
		{
			// (a match is a copy of what's between the corners: a route outside them would stop the arena being copied)
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "That's outside " + game.getName() + "'s corners: the bus drives inside the arena."
					+ " Expand them (/z setregion or its corners) to take in the road.");
			return true;
		}
		switch(action)
		{
			case "" -> info(player, game, route);
			case "point", "stop" ->
			{
				boolean stop = action.equals("stop");
				route.nodes.add(new BusRoute.Node(here.getX(), here.getY(), here.getZ(), stop, stop ? name(args, 3) : ""));
				saved(player, game, (stop ? "Stop " : "Point ") + route.nodes.size() + " added where you stand.");
			}
			case "insert" ->
			{
				if(route.nodes.size() < 2)
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "The route needs two points first: use /z bus point.");
					return true;
				}
				int after = nearestSegment(route, here);
				boolean stop = args.length > 3 && args[3].equalsIgnoreCase("stop");
				route.nodes.add(after + 1, new BusRoute.Node(here.getX(), here.getY(), here.getZ(), stop, stop ? name(args, 4) : ""));
				saved(player, game, (stop ? "Stop" : "Point") + " put in as point " + (after + 2) + ".");
			}
			case "move" ->
			{
				int i = nearest(route, here, 12);
				if(i < 0)
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "No point of the route within 12 blocks.");
					return true;
				}
				BusRoute.Node n = route.nodes.get(i);
				n.x = here.getX();
				n.y = here.getY();
				n.z = here.getZ();
				saved(player, game, "Point " + (i + 1) + " moved to where you stand.");
			}
			case "delete" ->
			{
				int i = nearest(route, here, 12);
				if(i < 0)
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "No point of the route within 12 blocks.");
					return true;
				}
				route.nodes.remove(i);
				saved(player, game, "Point " + (i + 1) + " removed.");
			}
			case "rename" ->
			{
				int i = nearestStop(route, here, 12);
				if(i < 0 || args.length < 4)
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + (i < 0 ? "No stop within 12 blocks." : "/z bus [arena] rename <name>"));
					return true;
				}
				route.nodes.get(i).name = name(args, 3);
				saved(player, game, "The stop is called " + route.nodes.get(i).name + ".");
			}
			case "clear" ->
			{
				Long asked = CLEARING.remove(player.getUniqueId());
				if(asked == null || System.currentTimeMillis() - asked > 15000)
				{
					CLEARING.put(player.getUniqueId(), System.currentTimeMillis());
					CommandUtil.sendMessageToPlayer(player, Colors.YELLOW + "This takes away all " + route.nodes.size() + " points of " + game.getName()
							+ "'s bus route. Run it again within 15 seconds to do it.");
					return true;
				}
				route.nodes.clear();
				saved(player, game, "The bus route is gone.");
			}
			case "show" ->
			{
				if(SHOWING.remove(player.getUniqueId()))
				{
					CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Bus route drawing turned off.");
					return true;
				}
				SHOWING.add(player.getUniqueId()); com.theprogrammingturkey.comz.util.Highlight.restart(player, "Bus");
				CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Drawing " + game.getName() + "'s bus route: " + Colors.GOLD + "orange"
						+ Colors.GRAY + " the way it drives, " + Colors.RED + "red" + Colors.GRAY + " its points, " + Colors.GREEN + "green" + Colors.GRAY
						+ " its stops. Run it again to stop.");
				loop(player, game);
			}
			case "tool" ->
			{
				player.getInventory().addItem(com.theprogrammingturkey.comz.game.bus.BusTool.make(game));
				CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Bus route tool for " + game.getName() + ": " + Colors.GOLD + "left-click"
						+ Colors.GRAY + " a point, " + Colors.GOLD + "right-click" + Colors.GRAY + " a stop (each after the last point), " + Colors.GOLD
						+ "shift + left-click" + Colors.GRAY + " deletes the nearest. On top of the block you look at. Held, it draws the route.");
			}
			case "test" ->
			{
				if(Buses.test(game) == null && !route.usable())
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "The route needs at least 3 points, one of them a stop.");
					return true;
				}
				boolean on = Buses.toggleTest(game, route);
				CommandUtil.sendMessageToPlayer(player, on ? Colors.DARK_GREEN + "A bus waits at the first stop. Press F at its door to get on, F on it to start it;"
						+ " F at another stop calls it there. Run /z bus test again to take it away." : Colors.GRAY + "The test bus is gone.");
			}
			case "timer" ->
			{
				if(args.length < 4)
				{
					CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "The bus waits " + (route.timer > 0 ? route.timer + " seconds" : "until a player starts it")
							+ " at each stop" + (route.links.isEmpty() ? "." : ", counting down once a linked door is open.") + Colors.GRAY
							+ " /z bus timer <seconds|off> changes it.");
					return true;
				}
				int seconds;
				try
				{
					seconds = args[3].equalsIgnoreCase("off") ? 0 : Integer.parseInt(args[3]);
				}
				catch(NumberFormatException e)
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "/z bus [arena] timer <seconds|off>");
					return true;
				}
				route.timer = Math.max(0, seconds);
				saved(player, game, route.timer > 0 ? "The bus leaves each stop by itself after " + route.timer + " seconds"
						+ (route.links.isEmpty() ? "." : ", counting once a linked door is open.") : "The bus only leaves when a player starts it.");
			}
			case "link" ->
			{
				if(args.length > 3 && args[3].equalsIgnoreCase("clear"))
				{
					route.links.clear();
					saved(player, game, "No doors linked: the countdown runs from the start.");
					return true;
				}
				com.theprogrammingturkey.comz.game.features.Door door = doorAt(player, game);
				if(door == null)
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "Look at a door of " + game.getName() + " (its blocks or its sign), or stand by one.");
					return true;
				}
				if(route.links.remove(door.doorID))
				{
					saved(player, game, "Door " + door.doorID + " unlinked" + (route.links.isEmpty() ? ": the countdown runs from the start." : "."));
					return true;
				}
				route.links.add(door.doorID);
				if(route.timer <= 0)
					route.timer = 300;
				saved(player, game, "Door " + door.doorID + " linked: the bus's countdown (" + route.timer + " seconds a stop, /z bus timer) starts once "
						+ (route.links.size() > 1 ? "one of its " + route.links.size() + " linked doors" : "it") + " is opened.");
			}
			default -> CommandUtil.sendMessageToPlayer(player, Colors.RED + "/z bus [arena] <point|stop|insert|move|delete|rename|clear|show|test|tool|timer|link>");
		}
		return true;
	}

	/** From the console: /z bus <arena> test (on or off), go (the test bus leaves its stop), status (where it is, how it sits). */
	public static void console(org.bukkit.command.CommandSender sender, String[] args)
	{
		Game game = GameManager.INSTANCE.getGame(args[1]);
		if(game == null || game.isInstance())
		{
			sender.sendMessage("No arena called " + args[1]);
			return;
		}
		BusRoute route = game.busManager.getRoute();
		switch(args[2].toLowerCase(Locale.ROOT))
		{
			case "test" ->
			{
				if(Buses.test(game) == null && !route.usable())
				{
					sender.sendMessage("The route needs at least 3 points, one of them a stop");
					return;
				}
				sender.sendMessage(Buses.toggleTest(game, route) ? "Test bus on" : "Test bus off");
			}
			case "go" ->
			{
				com.theprogrammingturkey.comz.game.bus.Bus bus = Buses.test(game);
				sender.sendMessage(bus == null ? "No test bus" : bus.leave(null) ? "Leaving" : "It isn't waiting at a stop");
			}
			case "status" ->
			{
				com.theprogrammingturkey.comz.game.bus.Bus bus = Buses.test(game) != null ? Buses.test(game) : game.busManager.getBus();
				if(bus != null)
					sender.sendMessage(bus.status());
				// the matches' buses (each in its copy of the arena)
				for(com.theprogrammingturkey.comz.game.bus.Bus b : Buses.running())
					if(b != bus)
						sender.sendMessage("[" + b.worldName() + "] " + b.status());
				if(bus == null && Buses.running().isEmpty())
					sender.sendMessage("No bus");
			}
			default -> sender.sendMessage("/z bus <arena> test|go|status");
		}
	}

	/** The arena door the player looks at (a block of it or its sign, within 10 blocks), or else the nearest within 6. */
	private static com.theprogrammingturkey.comz.game.features.Door doorAt(Player player, Game game)
	{
		org.bukkit.block.Block b = player.getTargetBlockExact(10);
		if(b != null)
		{
			com.theprogrammingturkey.comz.game.features.Door d = game.doorManager.getDoorFromBlock(b.getLocation());
			if(d == null)
				d = game.doorManager.getDoorFromSign(b.getLocation());
			if(d != null)
				return d;
		}
		com.theprogrammingturkey.comz.game.features.Door best = null;
		double bestD = 6 * 6;
		for(com.theprogrammingturkey.comz.game.features.Door d : game.doorManager.getDoors())
		{
			List<Location> spots = new java.util.ArrayList<>(d.getBlockLocations());
			spots.addAll(d.getSignsLocations());
			for(Location l : spots)
			{
				if(l.getWorld() == null || !l.getWorld().equals(player.getWorld()))
					continue;
				double dd = l.clone().add(0.5, 0.5, 0.5).distanceSquared(player.getLocation());
				if(dd < bestD)
				{
					bestD = dd;
					best = d;
				}
			}
		}
		return best;
	}

	private static String name(String[] args, int from)
	{
		if(args.length <= from)
			return "";
		return String.join(" ", java.util.Arrays.copyOfRange(args, from, args.length)).replaceAll("[^A-Za-z0-9 _'.-]", "").trim();
	}

	/** Saves the arena; a test drive running starts again on the new route. */
	private static void saved(Player player, Game game, String what)
	{
		GameManager.INSTANCE.saveAllGames();
		BusRoute route = game.busManager.getRoute();
		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + what + Colors.GRAY + " (" + route.nodes.size() + " points, " + route.stops() + " stops"
				+ (route.nodes.size() >= 3 ? String.format(Locale.ROOT, ", %.0f blocks round", route.path().length()) : "") + ")");
		if(route.nodes.size() < 3)
			CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "It needs at least 3 points to drive.");
		else if(route.stops() == 0)
			CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "It needs a stop (/z bus stop) for the bus to wait at.");
		if(Buses.test(game) != null)
		{
			Buses.toggleTest(game, route);
			if(route.usable())
				Buses.toggleTest(game, route);
		}
	}

	private static void info(Player player, Game game, BusRoute route)
	{
		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + game.getName() + "'s bus route: " + route.nodes.size() + " points, " + route.stops() + " stops"
				+ (route.nodes.size() >= 3 ? String.format(Locale.ROOT, ", %.0f blocks round", route.path().length()) : "") + ".");
		int stop = 0;
		for(int i = 0; i < route.nodes.size(); i++)
		{
			BusRoute.Node n = route.nodes.get(i);
			player.sendMessage(Colors.GRAY + " " + (i + 1) + ". " + (n.stop ? Colors.GREEN + route.stopName(stop++) : Colors.GOLD + "point") + Colors.GRAY
					+ String.format(Locale.ROOT, " %.1f %.1f %.1f", n.x, n.y, n.z));
		}
		player.sendMessage(Colors.GRAY + "Lay it out by walking the road: " + Colors.GOLD + "/z bus point" + Colors.GRAY + " at each bend, " + Colors.GOLD
				+ "/z bus stop [name]" + Colors.GRAY + " where it should wait (its front door stops there). It drives round from the last point back to the first."
				+ " Also: insert, move, delete, rename, clear, show, test, and tool (lay it out by clicking).");
		player.sendMessage(Colors.GRAY + "Timer: " + Colors.WHITE + (route.timer > 0 ? route.timer + " seconds a stop" : "off (it leaves when started)") + Colors.GRAY
				+ " (/z bus timer). Linked doors: " + Colors.WHITE + (route.links.isEmpty() ? "none" : String.join(", ", route.links)) + Colors.GRAY
				+ " (/z bus link: the countdown waits for one of them to be opened).");
	}

	private static int nearest(BusRoute route, Location at, double within)
	{
		int best = -1;
		double bestD = within * within;
		for(int i = 0; i < route.nodes.size(); i++)
		{
			BusRoute.Node n = route.nodes.get(i);
			double d = sq(n.x - at.getX()) + sq(n.y - at.getY()) + sq(n.z - at.getZ());
			if(d <= bestD)
			{
				bestD = d;
				best = i;
			}
		}
		return best;
	}

	private static int nearestStop(BusRoute route, Location at, double within)
	{
		int best = -1;
		double bestD = within * within;
		for(int i = 0; i < route.nodes.size(); i++)
		{
			BusRoute.Node n = route.nodes.get(i);
			double d = sq(n.x - at.getX()) + sq(n.y - at.getY()) + sq(n.z - at.getZ());
			if(n.stop && d <= bestD)
			{
				bestD = d;
				best = i;
			}
		}
		return best;
	}

	/** The point after which a new point at `at` goes: the start of the segment (last to first included) nearest it. */
	private static int nearestSegment(BusRoute route, Location at)
	{
		int best = 0;
		double bestD = Double.MAX_VALUE;
		int n = route.nodes.size();
		for(int i = 0; i < n; i++)
		{
			BusRoute.Node a = route.nodes.get(i), b = route.nodes.get((i + 1) % n);
			double dx = b.x - a.x, dz = b.z - a.z;
			double len = dx * dx + dz * dz;
			double t = len < 1e-9 ? 0 : Math.max(0, Math.min(1, ((at.getX() - a.x) * dx + (at.getZ() - a.z) * dz) / len));
			double d = sq(a.x + dx * t - at.getX()) + sq(a.z + dz * t - at.getZ());
			if(d < bestD)
			{
				bestD = d;
				best = i;
			}
		}
		return best;
	}

	private static double sq(double v)
	{
		return v * v;
	}

	private static void loop(Player player, Game game)
	{
		if(!SHOWING.contains(player.getUniqueId()) || !player.isOnline() || com.theprogrammingturkey.comz.util.Highlight.stale(game))
		{
			SHOWING.remove(player.getUniqueId());
			return;
		}
		draw(player, game);
		com.theprogrammingturkey.comz.util.Highlight.redraw(player, "Bus", () -> loop(player, game));
	}

	/** One frame of the route: the curve the bus drives, its points and its stops (near the player). */
	public static void draw(Player player, Game game)
	{
		if(!player.getWorld().equals(game.getWorld()))
			return;
		BusRoute route = game.busManager.getRoute();
		Location me = player.getLocation();
		double reach = 64 * 64;
		if(route.nodes.size() >= 3)
		{
			BusPath path = route.path();
			for(double s = 0; s < path.length(); s += 1.0)
			{
				double[] p = path.pos(s);
				if(sq(p[0] - me.getX()) + sq(p[2] - me.getZ()) > reach)
					continue;
				player.spawnParticle(Particle.DUST, p[0], p[1] + 0.3, p[2], 1, 0, 0, 0, 0, new Particle.DustOptions(PATH, 1.2f));
			}
		}
		else
			for(int i = 0; i + 1 < route.nodes.size(); i++)
			{
				BusRoute.Node a = route.nodes.get(i), b = route.nodes.get(i + 1);
				double len = Math.sqrt(sq(b.x - a.x) + sq(b.y - a.y) + sq(b.z - a.z));
				for(double t = 0; t < len; t += 1.0)
				{
					double f = t / len;
					player.spawnParticle(Particle.DUST, a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f + 0.3, a.z + (b.z - a.z) * f, 1, 0, 0, 0, 0,
							new Particle.DustOptions(PATH, 1.0f));
				}
			}
		for(BusRoute.Node n : route.nodes)
		{
			if(sq(n.x - me.getX()) + sq(n.z - me.getZ()) > reach)
				continue;
			Color c = n.stop ? STOP : POINT;
			for(double y = 0; y < (n.stop ? 3.0 : 1.6); y += 0.25)
				player.spawnParticle(Particle.DUST, n.x, n.y + y, n.z, 1, 0, 0, 0, 0, new Particle.DustOptions(c, n.stop ? 1.8f : 1.4f));
		}
	}
}
