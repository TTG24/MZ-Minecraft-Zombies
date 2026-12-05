package com.theprogrammingturkey.comz.game.actions;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.game.Room;
import com.theprogrammingturkey.comz.util.Colors;
import com.theprogrammingturkey.comz.util.CommandUtil;
import com.theprogrammingturkey.comz.util.Highlight;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws a room (/z roomadd) or changes one (/z editroom): left-click the floor at each corner of the room with the wooden
 * sword, in order around it (like //sel poly). Right-click one of the corners to take it out, or anywhere else to take the
 * last one back. Clicking a block straight above or below the last corner sets the height instead of adding a corner
 * (click the floor, then the ceiling). Two corners make a box between them.
 * <p>
 * Typed: "we" takes the WorldEdit selection (polygon or box) as a part, "part" finishes this part and starts another (one
 * room in several shapes, e.g. two floors), "parts" lists them, "edit &lt;n&gt;" opens a finished part again to change its
 * corners, "delete &lt;n&gt;" removes one, "y &lt;min&gt; &lt;max&gt;" sets the height, "expand|contract &lt;blocks&gt;
 * up|down [part|all]" grows or shrinks it, "undo", "done", "cancel". Nothing is saved before "done".
 * <p>
 * Extraction points (/z extractadd, /z editextract) are drawn the same way ({@link Kind#EXTRACTION}).
 */
public class RoomSetupAction extends BaseAction
{
	public static final Color ROOM = Color.fromRGB(60, 220, 90);
	public static final Color CORNER = Color.fromRGB(255, 140, 0);
	public static final Color EDITING = Color.fromRGB(255, 255, 255);
	/** Height of a part whose corners were all clicked on one level: the floor and the 3 blocks above it. */
	private static final int DEFAULT_HEIGHT = 3;

	/** What is being drawn: its name in messages and the command that removes one. */
	public enum Kind
	{
		ROOM("room", "Room", "roomremove"), EXTRACTION("extraction point", "Extraction point", "extractremove");

		private final String noun, title, removeCommand;

		Kind(String noun, String title, String removeCommand)
		{
			this.noun = noun;
			this.title = title;
			this.removeCommand = removeCommand;
		}
	}

	private final Kind kind;
	private final String name;
	private final boolean editing;
	private final List<Room.Part> parts = new ArrayList<>();
	private final List<int[]> corners = new ArrayList<>(); // x, z
	private Integer minY, maxY;
	private boolean heightSet;
	private boolean finished = false;

	/** Whether a room or an extraction point is being drawn. */
	public Kind getKind()
	{
		return kind;
	}

	/** The name of the room being drawn or changed. */
	public String getRoomName()
	{
		return name;
	}

	/** Draws a new room (or a new shape for the room of that name, replacing it on "done"). */
	public RoomSetupAction(Player player, Game game, String name)
	{
		this(player, game, name, null);
	}

	/** Changes an existing room: its parts are loaded, and saved again on "done". */
	public RoomSetupAction(Player player, Game game, String name, Room existing)
	{
		this(player, game, name, existing, Kind.ROOM);
	}

	/** Draws (existing null) or changes a room or an extraction point. */
	public RoomSetupAction(Player player, Game game, String name, Room existing, Kind kind)
	{
		super(player, game);
		this.kind = kind;
		this.name = name;
		this.editing = existing != null;
		if(existing != null)
			parts.addAll(existing.getParts());
		if(!player.getInventory().contains(Material.WOODEN_SWORD))
			player.getInventory().addItem(new ItemStack(Material.WOODEN_SWORD));

		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "" + Colors.STRIKETHROUGH + "-----" + Colors.RED + (editing ? "Editing " + kind.noun + " " : kind.title + " ") + name + Colors.DARK_GREEN + "" + Colors.STRIKETHROUGH + "-----");
		if(editing)
		{
			listParts();
			CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Type " + Colors.RED + "edit <n>" + Colors.GRAY + " to change a part's corners, " + Colors.RED + "delete <n>" + Colors.GRAY + " to remove it, "
					+ Colors.RED + "expand|contract <blocks> up|down [n|all]" + Colors.GRAY + " to change the height, or click corners to add a new part.");
		}
		else
			CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "With the wooden sword, " + Colors.RED + "left-click" + Colors.GRAY + " the floor at each corner of the " + kind.noun + ", in order around it. "
					+ Colors.RED + "Right-click" + Colors.GRAY + " a corner to take it out (anywhere else: the last one). Click a block right above the last corner to set the ceiling.");
		CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "Also: " + Colors.RED + "we" + Colors.GRAY + " (your //sel poly or box), " + Colors.RED + "part" + Colors.GRAY + " (another shape), "
				+ Colors.RED + "parts" + Colors.GRAY + ", " + Colors.RED + "y <min> <max>" + Colors.GRAY + ", " + Colors.RED + "expand|contract <blocks> up|down" + Colors.GRAY + ", "
				+ Colors.RED + "undo" + Colors.GRAY + ", " + Colors.RED + "done" + Colors.GRAY + ", " + Colors.RED + "cancel" + Colors.GRAY + ".");
		COMZombies.scheduleTask(1, this::outline);
	}

	@Override
	public void cancelAction()
	{
		finished = true;
		CommandUtil.sendMessageToPlayer(player, Colors.RED + (editing ? kind.title + " edit canceled, " + name + " unchanged." : kind.title + " setup canceled."));
	}

	@Override
	public void onPlayerInteractEvent(PlayerInteractEvent event)
	{
		Block clicked = event.getClickedBlock();
		if(clicked == null || finished || event.getHand() != EquipmentSlot.HAND)
			return;
		if(event.getAction() == Action.LEFT_CLICK_BLOCK)
		{
			if(!clicked.getWorld().equals(game.getWorld()))
			{
				CommandUtil.sendMessageToPlayer(player, Colors.RED + "That block is not in the arena's world!");
				event.setCancelled(true);
				return;
			}
			int x = clicked.getX(), y = clicked.getY(), z = clicked.getZ();
			int[] last = corners.isEmpty() ? null : corners.get(corners.size() - 1);
			if(last != null && last[0] == x && last[1] == z && !heightSet)
			{
				// Straight above or below the last corner: the height, not a new corner
				minY = Math.min(minY, y);
				maxY = Math.max(maxY, y);
				CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Height now " + minY + " to " + maxY + ".");
			}
			else if(last != null && last[0] == x && last[1] == z)
				CommandUtil.sendMessageToPlayer(player, Colors.YELLOW + "That is the last corner again (the height is set, " + minY + " to " + maxY + "; change it with y, expand or contract).");
			else
			{
				corners.add(new int[]{x, z});
				if(!heightSet)
				{
					minY = minY == null ? y : Math.min(minY, y);
					maxY = maxY == null ? y : Math.max(maxY, y);
				}
				CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Corner " + corners.size() + " set (" + x + ", " + y + ", " + z + ")" + Colors.GRAY + describe());
			}
		}
		else if(event.getAction() == Action.RIGHT_CLICK_BLOCK)
		{
			// On one of the corners (anywhere in its column): that corner. Elsewhere: the last one.
			int at = -1;
			for(int i = corners.size() - 1; i >= 0 && at < 0; i--)
				if(corners.get(i)[0] == clicked.getX() && corners.get(i)[1] == clicked.getZ())
					at = i;
			if(at >= 0 && at != corners.size() - 1)
			{
				corners.remove(at);
				CommandUtil.sendMessageToPlayer(player, Colors.YELLOW + "Corner " + (at + 1) + " taken out, " + corners.size() + " left.");
			}
			else
				undoCorner();
		}
		else
			return;
		event.setCancelled(true);
	}

	private void undoCorner()
	{
		if(corners.isEmpty())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "No corner to take back." + (parts.isEmpty() ? "" : " Type edit <n> to change a finished part, or undo to take back the last one."));
			return;
		}
		corners.remove(corners.size() - 1);
		if(corners.isEmpty() && !heightSet)
		{
			minY = null;
			maxY = null;
		}
		CommandUtil.sendMessageToPlayer(player, Colors.YELLOW + "Corner taken back, " + corners.size() + " left.");
	}

	private String describe()
	{
		if(corners.size() == 1)
			return " - set at least one more corner (two make a box).";
		return " - " + corners.size() + " corners, height " + minY + " to " + effectiveMaxY() + ".";
	}

	private int effectiveMaxY()
	{
		return !heightSet && maxY.equals(minY) ? minY + DEFAULT_HEIGHT : maxY;
	}

	@Override
	public void onChatMessage(String message)
	{
		if(finished)
			return;
		String[] words = message.trim().toLowerCase().split("\\s+");
		switch(words[0])
		{
			case "we", "worldedit" ->
			{
				if(!corners.isEmpty())
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "Finish the clicked corners first (part), or take them back (right-click).");
					return;
				}
				fromWorldEdit();
			}
			case "part" ->
			{
				if(finishPart())
					CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Part " + parts.size() + " saved. Click the corners of the next one, or type done.");
			}
			case "parts", "list" -> listParts();
			case "edit" -> editPart(words);
			case "delete", "remove" ->
			{
				int n = partNumber(words, 1);
				if(n < 0)
					return;
				parts.remove(n);
				CommandUtil.sendMessageToPlayer(player, Colors.YELLOW + "Part " + (n + 1) + " removed (the parts after it moved up one). " + parts.size() + " left.");
			}
			case "y", "height" ->
			{
				try
				{
					int a = Integer.parseInt(words[1]), b = Integer.parseInt(words[2]);
					minY = Math.min(a, b);
					maxY = Math.max(a, b);
					heightSet = true;
					CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Height set to " + minY + " to " + maxY + " (blocks, both included)"
							+ (corners.isEmpty() ? ", for the next part you click." : "."));
				}
				catch(RuntimeException e)
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "Usage: y <min> <max>, e.g. y 64 68");
				}
			}
			case "expand", "contract" -> resize(words);
			case "undo" ->
			{
				if(!corners.isEmpty())
					undoCorner();
				else if(!parts.isEmpty())
				{
					parts.remove(parts.size() - 1);
					CommandUtil.sendMessageToPlayer(player, Colors.YELLOW + "Last part taken back, " + parts.size() + " left.");
				}
				else
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "Nothing to take back.");
			}
			case "done" ->
			{
				if(!corners.isEmpty() && !finishPart())
					return;
				if(parts.isEmpty())
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + (editing ? "No parts left. Add one, or remove the " + kind.noun + " with /z " + kind.removeCommand + " " + name + "." : "Set the " + kind.noun + "'s corners first (or type we)."));
					return;
				}
				Room room = new Room(name, parts);
				if(kind == Kind.EXTRACTION)
				{
					boolean was = game.extractionManager.getPoint(name) != null;
					game.extractionManager.setPoint(room);
					GameManager.INSTANCE.saveAllGames();
					finished = true;
					CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Extraction point " + name + (was ? " updated" : " saved") + " (" + parts.size() + " part"
							+ (parts.size() == 1 ? "" : "s") + "). " + Colors.GRAY + "It lights up in extraction rounds. See /z extracts.");
					COMZombies.scheduleTask(1, () -> COMZombies.getPlugin().activeActions.remove(player));
					return;
				}
				boolean replaced = game.roomManager.getRoom(name) != null;
				game.roomManager.setRoom(room);
				GameManager.INSTANCE.saveAllGames();
				finished = true;
				int spawns = game.roomManager.spawnsOf(room).size();
				CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Room " + name + (replaced ? " updated" : " saved") + " (" + parts.size() + " part" + (parts.size() == 1 ? "" : "s") + "). "
						+ (spawns == 0 ? Colors.YELLOW + "No zombie spawns found for it: link spawns to its barriers, or pick them with /z roomspawns " + name + "."
						: Colors.GRAY + spawns + " zombie spawn(s) found for it. See /z rooms."));
				COMZombies.scheduleTask(1, () -> COMZombies.getPlugin().activeActions.remove(player));
			}
			default -> CommandUtil.sendMessageToPlayer(player, Colors.RED + "Click the corners, or type we, part, parts, edit <n>, delete <n>, y <min> <max>, expand|contract <blocks> up|down, undo, done or cancel.");
		}
	}

	private void listParts()
	{
		if(parts.isEmpty())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "No finished parts yet" + (corners.isEmpty() ? "." : " (" + corners.size() + " corner(s) clicked for the one you are drawing)."));
			return;
		}
		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "" + parts.size() + " part(s):");
		for(int i = 0; i < parts.size(); i++)
		{
			Room.Part p = parts.get(i);
			player.sendMessage(Colors.GRAY + " " + (i + 1) + ". " + p.corners() + " corners, height " + p.minY + " to " + p.maxY
					+ ", x " + p.minX + ".." + p.maxX + ", z " + p.minZ + ".." + p.maxZ);
		}
		if(!corners.isEmpty())
			player.sendMessage(Colors.GRAY + " (and the one you are drawing: " + corners.size() + " corner(s), type part to finish it)");
	}

	/** The 0-based part from words[index] (1-based as typed), or the only part when there is one; -1 after saying why. */
	private int partNumber(String[] words, int index)
	{
		if(parts.isEmpty())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "There are no finished parts.");
			return -1;
		}
		if(words.length <= index)
		{
			if(parts.size() == 1)
				return 0;
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Which part? 1 to " + parts.size() + " (see parts).");
			return -1;
		}
		try
		{
			int n = Integer.parseInt(words[index]);
			if(n >= 1 && n <= parts.size())
				return n - 1;
		}
		catch(NumberFormatException ignored)
		{
		}
		CommandUtil.sendMessageToPlayer(player, Colors.RED + "No part " + words[index] + ": 1 to " + parts.size() + " (see parts).");
		return -1;
	}

	/** Opens a finished part again: its corners become the ones being clicked, its height is kept. */
	private void editPart(String[] words)
	{
		if(!corners.isEmpty())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Finish the part you are drawing first (part), or take its corners back.");
			return;
		}
		int n = partNumber(words, 1);
		if(n < 0)
			return;
		Room.Part p = parts.remove(n);
		for(int i = 0; i < p.corners(); i++)
			corners.add(new int[]{p.x(i), p.z(i)});
		minY = p.minY;
		maxY = p.maxY;
		heightSet = true;
		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Editing part " + (n + 1) + " (white): " + corners.size() + " corners, height " + minY + " to " + maxY + ". "
				+ Colors.GRAY + "Right-click a corner to take it out, left-click to add corners after the last one, then type part (or done). "
				+ "It goes to the end of the list.");
	}

	/** expand|contract &lt;blocks&gt; up|down [part|all]: the part being drawn, else the given (or only) part, or all. */
	private void resize(String[] words)
	{
		boolean expand = words[0].equals("expand");
		int amount;
		boolean up;
		try
		{
			amount = Integer.parseInt(words[1]);
			if(amount < 1 || !(words[2].equals("up") || words[2].equals("down")))
				throw new IllegalArgumentException();
			up = words[2].equals("up");
		}
		catch(RuntimeException e)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Usage: " + words[0] + " <blocks> up|down [part|all], e.g. " + words[0] + " 2 up");
			return;
		}
		// Up moves the top, down moves the bottom; expanding moves them outward, contracting inward
		int dTop = up ? (expand ? amount : -amount) : 0;
		int dBottom = up ? 0 : (expand ? -amount : amount);

		if(!corners.isEmpty())
		{
			if(words.length > 3)
			{
				CommandUtil.sendMessageToPlayer(player, Colors.RED + "Finish the part you are drawing first (part); this changes that one.");
				return;
			}
			int top = effectiveMaxY() + dTop, bottom = minY + dBottom;
			if(bottom > top)
			{
				CommandUtil.sendMessageToPlayer(player, Colors.RED + "That would leave no height (it is " + minY + " to " + effectiveMaxY() + ").");
				return;
			}
			minY = bottom;
			maxY = top;
			heightSet = true;
			CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Height of the part you are drawing: " + minY + " to " + maxY + ".");
			return;
		}

		List<Integer> targets = new ArrayList<>();
		if(words.length > 3 && words[3].equals("all"))
			for(int i = 0; i < parts.size(); i++)
				targets.add(i);
		else
		{
			int n = partNumber(words, 3);
			if(n < 0)
				return;
			targets.add(n);
		}
		for(int i : targets)
		{
			Room.Part p = parts.get(i);
			if(p.minY + dBottom > p.maxY + dTop)
			{
				CommandUtil.sendMessageToPlayer(player, Colors.RED + "Part " + (i + 1) + " is only " + (p.maxY - p.minY + 1) + " high: that would leave no height. Nothing changed.");
				return;
			}
		}
		for(int i : targets)
		{
			Room.Part p = parts.get(i);
			parts.set(i, withHeight(p, p.minY + dBottom, p.maxY + dTop));
		}
		StringBuilder msg = new StringBuilder(Colors.DARK_GREEN + "Height now:");
		for(int i : targets)
			msg.append(" part ").append(i + 1).append(" ").append(parts.get(i).minY).append(" to ").append(parts.get(i).maxY).append(";");
		CommandUtil.sendMessageToPlayer(player, msg.substring(0, msg.length() - 1) + ".");
	}

	private static Room.Part withHeight(Room.Part p, int bottom, int top)
	{
		int[] xs = new int[p.corners()], zs = new int[p.corners()];
		for(int i = 0; i < p.corners(); i++)
		{
			xs[i] = p.x(i);
			zs[i] = p.z(i);
		}
		return new Room.Part(xs, zs, bottom, top);
	}

	/** Turns the clicked corners into a part. */
	private boolean finishPart()
	{
		if(corners.isEmpty())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Click the corners of this part first.");
			return false;
		}
		if(corners.size() == 1)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "One corner is not enough: click at least one more (two make a box).");
			return false;
		}
		int top = effectiveMaxY();
		Room.Part part;
		if(corners.size() == 2)
			part = Room.Part.box(corners.get(0)[0], minY, corners.get(0)[1], corners.get(1)[0], top, corners.get(1)[1]);
		else
		{
			int[] xs = new int[corners.size()], zs = new int[corners.size()];
			for(int i = 0; i < corners.size(); i++)
			{
				xs[i] = corners.get(i)[0];
				zs[i] = corners.get(i)[1];
			}
			part = new Room.Part(xs, zs, minY, top);
		}
		if(!heightSet && maxY.equals(minY))
			CommandUtil.sendMessageToPlayer(player, Colors.GRAY + "All corners were on one level, so the part goes from " + minY + " to " + top + ". Change it with expand|contract <blocks> up|down.");
		parts.add(part);
		corners.clear();
		minY = null;
		maxY = null;
		heightSet = false;
		return true;
	}

	private void fromWorldEdit()
	{
		try
		{
			com.sk89q.worldedit.entity.Player wePlayer = com.sk89q.worldedit.bukkit.BukkitAdapter.adapt(player);
			com.sk89q.worldedit.LocalSession session = com.sk89q.worldedit.WorldEdit.getInstance().getSessionManager().get(wePlayer);
			com.sk89q.worldedit.regions.Region region = session.getSelection(wePlayer.getWorld());
			Room.Part part;
			String kind;
			if(region instanceof com.sk89q.worldedit.regions.Polygonal2DRegion poly)
			{
				List<com.sk89q.worldedit.math.BlockVector2> points = poly.getPoints();
				if(points.size() < 3)
				{
					CommandUtil.sendMessageToPlayer(player, Colors.RED + "Your polygon selection has fewer than 3 points.");
					return;
				}
				int[] xs = new int[points.size()], zs = new int[points.size()];
				for(int i = 0; i < points.size(); i++)
				{
					xs[i] = points.get(i).x();
					zs[i] = points.get(i).z();
				}
				part = new Room.Part(xs, zs, poly.getMinimumY(), poly.getMaximumY());
				kind = "polygon with " + points.size() + " corners";
			}
			else
			{
				com.sk89q.worldedit.math.BlockVector3 min = region.getMinimumPoint();
				com.sk89q.worldedit.math.BlockVector3 max = region.getMaximumPoint();
				part = Room.Part.box(min.x(), min.y(), min.z(), max.x(), max.y(), max.z());
				kind = region instanceof com.sk89q.worldedit.regions.CuboidRegion ? "box"
						: "box around your " + region.getClass().getSimpleName().replace("Region", "").toLowerCase() + " selection (only boxes and //sel poly keep their shape)";
			}
			parts.add(part);
			CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Part " + parts.size() + " from your WorldEdit selection: " + kind + ", height " + part.minY + " to " + part.maxY
					+ "." + Colors.GRAY + " Type done, or select another and type we again.");
		}
		catch(Exception | LinkageError e)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "No WorldEdit selection found. Make one with //sel poly (or //wand for a box) first.");
		}
	}

	private void outline()
	{
		if(finished || !player.isOnline() || COMZombies.getPlugin().activeActions.get(player) != this)
			return;
		World world = game.getWorld();
		for(Room.Part p : parts)
			drawPart(player, world, p, ROOM);
		if(!corners.isEmpty())
		{
			int floor = minY;
			int top = corners.size() >= 2 || heightSet ? effectiveMaxY() : maxY;
			for(int i = 0; i < corners.size(); i++)
			{
				int[] c = corners.get(i);
				Highlight.box(player, new Location(world, c[0], floor, c[1]), CORNER, 1);
				if(i > 0)
				{
					int[] prev = corners.get(i - 1);
					Highlight.line(player, centre(world, prev[0], floor, prev[1]), centre(world, c[0], floor, c[1]), EDITING);
					if(heightSet)
						Highlight.line(player, centre(world, prev[0], top + 1, prev[1]), centre(world, c[0], top + 1, c[1]), EDITING);
				}
			}
			// The edge back to the first corner, as the part will close
			if(corners.size() >= 3)
			{
				int[] first = corners.get(0), last = corners.get(corners.size() - 1);
				Highlight.line(player, centre(world, last[0], floor, last[1]), centre(world, first[0], floor, first[1]), EDITING);
				if(heightSet)
					Highlight.line(player, centre(world, last[0], top + 1, last[1]), centre(world, first[0], top + 1, first[1]), EDITING);
			}
			if(top > floor)
			{
				int[] last = corners.get(corners.size() - 1);
				Highlight.line(player, centre(world, last[0], floor, last[1]), centre(world, last[0], top + 1, last[1]), EDITING);
			}
		}
		COMZombies.scheduleTask(com.theprogrammingturkey.comz.util.Highlight.REDRAW_TICKS, this::outline);
	}

	private static Location centre(World world, int x, double y, int z)
	{
		return new Location(world, x + 0.5, y, z + 0.5);
	}

	/** Outlines a part: its corners (orange), its outline at the floor and at the ceiling, and a post at each corner. */
	public static void drawPart(Player player, World world, Room.Part p, Color color)
	{
		Highlight.outline(player, world, p, color, CORNER);
	}
}
