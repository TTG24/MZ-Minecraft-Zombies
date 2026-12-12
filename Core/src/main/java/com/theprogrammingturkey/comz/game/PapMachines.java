package com.theprogrammingturkey.comz.game;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.signs.GameSigns;
import com.theprogrammingturkey.comz.game.signs.SignRegistry;
import com.theprogrammingturkey.comz.game.signs.SignStyles;
import com.theprogrammingturkey.comz.util.COMZPermission;
import com.theprogrammingturkey.comz.util.Colors;
import com.theprogrammingturkey.comz.util.CommandUtil;
import com.theprogrammingturkey.comz.util.Reach;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Pack-a-Punch machines made of two enchanting tables side by side, with their own model:
 * <ul>
 * <li>An arena editor places the second of two enchanting tables next to each other in an arena (blocks can only be placed
 * in an arena while it is being edited): the pair becomes a Pack-a-Punch, its front on the long side the editor stood on,
 * at config.gameSettings.packAPunchPrice points. /z pap price changes it, /z pap turn turns it round, and breaking either
 * table (or /z pap remove) takes it away.</li>
 * <li>It is kept in the game sign registry (gamesigns.json) as a pack_a_punch entry at the table with the lower
 * coordinates; data: price, machine=tables, axis (x or z: the way to the second table) and facing. So it is copied into
 * every arena copy, and bought with the interact key like a hidden sign, or by right-clicking a table.</li>
 * <li>Everyone sees the machine's model (mzguns:pap_machine, from the guns pack) over the tables. The tables, and the air
 * over them, are sent to players as invisible barriers (the world keeps the tables), so the enchanting book doesn't show
 * through the model and nobody walks into it.</li>
 * <li>A Pack-a-Punch sign right by a pair of tables (how one was set up before) is taken into the machine: it gets the
 * sign's price and faces the sign's side, and the sign's entry goes (a sign block still there stays, as a plain sign).</li>
 * </ul>
 */
public final class PapMachines implements Listener
{
	public static final String TYPE = "pack_a_punch";
	/** Ticks between updates. */
	private static final int PERIOD = 10;
	/** Players within this many blocks are sent the barriers. */
	private static final double RANGE = 96;
	private static final BlockFace[] SIDES = {BlockFace.EAST, BlockFace.WEST, BlockFace.SOUTH, BlockFace.NORTH};

	/**
	 * A machine shown in the world: its model in two parts (the head can rise and turn while it works), the turn that
	 * faces it the right way, whether it's lit (at work), and the blocks sent to players as barriers.
	 */
	static final class Shown
	{
		ItemDisplay body, head;
		String look;
		float yaw;
		boolean lit;
		final List<Location> faked = new ArrayList<>();
		final Set<UUID> sentTo = new HashSet<>();

		boolean valid()
		{
			return body != null && body.isValid() && head != null && head.isValid();
		}
	}

	private static final Map<Location, Shown> SHOWN = new HashMap<>();
	/** Machines a gun is going through, by machine. */
	private static final Map<Location, PapUse> USES = new HashMap<>();
	/** Old-style signs already looked at for a pair of tables. */
	private static final Set<Location> CHECKED = new HashSet<>();
	private static long ticks;

	public static void start(Plugin plugin)
	{
		Bukkit.getScheduler().runTaskTimer(plugin, PapMachines::tick, 40L, PERIOD);
	}

	/**
	 * Old-style Pack-a-Punch signs by a pair of tables become that machine, loading their chunks to look. Run when the
	 * arenas are loaded, before any copy of one is made: matches are played in copies, which get the machine only if the
	 * arena has it by then. (After that, a sign is looked at again whenever it turns up in a loaded chunk.)
	 */
	public static void adoptAll()
	{
		CHECKED.clear();
		for(Map.Entry<Location, SignRegistry.Entry> e : SignRegistry.INSTANCE.getAll().entrySet())
			if(TYPE.equals(e.getValue().type) && !isMachine(e.getValue()) && e.getKey().getWorld() != null)
				adopt(e.getKey(), true);
	}

	// ------------------------------------------------------------------------------------------------------------ data

	/** True for a machine's registry entry (not a sign). */
	public static boolean isMachine(SignRegistry.Entry entry)
	{
		return entry != null && TYPE.equals(entry.type) && isMachine(entry.data);
	}

	/** True for a Pack-a-Punch entry's data that is a machine's (two tables) rather than a sign's. */
	public static boolean isMachine(Map<String, String> data)
	{
		return data != null && "tables".equals(data.get("machine"));
	}

	private static boolean alongZ(Map<String, String> data)
	{
		return "z".equals(data.get("axis"));
	}

	/** The machine's second table (its entry is at the first). */
	public static Location other(Location key, Map<String, String> data)
	{
		return alongZ(data) ? key.clone().add(0, 0, 1) : key.clone().add(1, 0, 0);
	}

	/** The machine a block is one of the tables of (the location of its entry), or null. */
	public static Location machineAt(Location block)
	{
		Location b = new Location(block.getWorld(), block.getBlockX(), block.getBlockY(), block.getBlockZ());
		if(isMachine(SignRegistry.INSTANCE.get(b)))
			return b;
		Location west = b.clone().add(-1, 0, 0);
		SignRegistry.Entry e = SignRegistry.INSTANCE.get(west);
		if(isMachine(e) && !alongZ(e.data))
			return west;
		Location north = b.clone().add(0, 0, -1);
		e = SignRegistry.INSTANCE.get(north);
		if(isMachine(e) && alongZ(e.data))
			return north;
		return null;
	}

	/** Of a machine's two tables, the one nearer the player (how far the interact key reaches is measured to it). */
	public static Location nearerTable(Location key, Map<String, String> data, Player player)
	{
		Location o = other(key, data);
		return Reach.gapSquared(player, o) < Reach.gapSquared(player, key) ? o : key;
	}

	public static int defaultPrice()
	{
		return COMZombies.getPlugin().getConfig().getInt("config.gameSettings.packAPunchPrice", 5000);
	}

	/** Which long side of the pair is the front: the one `from` is on; standing in line with the pair, the way `look` faces. */
	private static String facing(Location key, boolean alongZ, Location from, Vector look)
	{
		return facing(key.getBlockX(), key.getBlockZ(), alongZ, from.getX(), from.getZ(), look == null ? 0 : look.getX(), look == null ? 0 : look.getZ());
	}

	/**
	 * The same in numbers: the pair's first table at (keyX, keyZ), the second at +1 along z (alongZ) or x; someone at
	 * (fromX, fromZ) looking along (lookX, lookZ). The front faces them: the long side they are on, or when they stand in
	 * line with the pair, the side they are looking from. north = -z, south = +z, west = -x, east = +x.
	 */
	static String facing(int keyX, int keyZ, boolean alongZ, double fromX, double fromZ, double lookX, double lookZ)
	{
		double cx = keyX + (alongZ ? 0.5 : 1.0), cz = keyZ + (alongZ ? 1.0 : 0.5);
		double side = alongZ ? fromX - cx : fromZ - cz;
		if(Math.abs(side) < 0.3)
			side = -(alongZ ? lookX : lookZ);
		if(alongZ)
			return side < 0 ? "west" : "east";
		return side < 0 ? "north" : "south";
	}

	private static void save(Location key, boolean alongZ, String facing, int price)
	{
		Map<String, String> data = new HashMap<>();
		data.put("price", String.valueOf(price));
		data.put("machine", "tables");
		data.put("axis", alongZ ? "z" : "x");
		data.put("facing", facing);
		SignRegistry.INSTANCE.register(key, TYPE, data);
	}

	public static void setPrice(Location key, int price)
	{
		SignRegistry.Entry e = SignRegistry.INSTANCE.get(key);
		if(!isMachine(e))
			return;
		Map<String, String> data = new HashMap<>(e.data);
		data.put("price", String.valueOf(price));
		SignRegistry.INSTANCE.register(key, TYPE, data);
	}

	/** Turns the machine round: its front to the other long side. Returns the new facing. */
	public static String turn(Location key)
	{
		SignRegistry.Entry e = SignRegistry.INSTANCE.get(key);
		if(!isMachine(e))
			return null;
		Map<String, String> data = new HashMap<>(e.data);
		String to = switch(data.getOrDefault("facing", "north"))
		{
			case "north" -> "south";
			case "south" -> "north";
			case "east" -> "west";
			default -> "east";
		};
		data.put("facing", to);
		SignRegistry.INSTANCE.register(key, TYPE, data);
		return to;
	}

	/** Takes the machine away (the tables stay, as plain enchanting tables). */
	public static void remove(Location key)
	{
		PapUse use = USES.get(key);
		if(use != null)
			use.end();
		SignRegistry.INSTANCE.remove(key);
		Shown s = SHOWN.remove(key);
		if(s != null)
			hide(s, key.getWorld());
	}

	/**
	 * The machine the player is looking at (within 8 blocks), or else the nearest one within 6 blocks of them; null if
	 * there is none.
	 */
	public static Location target(Player player)
	{
		Block looked = player.getTargetBlockExact(8);
		if(looked != null && looked.getType() == Material.ENCHANTING_TABLE)
		{
			Location key = machineAt(looked.getLocation());
			if(key != null)
				return key;
		}
		Location best = null;
		double bestGap = 6 * 6;
		for(Map.Entry<Location, SignRegistry.Entry> e : SignRegistry.INSTANCE.getAll().entrySet())
		{
			if(!isMachine(e.getValue()) || !player.getWorld().equals(e.getKey().getWorld()))
				continue;
			double gap = Reach.gapSquared(player, nearerTable(e.getKey(), e.getValue().data, player));
			if(gap <= bestGap)
			{
				bestGap = gap;
				best = e.getKey();
			}
		}
		return best;
	}

	// ------------------------------------------------------------------------------------------------ making, using

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onPlace(BlockPlaceEvent event)
	{
		Block placed = event.getBlockPlaced();
		if(placed.getType() != Material.ENCHANTING_TABLE)
			return;
		Player player = event.getPlayer();
		Game game = GameManager.INSTANCE.getGame(placed.getLocation());
		if(game == null || game.isInstance() || !isMachineWorld(placed.getWorld()) || !COMZPermission.EDIT_ARENA.hasPerm(player))
			return;
		for(BlockFace face : SIDES)
		{
			Block next = placed.getRelative(face);
			if(next.getType() != Material.ENCHANTING_TABLE || machineAt(next.getLocation()) != null
					|| GameManager.INSTANCE.getGame(next.getLocation()) != game)
				continue;
			boolean alongZ = face == BlockFace.SOUTH || face == BlockFace.NORTH;
			Block key = face == BlockFace.EAST || face == BlockFace.SOUTH ? placed : next;
			String facing = facing(key.getLocation(), alongZ, player.getLocation(), player.getLocation().getDirection());
			Integer signPrice = takeSigns(key, alongZ);
			int price = signPrice != null ? signPrice : defaultPrice();
			save(key.getLocation(), alongZ, facing, price);
			CommandUtil.sendMessageToPlayer(player, Colors.GREEN + "Pack-a-Punch made here, facing you" + Colors.GRAY + " ("
					+ price + " points" + (signPrice != null ? ", the price of the Pack-a-Punch sign it replaces" : "") + "). "
					+ Colors.GRAY + "/z pap price <points> changes the price, /z pap turn turns it round; break a table to remove it.");
			return;
		}
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onBreak(BlockBreakEvent event)
	{
		if(event.getBlock().getType() != Material.ENCHANTING_TABLE)
			return;
		Location key = machineAt(event.getBlock().getLocation());
		if(key == null)
			return;
		remove(key);
		CommandUtil.sendMessageToPlayer(event.getPlayer(), Colors.YELLOW + "Pack-a-Punch removed (the other table is a plain enchanting table again).");
	}

	@EventHandler(priority = EventPriority.HIGH)
	public void onInteract(PlayerInteractEvent event)
	{
		Block clicked = event.getClickedBlock();
		if(clicked == null || clicked.getType() != Material.ENCHANTING_TABLE)
			return;
		Location key = machineAt(clicked.getLocation());
		if(key == null)
			return;
		Player player = event.getPlayer();
		Game game = GameManager.INSTANCE.getGame(player);
		if(game == null)
		{
			// Not playing: no enchanting at the machine (blocks can still be placed against it)
			if(event.getAction() == Action.RIGHT_CLICK_BLOCK)
				event.setUseInteractedBlock(Event.Result.DENY);
			return;
		}
		event.setCancelled(true);
		// Right-clicking it in a match uses it, the same as its F prompt
		if(event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND || game.getStatus() != Game.GameStatus.INGAME
				|| GameManager.INSTANCE.getGame(key) != game)
			return;
		SignRegistry.Entry entry = SignRegistry.INSTANCE.get(key);
		if(entry != null)
			GameSigns.PACK_A_PUNCH.onInteract(game, player, key, entry.data);
	}

	// --------------------------------------------------------------------------------------------- old-style signs

	/**
	 * The pair of enchanting tables (neither part of a machine) within a block of `around`: {first, second}, or null.
	 * load: chunks not loaded are loaded to look; otherwise blocks in them count as not there.
	 */
	private static Block[] pairNear(Block around, boolean load)
	{
		World w = around.getWorld();
		for(int dy = -1; dy <= 1; dy++)
			for(int dx = -1; dx <= 1; dx++)
				for(int dz = -1; dz <= 1; dz++)
				{
					Block b = around.getRelative(dx, dy, dz);
					if(!load && !loaded(w, b.getX(), b.getZ()) || b.getType() != Material.ENCHANTING_TABLE || machineAt(b.getLocation()) != null)
						continue;
					for(BlockFace face : SIDES)
					{
						Block n = b.getRelative(face);
						if(!load && !loaded(w, n.getX(), n.getZ()) || n.getType() != Material.ENCHANTING_TABLE || machineAt(n.getLocation()) != null)
							continue;
						boolean first = face == BlockFace.EAST || face == BlockFace.SOUTH;
						return first ? new Block[] {b, n} : new Block[] {n, b};
					}
				}
		return null;
	}

	/**
	 * The Pack-a-Punch signs within a block of a pair of tables stop being signs (the machine takes over): their entries go,
	 * and a hidden one's kept block is forgotten. Returns the first one's price, or null if there were none.
	 */
	private static Integer takeSigns(Block key, boolean alongZ)
	{
		Block second = key.getRelative(alongZ ? 0 : 1, 0, alongZ ? 1 : 0);
		Integer price = null;
		for(Map.Entry<Location, SignRegistry.Entry> e : SignRegistry.INSTANCE.getAll().entrySet())
		{
			Location loc = e.getKey();
			if(!TYPE.equals(e.getValue().type) || isMachine(e.getValue()) || !key.getWorld().equals(loc.getWorld()))
				continue;
			if(!touches(key, loc) && !touches(second, loc))
				continue;
			if(price == null)
			{
				try
				{
					price = Integer.parseInt(e.getValue().data.getOrDefault("price", ""));
				}
				catch(NumberFormatException ignored)
				{
				}
			}
			SignRegistry.INSTANCE.remove(loc);
			SignStyles.forget(loc);
			COMZombies.log.info(COMZombies.CONSOLE_PREFIX + "The Pack-a-Punch sign at " + loc.getWorld().getName() + " " + loc.getBlockX() + " "
					+ loc.getBlockY() + " " + loc.getBlockZ() + " is now part of the enchanting table machine next to it.");
		}
		return price;
	}

	private static boolean touches(Block b, Location loc)
	{
		return Math.abs(b.getX() - loc.getBlockX()) <= 1 && Math.abs(b.getY() - loc.getBlockY()) <= 1 && Math.abs(b.getZ() - loc.getBlockZ()) <= 1;
	}

	/**
	 * An old-style Pack-a-Punch sign in an arena (not a copy) with a pair of tables right by it: the pair becomes the
	 * machine. load: load the chunks to look (at startup); otherwise only once the sign's chunk is loaded.
	 */
	private static void adopt(Location sign, boolean load)
	{
		World w = sign.getWorld();
		if(CHECKED.contains(sign) || !isMachineWorld(w) || !load && !loaded(w, sign.getBlockX(), sign.getBlockZ()))
			return;
		Game game = GameManager.INSTANCE.getGame(sign);
		if(game == null || game.isInstance())
			return;
		CHECKED.add(sign);
		Block[] pair = pairNear(sign.getBlock(), load);
		if(pair == null)
			return;
		boolean alongZ = pair[1].getZ() != pair[0].getZ();
		Location from = sign.clone().add(0.5, 0.5, 0.5);
		String facing = facing(pair[0].getLocation(), alongZ, from, null);
		Integer price = takeSigns(pair[0], alongZ);
		save(pair[0].getLocation(), alongZ, facing, price != null ? price : defaultPrice());
		COMZombies.log.info(COMZombies.CONSOLE_PREFIX + "Pack-a-Punch in " + game.getName() + ": the enchanting tables at " + pair[0].getX() + " "
				+ pair[0].getY() + " " + pair[0].getZ() + " are now its machine, facing " + facing + ".");
	}

	// -------------------------------------------------------------------------------------------------------- showing

	private static boolean loaded(World w, int x, int z)
	{
		return w != null && w.isChunkLoaded(x >> 4, z >> 4);
	}

	/** Machines are made in the arenas themselves, not in the copies matches are played in (those get them copied). */
	private static boolean isMachineWorld(World w)
	{
		return w != null && !ArenaInstances.INSTANCE.isInstanceWorld(w);
	}

	private static void tick()
	{
		ticks += PERIOD;
		Set<Location> live = new HashSet<>();
		for(Map.Entry<Location, SignRegistry.Entry> e : SignRegistry.INSTANCE.getAll().entrySet())
		{
			Location key = e.getKey();
			SignRegistry.Entry entry = e.getValue();
			if(!TYPE.equals(entry.type) || key.getWorld() == null)
				continue;
			if(!isMachine(entry))
			{
				adopt(key, false);
				continue;
			}
			World w = key.getWorld();
			Location o = other(key, entry.data);
			if(!loaded(w, key.getBlockX(), key.getBlockZ()) || !loaded(w, o.getBlockX(), o.getBlockZ())
					|| key.getBlock().getType() != Material.ENCHANTING_TABLE || o.getBlock().getType() != Material.ENCHANTING_TABLE)
				continue;
			live.add(key);
			Shown s = SHOWN.computeIfAbsent(key, k -> new Shown());
			String look = entry.data.get("axis") + "/" + entry.data.get("facing");
			if(!s.valid() || !look.equals(s.look))
			{
				removeModel(s);
				spawn(s, key, entry.data);
				s.look = look;
			}
			sendBarriers(s, key, o);
		}
		for(Iterator<Map.Entry<Location, Shown>> it = SHOWN.entrySet().iterator(); it.hasNext(); )
		{
			Map.Entry<Location, Shown> e = it.next();
			if(!live.contains(e.getKey()))
			{
				hide(e.getValue(), e.getKey().getWorld());
				it.remove();
			}
		}
	}

	/** Which way the machine faces: north, south, east or west (one of its long sides; a bad value: the first of them). */
	static String facingOf(Map<String, String> data)
	{
		boolean alongZ = alongZ(data);
		String facing = data.getOrDefault("facing", "");
		if(alongZ ? !facing.equals("east") && !facing.equals("west") : !facing.equals("north") && !facing.equals("south"))
			facing = alongZ ? "west" : "north";
		return facing;
	}

	/** The machine's front as a unit vector. */
	static Vector frontVector(Map<String, String> data)
	{
		return switch(facingOf(data))
		{
			case "south" -> new Vector(0, 0, 1);
			case "east" -> new Vector(1, 0, 0);
			case "west" -> new Vector(-1, 0, 0);
			default -> new Vector(0, 0, -1);
		};
	}

	/**
	 * The turn about y that points a model's front (-z, north, as the guns pack builds them) along (x, z). Item displays
	 * draw their item turned half round (its -z to the display's +z), which this allows for: a turn of 0 faces it south.
	 */
	static float yawToward(double x, double z)
	{
		return (float) Math.atan2(x, z);
	}

	private static ItemStack modelItem(String model)
	{
		ItemStack stack = new ItemStack(Material.PAPER);
		ItemMeta meta = stack.getItemMeta();
		meta.setItemModel(new NamespacedKey("mzguns", model));
		stack.setItemMeta(meta);
		return stack;
	}

	/** The model's two parts at the middle of the pair, turned to face the machine's front. */
	private static void spawn(Shown s, Location key, Map<String, String> data)
	{
		boolean alongZ = alongZ(data);
		Location at = new Location(key.getWorld(), key.getBlockX() + (alongZ ? 0.5 : 1.0), key.getBlockY() + 0.5,
				key.getBlockZ() + (alongZ ? 1.0 : 0.5));
		Vector front = frontVector(data);
		s.yaw = yawToward(front.getX(), front.getZ());
		s.lit = false;
		s.body = part(at, "pap_machine_body", s.yaw);
		s.head = part(at, "pap_machine_head", s.yaw);
	}

	private static ItemDisplay part(Location at, String model, float yaw)
	{
		ItemStack stack = modelItem(model);
		return at.getWorld().spawn(at, ItemDisplay.class, d ->
		{
			d.setPersistent(false);
			d.setItemStack(stack);
			d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
			d.setTransformation(new Transformation(new Vector3f(), new Quaternionf().rotateY(yaw), new Vector3f(1, 1, 1), new Quaternionf()));
		});
	}

	private static void removeModel(Shown s)
	{
		if(s.body != null)
			s.body.remove();
		if(s.head != null)
			s.head.remove();
		s.body = s.head = null;
	}

	// ------------------------------------------------------------------------------------ for the gun going through

	/** The machine's model as shown now, or null (its chunk isn't loaded, or its tables are gone). */
	static Shown shown(Location key)
	{
		Shown s = SHOWN.get(key);
		return s != null && s.valid() ? s : null;
	}

	/** At work (lit: white-hot glow, blazing eyes) or at rest. */
	static void setLit(Shown s, boolean lit)
	{
		if(s.lit == lit || !s.valid())
			return;
		s.lit = lit;
		s.body.setItemStack(modelItem(lit ? "pap_machine_body_lit" : "pap_machine_body"));
		s.head.setItemStack(modelItem(lit ? "pap_machine_head_lit" : "pap_machine_head"));
	}

	/** One part of the model moved (blocks) and turned `extraYaw` radians from facing the front, over `ticks`. */
	static void pose(Shown s, ItemDisplay part, Vector move, float extraYaw, int ticks)
	{
		if(part == null || !part.isValid())
			return;
		part.setInterpolationDelay(0);
		part.setInterpolationDuration(ticks);
		part.setTransformation(new Transformation(new Vector3f((float) move.getX(), (float) move.getY(), (float) move.getZ()),
				new Quaternionf().rotateY(s.yaw + extraYaw), new Vector3f(1, 1, 1), new Quaternionf()));
	}

	/** A gun's run through the machine is over (taken, gone, or its owner left): the machine is free. */
	static void ended(PapUse use)
	{
		USES.remove(use.key, use);
	}

	/** The gun going through the machine a block belongs to (either table), or null. */
	public static PapUse useAt(Location block)
	{
		Location key = machineAt(block);
		return key == null ? null : USES.get(key);
	}

	/** Whether this player's gun is out of the machine and theirs to take. */
	public static boolean canTake(PapUse use, Player player)
	{
		return use != null && use.owner.equals(player.getUniqueId()) && use.waiting();
	}

	/**
	 * Someone used the machine (F near it, or right-clicking it): starts their gun through it, or hands them back their
	 * Pack-a-Punched gun waiting in front of it. The usual checks first (power, a gun in hand, not done already, points).
	 */
	public static void use(Game game, Player player, Location key, Map<String, String> data)
	{
		PapUse busy = USES.get(key);
		if(busy != null)
		{
			if(canTake(busy, player))
				busy.take(player);
			else
				CommandUtil.sendMessageToPlayer(player, Colors.YELLOW + (busy.owner.equals(player.getUniqueId())
						? "Your gun is still in the Pack-a-Punch!" : "Someone else's gun is in the Pack-a-Punch."));
			return;
		}
		if(game.hasPower() && !game.isPowered())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "You must turn on the power before you can Pack-a-Punch!");
			com.theprogrammingturkey.comz.game.features.PerkType.noPower(player);
			return;
		}
		com.theprogrammingturkey.comz.game.managers.PlayerWeaponManager weapons = game.getPlayersWeapons(player);
		if(weapons == null || !weapons.isHeldItemGun())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "You must hold the gun you want to Pack-a-Punch!");
			return;
		}
		com.theprogrammingturkey.comz.game.weapons.GunInstance gun = weapons.getGun(player.getInventory().getHeldItemSlot());
		if(gun.isPackOfPunched())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Your " + Colors.GRAY + gun.getType().getName() + Colors.RED + " is already Pack-a-Punched!");
			return;
		}
		if(!gun.getType().isPackAPunchable() || gun.getType().getPackAPunchGun() == null)
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Your " + Colors.GRAY + gun.getType().getName() + Colors.RED + " can't be Pack-a-Punched.");
			return;
		}
		if(gun.isReloading())
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "Finish reloading first!");
			return;
		}
		int cost;
		try
		{
			cost = Integer.parseInt(data.getOrDefault("price", String.valueOf(defaultPrice())));
		}
		catch(NumberFormatException e)
		{
			cost = defaultPrice();
		}
		if(!com.theprogrammingturkey.comz.economy.PointManager.INSTANCE.canBuy(player, cost))
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "You do not have enough points to Pack-a-Punch your " + gun.getType().getName() + "!");
			com.theprogrammingturkey.comz.util.MzSounds.cantBuy(player);
			return;
		}
		com.theprogrammingturkey.comz.economy.PointManager.INSTANCE.takePoints(player, cost);
		com.theprogrammingturkey.comz.economy.PointManager.INSTANCE.notifyPlayer(player);
		PapUse use = new PapUse(key, data, game, player, gun);
		USES.put(key, use);
		use.start(player);
	}

	/** While their gun is in the machine (cracking their knuckles) a player can't change weapon. */
	@EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
	public void onSlot(org.bukkit.event.player.PlayerItemHeldEvent event)
	{
		for(PapUse use : USES.values())
			if(use.owner.equals(event.getPlayer().getUniqueId()) && use.holding())
			{
				event.setCancelled(true);
				return;
			}
	}

	/**
	 * The tables, and the air over them (the model is two blocks tall), as barriers: to each player who comes near, and to
	 * everyone near again every second (a chunk sent afresh shows the real blocks).
	 */
	private static void sendBarriers(Shown s, Location key, Location other)
	{
		s.faked.clear();
		for(Location table : List.of(key, other))
		{
			s.faked.add(table);
			Block above = table.getBlock().getRelative(BlockFace.UP);
			if(above.getType().isAir())
				s.faked.add(above.getLocation());
		}
		BlockData barrier = Material.BARRIER.createBlockData();
		boolean all = ticks % 20 == 0;
		Set<UUID> near = new HashSet<>();
		for(Player p : key.getWorld().getPlayers())
		{
			if(p.getLocation().distanceSquared(key) > RANGE * RANGE)
				continue;
			near.add(p.getUniqueId());
			if(all || !s.sentTo.contains(p.getUniqueId()))
				for(Location loc : s.faked)
					p.sendBlockChange(loc, barrier);
		}
		s.sentTo.clear();
		s.sentTo.addAll(near);
	}

	/** The model gone and the real blocks back, for everyone in that world. */
	private static void hide(Shown s, World world)
	{
		removeModel(s);
		if(world == null)
			return;
		for(Player p : world.getPlayers())
			for(Location loc : s.faked)
				if(loaded(world, loc.getBlockX(), loc.getBlockZ()))
					p.sendBlockChange(loc, loc.getBlock().getBlockData());
	}

	public static void clearAll()
	{
		for(PapUse use : new ArrayList<>(USES.values()))
			use.end();
		for(Map.Entry<Location, Shown> e : SHOWN.entrySet())
			hide(e.getValue(), e.getKey().getWorld());
		SHOWN.clear();
	}
}
