package com.theprogrammingturkey.comz.game.actions;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.game.ZombiePathing;
import com.theprogrammingturkey.comz.game.features.Barrier;
import com.theprogrammingturkey.comz.util.CommandUtil;
import com.theprogrammingturkey.comz.util.Highlight;
import com.theprogrammingturkey.comz.util.Colors;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * /zombies addbarrier: click blocks with the wooden sword to select a barrier, type "done" to save it. When the reward comes
 * from the config (barrierRewardFromConfig), the setup keeps going after each barrier so a whole arena can be done in one
 * go: "done" saves the barrier and starts the next one, "finish" (or "done" with nothing selected) ends it, "cancel" drops
 * only the barrier being selected. Otherwise the reward is asked for after each barrier and the setup ends with it.
 * The barrier being selected is outlined yellow, the ones saved in this session green.
 * Each barrier gets its zombie side (the side zombies come from) worked out from the map as it is saved, shown as purple
 * tiles. When the map can't tell, "side" (standing on the zombie side) sets it for the barrier saved last.
 */
public class BarrierSetupAction extends BaseAction
{
	private Barrier barrier;
	private final List<Barrier> saved = new ArrayList<>();
	private final boolean batch;
	/** Toggled by typing "tall": each click also takes the block above. */
	private boolean tall = false;

	/** 0 = selecting blocks, 2 = waiting for the reward to be typed, 3 = finished, 4 = ending, waiting for the last barrier's side */
	private int state = 0;

	public BarrierSetupAction(Player player, Game game, Barrier barrier)
	{
		super(player, game);
		this.barrier = barrier;
		this.batch = Barrier.rewardFromConfig();

		COMZombies.scheduleTask(1, this::outline);
		if(!player.getInventory().contains(Material.WOODEN_SWORD))
			player.getInventory().addItem(new ItemStack(Material.WOODEN_SWORD));

		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "" + Colors.STRIKETHROUGH + "------" + Colors.RED + "Barrier Setup" + Colors.DARK_GREEN + "" + Colors.STRIKETHROUGH + "-----");
		CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Click blocks with the wooden sword to select a barrier (click again to unselect). Zombies go to the nearest barrier they can reach, so no spawn points are needed.");
		if(batch)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Type " + Colors.RED + "done" + Colors.GRAY + " to save it and start the next one, "
					+ Colors.RED + "finish" + Colors.GRAY + " when every barrier is done. Each pays " + Barrier.configReward() + " points per repair stage (from the config).");
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "cancel" + Colors.GRAY + " drops only the barrier being selected; the saved ones stay.");
		}
		else
		{
			CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Type done, then type the points given for each repair stage of the barrier.");
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Type cancel to cancel this operation.");
		}
		CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Type " + Colors.RED + "tall" + Colors.GRAY + " to toggle selecting the block above each clicked block too.");
		CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "The side zombies come from is worked out from the map when a barrier is saved (purple tiles). If it's wrong or can't be told, stand on the zombie side and type "
				+ Colors.RED + "side" + Colors.GRAY + " to set it for the barrier saved last.");
	}

	@Override
	public void cancelAction()
	{
		state = 3;
		game.resetSpawnLocationBlocks();
		for(Barrier b : game.barrierManager.getBarriers())
			b.repairFull();
		if(!saved.isEmpty())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Barrier setup ended. " + Colors.GRAY + saved.size() + " barrier(s) saved this session are kept" + (batch ? "; the one being selected was dropped." : "."));
			warnNoSide();
		}
		else
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Barrier setup operation has been canceled!");
	}

	@Override
	public void onPlayerInteractEvent(PlayerInteractEvent event)
	{
		Block clickedBlock = event.getClickedBlock();
		if(clickedBlock == null || state != 0 || event.getHand() != EquipmentSlot.HAND)
			return;
		if(!event.getAction().equals(Action.LEFT_CLICK_BLOCK) && !event.getAction().equals(Action.RIGHT_CLICK_BLOCK))
			return;
		event.setCancelled(true);

		Block above = clickedBlock.getRelative(0, 1, 0);
		if(barrier.hasBarrierLoc(clickedBlock))
		{
			barrier.removeBarrierBlock(clickedBlock);
			if(tall && barrier.hasBarrierLoc(above))
				barrier.removeBarrierBlock(above);
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Block removed! (" + barrier.getBlocks().size() + " selected)");
			return;
		}
		Barrier other = game.barrierManager.getBarrier(clickedBlock.getLocation());
		if(other != null)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "That block already belongs to barrier " + other.getID() + "! Use /z eb " + other.getID() + " to change it.");
			return;
		}
		barrier.addBarrierBlock(clickedBlock.getLocation());
		if(tall && canAddAbove(above))
			barrier.addBarrierBlock(above.getLocation());
		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Block added! (" + barrier.getBlocks().size() + " selected)");
	}

	/** In tall mode the block above a clicked one (air too) is taken as well, unless it is already selected or in another barrier. */
	private boolean canAddAbove(Block above)
	{
		return !barrier.hasBarrierLoc(above) && game.barrierManager.getBarrier(above.getLocation()) == null;
	}

	@Override
	public void onChatMessage(String message)
	{
		if(state == 3)
			return;
		String msg = message.trim();

		if((state == 0 || state == 4) && msg.equalsIgnoreCase("side"))
		{
			setSideByStanding();
			return;
		}

		if(state == 4)
		{
			if(msg.equalsIgnoreCase("finish") || msg.equalsIgnoreCase("done") || msg.equalsIgnoreCase("skip"))
				end(true);
			else
				CommandUtil.sendMessageToPlayer(player, Colors.RED + "Stand on the side zombies come from and type side, or type finish to leave it without one.");
			return;
		}

		if(state == 0 && msg.equalsIgnoreCase("tall"))
		{
			tall = !tall;
			CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Tall mode " + (tall ? Colors.DARK_GREEN + "ON" + Colors.GRAY + ": clicking a block also selects/unselects the block above it."
					: Colors.RED + "OFF" + Colors.GRAY + ": clicks select one block."));
			return;
		}

		if(state == 0 && batch && (msg.equalsIgnoreCase("finish") || (msg.equalsIgnoreCase("done") && barrier.getBlocks().isEmpty() && !saved.isEmpty())))
		{
			if(!barrier.getBlocks().isEmpty())
				save(Barrier.configReward());
			end(false);
			return;
		}

		if(state == 0 && msg.equalsIgnoreCase("done"))
		{
			int air = barrier.syncWithWorld();
			if(air > 0)
				CommandUtil.sendMessageToPlayer(player, Colors.GRAY + air + " selected spot(s) are air and will stay open (placed temp blocks removed).");
			if(barrier.getBlocks().isEmpty())
			{
				CommandUtil.sendMessageToPlayer(player, Colors.RED + "Select at least one barrier block first!");
				return;
			}
			if(batch)
			{
				if(save(Barrier.configReward()))
					next();
				return;
			}
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Barrier block for barrier set!");
			CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Now type in the points a player will receive per repair stage of the barrier.");
			state = 2;
		}
		else if(state == 2)
		{
			if(!msg.matches("[0-9]{1,5}"))
			{
				CommandUtil.sendMessageToPlayer(player, Colors.RED + msg + " is not a number!");
				return;
			}
			if(save(Integer.parseInt(msg)))
				end(false);
		}
		else if(state == 0)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + (batch ? "Type done, finish, tall, side or cancel." : "Type done, tall, side or cancel."));
		}
	}

	/** The barrier saved last, or null. */
	private Barrier lastSaved()
	{
		return saved.isEmpty() ? null : saved.get(saved.size() - 1);
	}

	/** "side": the barrier saved last gets the side the player stands on as its zombie side. */
	private void setSideByStanding()
	{
		Barrier last = lastSaved();
		if(last == null)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Save a barrier first (done); its side is then worked out from the map, and side changes it.");
			return;
		}
		BlockFace face = last.faceTowards(player.getLocation());
		if(face == null)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Stand in front of barrier " + last.getID() + " on the side zombies come from (not level with it), then type side.");
			return;
		}
		last.setZombieSide(face);
		GameManager.INSTANCE.saveAllGames();
		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Zombie side of barrier " + last.getID() + " set to " + Colors.YELLOW + face.name().toLowerCase() + Colors.DARK_GREEN + ".");
		if(state == 4)
			end(true);
	}

	/**
	 * Works out the new barrier's zombie side from the map (BarrierManager.detectSides: the side players can't walk to is
	 * the zombies'), and saves it.
	 */
	private void autoSide(Barrier b)
	{
		try
		{
			game.barrierManager.detectSides(false, b);
		}
		catch(RuntimeException e)
		{
			COMZombies.log.log(java.util.logging.Level.WARNING, "Could not work out the zombie side of barrier " + b.getID(), e);
		}
		if(b.getZombieSide() != null)
		{
			GameManager.INSTANCE.saveAllGames();
			CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Zombie side: " + Colors.YELLOW + b.getZombieSide().name().toLowerCase() + Colors.GRAY
					+ " (purple tiles, worked out from the map). Wrong? Stand on the zombie side and type " + Colors.RED + "side" + Colors.GRAY + ".");
		}
		else
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Couldn't tell from the map which side zombies come from" + Colors.GRAY
					+ " (players can walk to both sides, or neither, or the arena has no player spawn). Stand on the zombie side of it and type "
					+ Colors.RED + "side" + Colors.GRAY + ".");
	}

	/** Lists the barriers saved this session that still have no zombie side (zombies don't use those). */
	private void warnNoSide()
	{
		List<String> none = new ArrayList<>();
		for(Barrier b : saved)
			if(b.getZombieSide() == null)
				none.add(b.getID());
		if(!none.isEmpty())
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "No zombie side yet: barrier(s) " + String.join(", ", none) + Colors.GRAY
					+ ". Zombies won't use them until it is set: /z eb <id>, stand on the zombie side, type side.");
	}

	private boolean save(int reward)
	{
		barrier.syncWithWorld();
		barrier.setReward(reward);
		if(!game.barrierManager.addBarrier(barrier))
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Could not save the barrier: the arena must not be in a game, and its blocks must not belong to another barrier.");
			return false;
		}
		saved.add(barrier);
		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Barrier " + barrier.getID() + " saved (" + barrier.getBlocks().size() + " block(s), " + reward + " points per stage).");
		autoSide(barrier);
		return true;
	}

	private void next()
	{
		barrier = new Barrier(game.barrierManager.getNextBarrierNumber(), game);
		CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Select the next barrier, or type " + Colors.RED + "finish" + Colors.GRAY + ".");
	}

	/**
	 * Ends the setup. When the barrier saved last has no zombie side, it first waits for "side" (or "finish" again), unless
	 * {@code anyway}.
	 */
	private void end(boolean anyway)
	{
		Barrier last = lastSaved();
		if(!anyway && last != null && last.getZombieSide() == null)
		{
			state = 4;
			CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Barrier " + last.getID() + " has no zombie side yet: stand on the side zombies come from and type "
					+ Colors.RED + "side" + Colors.GRAY + ", or type " + Colors.RED + "finish" + Colors.GRAY + " to leave it without one.");
			return;
		}
		state = 3;
		CommandUtil.sendMessageToPlayer(player, Colors.RED + "Barrier setup complete!" + (batch ? Colors.GRAY + " " + saved.size() + " barrier(s) added." : ""));
		warnNoSide();
		COMZombies.scheduleTask(1, () -> COMZombies.getPlugin().activeActions.remove(player));
	}

	private void outline()
	{
		if(state == 3 || !player.isOnline() || COMZombies.getPlugin().activeActions.get(player) != this)
			return;
		for(Barrier b : saved)
		{
			Highlight.blocks(player, b.getBlocks(), Highlight.INTACT);
			// Its zombie side: where zombies wait and break it from
			if(b.getZombieSide() != null)
				for(int[] c : b.cellsBeside(b.getZombieSide()))
				{
					double floor = ZombiePathing.floorAt(player.getWorld(), c[0], c[1], c[2], new HashMap<>());
					if(!Double.isNaN(floor))
						Highlight.pad(player, player.getWorld(), c[0], floor, c[2], Highlight.ZOMBIE_SIDE);
				}
		}
		Highlight.blocks(player, barrier.getBlocks(), Highlight.BARRIER);
		COMZombies.scheduleTask(com.theprogrammingturkey.comz.util.Highlight.REDRAW_TICKS, this::outline);
	}
}
