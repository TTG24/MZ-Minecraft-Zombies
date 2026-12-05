package com.theprogrammingturkey.comz.game.actions;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.game.Room;
import com.theprogrammingturkey.comz.spawning.SpawnPoint;
import com.theprogrammingturkey.comz.util.Colors;
import com.theprogrammingturkey.comz.util.CommandUtil;
import com.theprogrammingturkey.comz.util.Highlight;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Picks a room's zombie spawns by hand (/z roomspawns): click a spawn to add it to the room or take it out. Starts from the
 * spawns the room has now. "done" saves the list (the room then uses only those), "auto" goes back to working them out
 * from the room's barriers, "cancel" keeps things as they were.
 */
public class RoomSpawnsAction extends BaseAction
{
	private final Room room;
	private final Set<SpawnPoint> picked;
	private boolean finished = false;

	public RoomSpawnsAction(Player player, Game game, Room room)
	{
		super(player, game);
		this.room = room;
		game.roomManager.relayout();
		picked = new LinkedHashSet<>(game.roomManager.spawnsOf(room));

		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "" + Colors.STRIKETHROUGH + "-----" + Colors.RED + "Spawns of room " + room.getName() + Colors.DARK_GREEN + "" + Colors.STRIKETHROUGH + "-----");
		CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Now " + (room.hasManualSpawns() ? "picked by hand" : "found from its barriers") + ": " + picked.size() + " spawn(s), "
				+ Colors.GREEN + "green" + Colors.GRAY + ". The other spawns are " + Colors.RED + "red" + Colors.GRAY + ". Click a spawn to add or take it out.");
		CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Type " + Colors.RED + "done" + Colors.GRAY + " to save, " + Colors.RED + "auto" + Colors.GRAY
				+ " to find them from the barriers again, " + Colors.RED + "cancel" + Colors.GRAY + " to keep things as they were.");
		COMZombies.scheduleTask(1, this::outline);
	}

	@Override
	public void cancelAction()
	{
		finished = true;
		CommandUtil.sendMessageToPlayer(player, Colors.RED + "Room spawns unchanged.");
	}

	@Override
	public void onPlayerInteractEvent(PlayerInteractEvent event)
	{
		if(finished || event.getHand() != EquipmentSlot.HAND || event.getAction() == Action.PHYSICAL)
			return;
		event.setCancelled(true);
		SpawnPoint point = aimedSpawn(event.getClickedBlock(), event.getBlockFace());
		if(point == null)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "No spawn there: look at a spawn's outline (or the floor under it) and click, or type its id.");
			return;
		}
		toggle(point);
	}

	/**
	 * The spawn the player means: the clicked block, the empty cell in front of the clicked face (a spawn is an air cell,
	 * so a click lands on the floor under it or the wall behind it), or else the spawn closest to where they look.
	 */
	private SpawnPoint aimedSpawn(Block clicked, BlockFace face)
	{
		if(clicked != null)
		{
			SpawnPoint p = spawnAt(clicked);
			if(p == null && face != null)
				p = spawnAt(clicked.getRelative(face));
			if(p != null)
				return p;
		}
		Location eye = player.getEyeLocation();
		Vector dir = eye.getDirection().normalize();
		SpawnPoint best = null;
		double bestDist = 0.9; // how far (blocks) the look line may pass from the spawn's middle
		for(SpawnPoint sp : game.spawnManager.getPoints())
		{
			Location l = sp.getLocation();
			if(l == null || l.getWorld() == null || !l.getWorld().equals(eye.getWorld()))
				continue;
			Vector to = new Vector(l.getBlockX() + 0.5, l.getBlockY() + 0.5, l.getBlockZ() + 0.5).subtract(eye.toVector());
			double along = to.dot(dir);
			if(along < 0 || along > 48)
				continue;
			double off = to.clone().subtract(dir.clone().multiply(along)).length();
			if(off < bestDist)
			{
				bestDist = off;
				best = sp;
			}
		}
		return best;
	}

	private SpawnPoint spawnAt(Block block)
	{
		for(SpawnPoint sp : game.spawnManager.getPoints())
		{
			Location l = sp.getLocation();
			if(l != null && l.getWorld() != null && l.getWorld().equals(block.getWorld())
					&& l.getBlockX() == block.getX() && l.getBlockY() == block.getY() && l.getBlockZ() == block.getZ())
				return sp;
		}
		return null;
	}

	private void toggle(SpawnPoint point)
	{
		if(picked.remove(point))
			CommandUtil.sendMessageToPlayer(player, Colors.YELLOW + "Spawn " + point.getID() + " taken out of room " + room.getName() + " (" + picked.size() + " left).");
		else
		{
			picked.add(point);
			CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Spawn " + point.getID() + " added to room " + room.getName() + " (" + picked.size() + ").");
		}
	}

	@Override
	public void onChatMessage(String message)
	{
		if(finished)
			return;
		String msg = message.trim().toLowerCase();
		if(msg.equals("done"))
		{
			List<String> ids = new ArrayList<>();
			for(SpawnPoint p : picked)
				ids.add(p.getID());
			room.setManualSpawns(ids);
			finish(Colors.DARK_GREEN + "Room " + room.getName() + " now uses " + ids.size() + " hand-picked spawn(s)."
					+ (ids.isEmpty() ? Colors.YELLOW + " With none, its players get zombies from the nearest spawns anywhere." : ""));
		}
		else if(msg.equals("auto"))
		{
			room.setManualSpawns(null);
			game.roomManager.spawnsChanged();
			finish(Colors.DARK_GREEN + "Room " + room.getName() + " finds its spawns from its barriers again (" + game.roomManager.spawnsOf(room).size() + " now).");
		}
		else if(game.spawnManager.getSpawnPoint(message.trim()) != null)
			toggle(game.spawnManager.getSpawnPoint(message.trim()));
		else
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Click spawns (or type a spawn's id), or type done, auto or cancel.");
	}

	private void finish(String message)
	{
		game.roomManager.spawnsChanged();
		GameManager.INSTANCE.saveAllGames();
		finished = true;
		CommandUtil.sendMessageToPlayer(player, message);
		COMZombies.scheduleTask(1, () -> COMZombies.getPlugin().activeActions.remove(player));
	}

	private void outline()
	{
		if(finished || !player.isOnline() || COMZombies.getPlugin().activeActions.get(player) != this)
			return;
		for(Room.Part p : room.getParts())
			RoomSetupAction.drawPart(player, game.getWorld(), p, RoomSetupAction.ROOM);
		for(SpawnPoint sp : game.spawnManager.getPoints())
			Highlight.box(player, sp.getLocation(), picked.contains(sp) ? Highlight.LINKED_SPAWN : Highlight.OTHER_SPAWN);
		COMZombies.scheduleTask(com.theprogrammingturkey.comz.util.Highlight.REDRAW_TICKS, this::outline);
	}
}
