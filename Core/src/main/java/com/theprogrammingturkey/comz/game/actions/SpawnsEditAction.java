package com.theprogrammingturkey.comz.game.actions;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.spawning.SpawnPoint;
import com.theprogrammingturkey.comz.util.CommandUtil;
import com.theprogrammingturkey.comz.util.Colors;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;

public class SpawnsEditAction extends BaseAction
{
	public SpawnsEditAction(Player player, Game game)
	{
		super(player, game);

		if(!player.getInventory().contains(Material.WOODEN_SWORD))
			player.getInventory().addItem(new ItemStack(Material.WOODEN_SWORD));

		game.showSpawnLocations();
		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "" + Colors.STRIKETHROUGH + "-------" + Colors.RED + "Zombie Spawn Point Edit" + Colors.DARK_GREEN + "" + Colors.STRIKETHROUGH + "-------");
		CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "The Ender portal frames represent zombie spawn locations");
		CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Click a block with the wooden sword to add a spawn on top of it.");
		CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Click a spawn's frame with the sword (or break it) to remove it.");
		CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Typing add still adds a spawn where you stand.");
		//CommandUtil.sendMessageToPlayer(player, Colors.RED + "Type cancel or /zombies cancel to cancel this operation.");
		CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Type done to complete this operation.");
	}

	/** Wooden sword clicks (see OnBlockInteractEvent): a spawn's frame removes that spawn, any other block gets one on top. */
	@Override
	public void onPlayerInteractEvent(PlayerInteractEvent event)
	{
		Block clicked = event.getClickedBlock();
		if(clicked == null || event.getAction() == Action.PHYSICAL)
			return;
		event.setCancelled(true);
		if(event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND)
			return; // (a click fires for both hands: the off-hand one would add a second spawn)

		SpawnPoint existing = game.spawnManager.getSpawnPoint(clicked.getLocation());
		if(existing != null)
		{
			game.spawnManager.removePoint(existing);
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Spawn point removed!");
			return;
		}

		// Clicking grass or snow means the ground it is on: the spawn takes its place instead of floating above it
		Block target = !clicked.isEmpty() && clicked.isReplaceable() && !clicked.isLiquid() ? clicked : clicked.getRelative(BlockFace.UP);
		if(game.spawnManager.getSpawnPoint(target.getLocation()) != null)
			CommandUtil.sendMessageToPlayer(player, Colors.YELLOW + "There is already a spawn on that block.");
		else if(!target.isReplaceable())
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "No room for a spawn: there is a block on top of that one.");
		else
			addSpawn(target);
	}

	private void addSpawn(Block block)
	{
		if(game.getStatus() != Game.GameStatus.DISABLED)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "You cannot add spawn points to an arena unless it is disabled!");
			return;
		}

		if(!game.arena.containsBlock(block.getLocation()))
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "The spawn point must be inside the arena!");
			return;
		}

		SpawnPoint point = new SpawnPoint(block.getLocation(), game, block.getType(), game.spawnManager.getNewSpawnPointNum());
		if(!game.spawnManager.addPoint(point))
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Failed to add that spawn point for some reason!");
			return;
		}

		GameManager.INSTANCE.saveAllGames();
		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Spawn point added to arena " + Colors.RED + game.getName() + Colors.DARK_GREEN + "!");
		block.setType(Material.END_PORTAL_FRAME);
	}

	@Override
	public void onChatMessage(String message)
	{
		if(message.equalsIgnoreCase("add"))
		{
			Block b = player.getLocation().getBlock();
			if(game.spawnManager.getSpawnPoint(b.getLocation()) != null)
				CommandUtil.sendMessageToPlayer(player, Colors.YELLOW + "There is already a spawn there.");
			else
				addSpawn(b);
		}
		else if(message.equalsIgnoreCase("done"))
		{
			COMZombies.getPlugin().activeActions.remove(player);
			game.setEnabled();
			CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "You are no longer editing zombie spawns for arena " + game.getName() + "!");
		}
	}

	public void cancelAction()
	{
		game.resetSpawnLocationBlocks();
		CommandUtil.sendMessageToPlayer(player, Colors.RED + "Spawn point removal operation canceled!");
	}

	@Override
	public void onBlockBreakevent(BlockBreakEvent interact)
	{
		for(SpawnPoint point : game.spawnManager.getPoints())
		{
			if(interact.getBlock().getLocation().equals(point.getLocation()))
			{
				game.spawnManager.removePoint(point);
				interact.setCancelled(false);
				CommandUtil.sendMessageToPlayer(player, Colors.RED + "Spawn point removed!");
				return;
			}
		}
	}
}
