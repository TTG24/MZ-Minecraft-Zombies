package com.theprogrammingturkey.comz.game.bus;

import com.google.gson.JsonObject;
import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Game;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.logging.Level;

/**
 * A game's bus: the arena's route (saved with it, so a match's copy of the arena has it too), and in a match the bus
 * driving it, from the match's start to its end.
 */
public final class BusManager
{
	private final Game game;
	private BusRoute route = new BusRoute();
	private Bus bus;

	public BusManager(Game game)
	{
		this.game = game;
	}

	public void load(JsonObject json)
	{
		route = BusRoute.load(json);
	}

	public JsonObject save()
	{
		return route.save();
	}

	public boolean hasRoute()
	{
		return !route.nodes.isEmpty();
	}

	public BusRoute getRoute()
	{
		return route;
	}

	public Bus getBus()
	{
		return bus;
	}

	/** The match has begun: the bus waits at the route's first stop (if the arena has a route with a stop). */
	public void matchStarted()
	{
		matchEnded();
		if(!route.usable())
			return;
		try
		{
			bus = Buses.spawn(game, game.getWorld(), route, false);
		}
		catch(RuntimeException e)
		{
			COMZombies.log.log(Level.SEVERE, "Could not put the bus on its route in " + game.getName(), e);
			bus = null;
		}
	}

	/** A bus was removed (it broke down): this match has none now, so nothing keeps using its gone parts. */
	void forget(Bus gone)
	{
		if(bus == gone)
			bus = null;
	}

	/** The match is over: the bus goes (its riders put down at its doors). */
	public void matchEnded()
	{
		if(bus != null)
			Buses.remove(bus);
		bus = null;
	}

	/** Whether the bus moves this mob (it hangs on at a window, or broke in): ZombieBrain leaves it alone. */
	public boolean holds(org.bukkit.entity.Mob mob)
	{
		return bus != null && bus.siege.holds(mob);
	}

	/**
	 * Where a mob hunting this player goes instead of at them: they're in the bus (or on its roof), so a window of it (or
	 * under them, to leap up). Null: at them, as anywhere else, also when they stand on its step, ladder or side outside.
	 */
	public org.bukkit.Location goalFor(org.bukkit.entity.Mob mob, Player player)
	{
		if(bus == null || !bus.siege.behindWindows(player))
			return null;
		return bus.siege.goalFor(mob, player);
	}

	/** A player in the bus (or on its roof) can't be clawed by a mob that isn't in it (through its walls). */
	public boolean shields(org.bukkit.entity.Mob mob, Player player)
	{
		return bus != null && bus.siege.behindWindows(player) && !bus.siege.isInside(mob);
	}

	/** Whether this player is on the bus (in a seat, or standing in or on it). */
	public boolean aboard(Player player)
	{
		return bus != null && bus.recentlyAboard(player);
	}

	/** What F does for this player by the bus or at one of its stops (null: nothing). */
	public Bus.Prompt prompt(Player player)
	{
		return bus == null ? null : bus.prompt(player);
	}

	/**
	 * The windows of the bus that aren't whole yet, in the order BusSiege keeps them (their index in BusShape.windows). Empty
	 * with no bus. The Carpenter's repairs go through this.
	 */
	public List<Integer> damagedWindows()
	{
		return bus == null ? List.of() : bus.siege.damagedWindows();
	}

	/**
	 * The Carpenter boards one of the bus's windows up: its missing boards rise into place relative to the bus (which
	 * moves), then snap in together. Returns how many ticks that takes; 0: the window is whole, going already, or no bus.
	 */
	public int carpenterRepair(int window)
	{
		return bus == null ? 0 : bus.siege.carpenterRepair(window);
	}

	/** The match is over: a window going up under the Carpenter's hand is whole at once, nothing left rising. */
	public void carpenterStop()
	{
		if(bus != null)
			bus.siege.carpenterStop();
	}
}
