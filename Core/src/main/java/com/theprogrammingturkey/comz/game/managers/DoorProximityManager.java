package com.theprogrammingturkey.comz.game.managers;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.economy.PointManager;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.game.features.Barrier;
import com.theprogrammingturkey.comz.game.features.Door;
import com.theprogrammingturkey.comz.util.Colors;
import com.theprogrammingturkey.comz.util.CommandUtil;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;


/**
 * Shows actionbar tooltips for nearby doors, barriers and machines using the swap-hand key (F).
 * to buy it. Complements the existing door sign — the sign still works, this just removes the need to
 * walk right up to the sign to click it.
 */
public class DoorProximityManager
{
	public static final DoorProximityManager INSTANCE = new DoorProximityManager();

	private int taskId = -1;

	// Nearest door each player is standing in range of
	private final Map<Player, Door> nearDoors = new HashMap<>();
	// The actionbar message last shown per player, used to clear it when leaving range
	private final Map<Player, String> lastActionbar = new HashMap<>();
	/** hold: repairs only while F keeps coming (held key repeats); lastHeldNanos is the last F. */
	private record RepairSession(Barrier barrier, long nextRepairNanos, boolean hold, long lastHeldNanos)
	{
		RepairSession next(long nanos)
		{
			return new RepairSession(barrier, nanos, hold, lastHeldNanos);
		}
	}

	/**
	 * Hold-to-repair: a held key repeats F about 20-30 times a second (after the system's first repeat delay, up to about
	 * half a second), with or without the mod. No F for this long means the key was let go.
	 */
	private static final long HOLD_RELEASE_NANOS = 700_000_000L;
	private final Map<Player, RepairSession> repairs = new HashMap<>();
	private record NearbyTarget(Door door, Barrier barrier, MachineProximityManager.Target machine, double distanceSquared,
			com.theprogrammingturkey.comz.game.bus.Bus.Prompt bus)
	{
		NearbyTarget(Door door, Barrier barrier, MachineProximityManager.Target machine, double distanceSquared)
		{
			this(door, barrier, machine, distanceSquared, null);
		}
	}

	public String getKeyLabel()
	{
		return COMZombies.getPlugin().getConfig().getString("config.interaction.key",
				COMZombies.getPlugin().getConfig().getString("config.doorProximity.key", "F"));
	}

	private NearbyTarget findTarget(Player player)
	{
		Game game = GameManager.INSTANCE.getGame(player);
		if(game == null || game.getStatus() != Game.GameStatus.INGAME || game.isPlayerSpectating(player)
				|| !player.isValid() || player.isDead())
			return null;
		RepairSession session = repairs.get(player);
		if(session != null && canKeepRepairing(player, session.barrier()))
			return new NearbyTarget(null, session.barrier(), null, 0);
		Door door = getNearDoor(player);
		Barrier barrier = door == null ? getNearBarrier(player) : null;
		NearbyTarget target = null;
		if(door != null)
			target = new NearbyTarget(door, null, null, doorGap(door, player));
		else if(barrier != null)
			target = new NearbyTarget(null, barrier, null, barrierDistanceSquared(barrier, player));
		MachineProximityManager.Target machine = MachineProximityManager.nearest(game, player);
		if(machine != null && (target == null || machine.distanceSquared() < target.distanceSquared()))
			target = new NearbyTarget(null, null, machine, machine.distanceSquared());
		// the bus: on it, starting it comes first; at its door or a stop, it goes by distance like the rest
		com.theprogrammingturkey.comz.game.bus.Bus.Prompt bus = game.busManager.prompt(player);
		if(bus != null && (target == null || bus.distanceSquared() <= 0 || bus.distanceSquared() < target.distanceSquared()))
			target = new NearbyTarget(null, null, null, bus.distanceSquared(), bus);
		return target;
	}

	/** Re-evaluates the closest feature at keypress time and runs its existing interaction logic. */
	public boolean interactNearby(Player player)
	{
		RepairSession current = repairs.get(player);
		if(current != null && current.hold())
		{
			// Still holding F: keep going
			repairs.put(player, new RepairSession(current.barrier(), current.nextRepairNanos(), true, System.nanoTime()));
			return true;
		}
		if(stopRepairing(player))
			return true;
		NearbyTarget target = findTarget(player);
		if(target == null)
			return false;
		if(target.bus() != null)
			target.bus().run(player);
		else if(target.door() != null)
			buyDoor(target.door(), player);
		else if(target.barrier() != null)
			startRepairing(player, target.barrier());
		else
			MachineProximityManager.interact(target.machine(), GameManager.INSTANCE.getGame(player), player);
		return true;
	}

	private DoorProximityManager()
	{
	}

	/**
	 * Starts the repeating proximity check. Called once on plugin enable.
	 */
	public void start()
	{
		if(taskId != -1)
			return;
		com.theprogrammingturkey.comz.util.RepairLoop.watch(this::repairingBarriers);
		// Check every 4 ticks (200ms) — frequent enough to feel instant, light enough to be cheap
		taskId = COMZombies.scheduleTask(4, 4, this::checkProximity);
	}

	/**
	 * Stops the task and forgets every player. Called on plugin disable.
	 */
	public void stop()
	{
		if(taskId != -1)
		{
			COMZombies.getPlugin().getServer().getScheduler().cancelTask(taskId);
			taskId = -1;
		}
		clearAll();
		com.theprogrammingturkey.comz.util.RepairLoop.stopAll();
	}

	/**
	 * Forgets a single player (used when they leave a game so their actionbar is cleared).
	 */
	public void clearPlayer(Player player)
	{
		repairs.remove(player);
		nearDoors.remove(player);
		String last = lastActionbar.remove(player);
		if(last != null && last.isEmpty() == false)
			sendActionbar(player, "");
	}

	private void clearAll()
	{
		repairs.clear();
		for(Player player : lastActionbar.keySet())
			if(player.isOnline())
				sendActionbar(player, "");
		nearDoors.clear();
		lastActionbar.clear();
	}

	private void checkProximity()
	{
		// Repairs are the only part that needs work when nobody is mid-repair, so skip the
		// whole update pass in the common case where no player is actively repairing.
		if(!repairs.isEmpty())
			updateRepairs();
		if(!COMZombies.getPlugin().getConfig().getBoolean("config.doorProximity.enabled", true)
				&& !COMZombies.getPlugin().getConfig().getBoolean("config.barrierProximity.enabled", true)
				&& !COMZombies.getPlugin().getConfig().getBoolean("config.interaction.power.enabled", true)
				&& !COMZombies.getPlugin().getConfig().getBoolean("config.interaction.mystery_box.enabled", true)
				&& !COMZombies.getPlugin().getConfig().getBoolean("config.interaction.perk.enabled", true)
				&& !COMZombies.getPlugin().getConfig().getBoolean("config.interaction.pack_a_punch.enabled", true))
		{
			// Feature disabled — clear anything we had shown and stop tracking
			for(Player player : lastActionbar.keySet())
				sendActionbar(player, "");
			nearDoors.clear();
			lastActionbar.clear();
			return;
		}

		var config = COMZombies.getPlugin().getConfig();
		boolean perksEnabled = config.getBoolean("config.interaction.perk.enabled", true);
		double perkRadius = config.getDouble("config.interaction.perk.radius", 1.0);
		for(Game game : GameManager.INSTANCE.getGames())
		{
			if(game.getStatus() != Game.GameStatus.INGAME)
				continue;

			for(Player player : game.getPlayersInGame())
			{
				if(!player.isValid() || game.isPlayerSpectating(player))
				{
					clearPlayer(player);
					continue;
				}


				if(perksEnabled)
					game.perkManager.checkMachineBonus(game, player, perkRadius);

				RepairSession session = repairs.get(player);
				// An urgent extraction prompt (accept it now) goes before any door or machine; the others only show without one
				ExtractionManager.Prompt extraction = game.extractionManager.prompt(player);
				NearbyTarget target = extraction != null && extraction.urgent() ? null : findTarget(player);
				if(target == null)
				{
					nearDoors.remove(player);
					if(extraction == null)
						clearActionbar(player);
					else
					{
						lastActionbar.put(player, extraction.text());
						sendActionbar(player, extraction.text());
					}
					continue;
				}

				if(target.door() != null)
					nearDoors.put(player, target.door());
				else
					nearDoors.remove(player);
				String message = target.bus() != null ? target.bus().text() : target.door() != null ? tooltip(target.door(), player)
						: (target.barrier() != null ? barrierTooltip(target.barrier(), session != null,
								com.theprogrammingturkey.comz.util.Accessibility.get(player.getUniqueId()).holdRepair())
						: MachineProximityManager.tooltip(target.machine(), game, player, getKeyLabel()));
				// Refresh even unchanged text so the client's actionbar does not fade out.
				lastActionbar.put(player, message);
				sendActionbar(player, message);
			}
		}
	}

	/**
	 * Lowest squared distance from the player to any of the door's anchors (its sign or blocks).
	 * Anchors in another world are ignored; returns {@link Double#POSITIVE_INFINITY} when no anchor
	 * shares the player's world.
	 *
	 * @param door the door whose anchors to measure against
	 * @param playerLoc the player's location (its world identifies which anchors count)
	 * @return the minimum squared distance, or infinity if no anchor is in the player's world
	 */
	public static double minAnchorDistance(Door door, Location playerLoc)
	{
		double distance = Double.POSITIVE_INFINITY;
		for(Location anchor : door.getSignsLocations())
			if(playerLoc.getWorld().equals(anchor.getWorld()))
				distance = Math.min(distance, anchor.distanceSquared(playerLoc));
		for(Location anchor : door.getBlockLocations())
			if(playerLoc.getWorld().equals(anchor.getWorld()))
				distance = Math.min(distance, anchor.distanceSquared(playerLoc));
		return distance;
	}

	/**
	 * Finds the nearest unopened door to the player within {@code radiusSq}.
	 *
	 * <p>Each door is measured from its sign and its blocks, only in the player's world. A door
	 * qualifies if any anchor is within {@code radiusSq}; on a tie the first qualifying door wins
	 * (the same ordering the original per-anchor selection produced).
	 *
	 * @param doors the candidate doors, in iteration order
	 * @param playerLoc the player's location (its world identifies which anchors count)
	 * @param radiusSq the maximum squared distance at which a door still counts
	 * @return the nearest qualifying door, or null if none qualify
	 */
	public static Door nearestDoorIn(List<Door> doors, Location playerLoc, double radiusSq)
	{
		double best = radiusSq;
		Door bestDoor = null;
		for(Door door : doors)
		{
			if(door.isOpened())
				continue;
			// Measure from either the sign or any door block, only in the player's world.
			for(Location anchor : door.getSignsLocations())
			{
				if(anchor.getWorld() == null || anchor.getWorld() != playerLoc.getWorld())
					continue;
				double d = anchor.distanceSquared(playerLoc);
				if(d <= best)
				{
					best = d;
					bestDoor = door;
				}
			}
			for(Location anchor : door.getBlockLocations())
			{
				if(anchor.getWorld() == null || anchor.getWorld() != playerLoc.getWorld())
					continue;
				double d = anchor.distanceSquared(playerLoc);
				if(d <= best)
				{
					best = d;
					bestDoor = door;
				}
			}
		}
		return bestDoor;
	}

	private Door nearestDoor(Game game, Player player, double radiusSq)
	{
		double best = radiusSq;
		Door bestDoor = null;
		for(Door door : game.doorManager.getDoors())
		{
			if(door.isOpened())
				continue;
			double d = doorGap(door, player);
			if(d <= best)
			{
				best = d;
				bestDoor = door;
			}
		}
		return bestDoor;
	}

	/** Squared gap from the player's body to the door's nearest sign or block (see Reach). */
	private static double doorGap(Door door, Player player)
	{
		double distance = Double.POSITIVE_INFINITY;
		for(Location anchor : door.getSignsLocations())
			distance = Math.min(distance, com.theprogrammingturkey.comz.util.Reach.gapSquared(player, anchor));
		for(Location anchor : door.getBlockLocations())
			distance = Math.min(distance, com.theprogrammingturkey.comz.util.Reach.gapSquared(player, anchor));
		return distance;
	}

	/**
	 * Builds the tooltip text for a door based on the player's current situation.
	 * Messages come from config.doorProximity.tooltip and may use {key} and {price} placeholders.
	 * The no_funds message also supports {missing} for the additional points needed.
	 */
	private String tooltip(Door door, Player player)
	{
		String key = getKeyLabel();
		String path = "config.doorProximity.tooltip.";
		int price = door.getCost();

		String priceText = Colors.translateAlternateColorCodes('&',
				COMZombies.getPlugin().getConfig().getString(path + "price", "&e{price}"));
		priceText = priceText.replace("{price}", String.valueOf(price));

		if(door.isOpened())
			return format(path + "already_open", "&7Door is already open.", key, priceText);
		if(door.opensWhenLinked())
			return format(path + "needs_link", "&eLink every teleporter to the mainframe to open", key, priceText);
		if(door.requiresPower() && !gameIsPowered(player))
			return format(path + "no_power", "&cRequires power &7- {price} points", key, priceText);
		int points = PointManager.INSTANCE.getPlayerPoints(player).getPoints();
		if(!door.canOpen(points))
			return format(path + "no_funds", "&cNeed {missing} more points &7- {price} points", key, priceText)
					.replace("{missing}", String.valueOf(price - points));

		return format(path + "open", "&aPress {key} to open &7- {price} points", key, priceText);
	}

	private String format(String path, String def, String key, String priceText)
	{
		String value = COMZombies.getPlugin().getConfig().getString(path, def);
		if(value == null)
			value = def;
		value = value.replace("{key}", key).replace("{price}", priceText);
		return Colors.translateAlternateColorCodes('&', value);
	}

	private boolean gameIsPowered(Player player)
	{
		Game game = GameManager.INSTANCE.getGame(player);
		return game != null && game.isPowered();
	}

	/**
	 * @return the door a player is currently standing in range of, or null
	 */
	public Door getNearDoor(Player player)
	{
		if(!COMZombies.getPlugin().getConfig().getBoolean("config.doorProximity.enabled", true))
			return null;
		Game game = GameManager.INSTANCE.getGame(player);
		if(game == null || game.getStatus() != Game.GameStatus.INGAME || game.isPlayerSpectating(player))
			return null;
		// Recheck at keypress time instead of trusting the last proximity tick.
		double radius = COMZombies.getPlugin().getConfig().getDouble("config.doorProximity.radius", 1.0);
		Door door = nearestDoor(game, player, radius * radius);
		Barrier barrier = getNearBarrier(player);
		if(door != null && barrier != null)
			if(barrierDistanceSquared(barrier, player) <= doorGap(door, player))
				return null;
		return door;
	}

	/** Finds barriers from saved blocks, including when all blocks have been broken. */
	public Barrier getNearBarrier(Player player)
	{
		if(!COMZombies.getPlugin().getConfig().getBoolean("config.barrierProximity.enabled", true))
			return null;
		Game game = GameManager.INSTANCE.getGame(player);
		if(game == null || game.getStatus() != Game.GameStatus.INGAME || game.isPlayerSpectating(player))
			return null;
		double radius = COMZombies.getPlugin().getConfig().getDouble("config.barrierProximity.radius", 1.0);
		double best = radius * radius;
		Barrier nearest = null;
		for(Barrier barrier : game.barrierManager.getBarriers())
		{
			double distance = barrierDistanceSquared(barrier, player);
			if(distance <= best)
			{
				best = distance;
				nearest = barrier;
			}
		}
		return nearest;
	}

	private double barrierDistanceSquared(Barrier barrier, Player player)
	{
		double best = Double.POSITIVE_INFINITY;
		for(Block block : barrier.getBlocks())
			if(player.getWorld().equals(block.getWorld()))
				best = Math.min(best, com.theprogrammingturkey.comz.util.Reach.gapSquared(player, block.getLocation()));
		return best;
	}

	public void startRepairing(Player player, Barrier barrier)
	{
		if(barrier.getStage() > -1 && canKeepRepairing(player, barrier))
		{
			long now = System.nanoTime();
			boolean hold = com.theprogrammingturkey.comz.util.Accessibility.get(player.getUniqueId()).holdRepair();
			repairs.put(player, new RepairSession(barrier, now + 1_000_000_000L, hold, now));
			com.theprogrammingturkey.comz.util.RepairLoop.wake();
		}
	}

	/** The barriers someone is repairing right now (the repair loop sound plays at these). */
	private Set<Barrier> repairingBarriers()
	{
		Set<Barrier> out = new HashSet<>();
		for(RepairSession session : repairs.values())
			out.add(session.barrier());
		return out;
	}

	public boolean stopRepairing(Player player)
	{
		return repairs.remove(player) != null;
	}

	private boolean canKeepRepairing(Player player, Barrier barrier)
	{
		Game game = GameManager.INSTANCE.getGame(player);
		double radius = COMZombies.getPlugin().getConfig().getDouble("config.barrierProximity.radius", 1.0);
		return player.isOnline() && player.isValid() && !player.isDead()
				&& COMZombies.getPlugin().getConfig().getBoolean("config.barrierProximity.enabled", true)
				&& game != null && game == barrier.getGame() && game.getStatus() == Game.GameStatus.INGAME
				&& !game.isPlayerSpectating(player) && game.barrierManager.getBarriers().contains(barrier)
				&& barrierDistanceSquared(barrier, player) <= radius * radius;
	}

	private void updateRepairs()
	{
		long now = System.nanoTime();
		Iterator<Map.Entry<Player, RepairSession>> iterator = repairs.entrySet().iterator();
		while(iterator.hasNext())
		{
			Map.Entry<Player, RepairSession> entry = iterator.next();
			Player player = entry.getKey();
			RepairSession session = entry.getValue();
			if(!canKeepRepairing(player, session.barrier()) || session.barrier().getStage() <= -1
					|| (session.hold() && now - session.lastHeldNanos() > HOLD_RELEASE_NANOS))
			{
				iterator.remove();
				continue;
			}
			if(now - session.nextRepairNanos() >= 0)
			{
				if(session.barrier().repair(player))
					iterator.remove();
				else
					entry.setValue(session.next(now + 1_000_000_000L));
			}
		}
	}

	private String barrierTooltip(Barrier barrier, boolean repairing, boolean hold)
	{
		return repairTooltip(barrier.getStage() <= -1, repairing, hold);
	}

	/** The barrier repair prompt (config.barrierProximity.tooltip.*): fully repaired, repairing or not, hold to repair or not. */
	public String repairTooltip(boolean repaired, boolean repairing, boolean hold)
	{
		String path = "config.barrierProximity.tooltip.";
		String state = repaired ? "repaired" : (repairing ? "repairing" : "repair") + (hold ? "-hold" : "");
		String fallback = repaired ? "&aBarrier fully repaired" : hold ? (repairing
				? "&aRepairing one stage per second &7- Keep holding {key}"
				: "&aHold {key} to repair &7- 1 stage per second") : (repairing
				? "&aRepairing one stage per second &7- Press {key} to stop"
				: "&aPress {key} to start repairing &7- 1 stage per second");
		String key = getKeyLabel();
		String tooltip = COMZombies.getPlugin().getConfig().getString(path + state, fallback);
		if(tooltip == null)
			tooltip = fallback;
		return Colors.translateAlternateColorCodes('&', tooltip.replace("{key}", key));
	}

	/**
	 * Attempts to buy the given door for the player, mirroring the door sign's behaviour.
	 *
	 * @return true if the door was opened
	 */
	public boolean buyDoor(Door door, Player player)
	{
		if(door.isOpened())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "This door is already open!");
			return false;
		}
		if(door.opensWhenLinked())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "This door opens once every teleporter is linked to the mainframe!");
			return false;
		}
		if(door.requiresPower() && !gameIsPowered(player))
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "This door requires power to open!");
			return false;
		}
		int points = PointManager.INSTANCE.getPlayerPoints(player).getPoints();
		if(!door.canOpen(points))
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "You don't have enough points!");
			com.theprogrammingturkey.comz.util.MzSounds.cantBuy(player);
			return false;
		}

		door.openDoor();
		door.playerDoorOpenSound();
		PointManager.INSTANCE.takePoints(player, door.getCost());
		PointManager.INSTANCE.notifyPlayer(player);
		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Door opened!");
		com.theprogrammingturkey.comz.util.MzSounds.purchase(player, com.theprogrammingturkey.comz.util.MzSounds.DOOR_PURCHASE_VOLUME);

		// Door is open now — clear the tooltip
		nearDoors.remove(player);
		clearActionbar(player);
		return true;
	}

	private void clearActionbar(Player player)
	{
		String last = lastActionbar.remove(player);
		if(last != null && !last.isEmpty())
			sendActionbar(player, "");
	}

	private void sendActionbar(Player player, String message)
	{
		if(player.isValid())
		{
			// Translate the legacy ChatColor string to an Adventure component; the String
			// overload of sendActionBar is deprecated on Paper in favour of the Component one.
			net.kyori.adventure.text.Component text = LegacyComponentSerializer.legacySection().deserialize(message);
			// A smaller font from the server resource pack, for players who have it (anyone else would see empty boxes)
			String font = COMZombies.getPlugin().getConfig().getString("config.interaction.promptFont", "mz:small");
			if(!font.isBlank() && com.theprogrammingturkey.comz.listeners.ResourcePackListener.hasPack(player))
			{
				try
				{
					text = text.font(net.kyori.adventure.key.Key.key(font.trim()));
				} catch(RuntimeException ignored)
				{
					// not a valid font name: keep the normal font
				}
			}
			String position = COMZombies.getPlugin().getConfig().getString("config.interaction.promptPosition", "subtitle");
			if(position.equalsIgnoreCase("actionbar"))
			{
				player.sendActionBar(text);
				return;
			}
			// The action bar sits right on top of the sprint stamina bar of the tactical movement mod and the server can't move
			// it, so the prompt is shown as a subtitle instead, which is drawn higher up the screen. No fade in, and it is
			// resent every few ticks while the player is at the target, so it only lingers a moment after leaving.
			// The round title, if one is up, stays above the prompt (com.theprogrammingturkey.comz.util.TitleHold).
			com.theprogrammingturkey.comz.util.TitleHold.prompt(player, text, 600, 150);
		}
	}
}
