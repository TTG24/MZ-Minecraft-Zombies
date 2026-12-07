package com.theprogrammingturkey.comz.game;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.managers.PlayerWeaponManager;
import com.theprogrammingturkey.comz.game.signs.SignRegistry;
import com.theprogrammingturkey.comz.game.features.PerkType;
import com.theprogrammingturkey.comz.game.weapons.GunInstance;
import com.theprogrammingturkey.comz.game.weapons.WeaponInstance;
import com.theprogrammingturkey.comz.util.Colors;
import com.theprogrammingturkey.comz.util.CommandUtil;
import com.theprogrammingturkey.comz.util.GunAnimMessages;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;
import java.util.UUID;

/**
 * One gun going through a Pack-a-Punch machine (PapMachines), from the moment it is paid for:
 * <ol>
 * <li>The gun leaves the player's hands (its slot is empty) and flies into the machine's slot, where it disappears
 * (mz:pap_insert). The player cracks their knuckles (players with the MZ-Movement mod see their hands do it; everyone
 * hears it), and can't change weapon until the gun comes back out.</li>
 * <li>The machine works on it for gameSettings.packAPunchSeconds (mz:pap_working): its glow burns white, its head rises
 * and looks about with blazing eyes inside a spinning ring of runes, a void swirls in the slot, glyphs fly into it and
 * motes of light drift up.</li>
 * <li>The gun comes back out Pack-a-Punched (mz:pap_done), in a violet flash, and hovers in front of the slot for
 * gameSettings.packAPunchTakeSeconds: only its owner can take it (F, or right-clicking the machine). Over the last few
 * seconds of that it drifts slowly back into the slot (it can still be grabbed until it is in), and once in it is gone;
 * with packAPunchLoseGun false it stays out and is handed over at the end instead.</li>
 * </ol>
 * Everything is item displays and particles, so every player sees it. Leaving the match ends it (the gun goes with them).
 */
final class PapUse
{
	/** Ticks between frames (each frame's moves interpolated over them). */
	private static final int STEP = 2;
	/** The gun from the hand to the slot, then in. */
	private static final int APPROACH = 10, IN = 14;
	/** The knuckles: the mod's animation from CRACK_AT, its sound KNUCKLES_AT (the cracks fall on the animation's pushes). */
	static final int CRACK_AT = 4, CRACK_TICKS = 44, KNUCKLES_AT = CRACK_AT + 11;
	private static final int OUT_TICKS = 10;
	/** Not taken: how long it takes to drift back in (the end of the time to take it; at most half of it). */
	private static final int RETRACT_TICKS = 80;
	/** How far into the machine it goes before it is gone (blocks behind the slot's mouth). */
	private static final double DEPTH = 0.45;
	/** How much of the drift back it spends outside, before it reaches the slot's mouth. */
	private static final double RETRACT_SHARE = 0.8;
	/** The clunk in mz:pap_insert, at the pitch it is played at when the gun goes back in (ticks after the sound starts). */
	private static final int CLUNK_TICKS = 13;
	private static final float CLUNK_PITCH = 0.9f;

	final Location key;
	final Game game;
	final UUID owner;
	private final GunInstance gun;
	private final int slot;
	private final int out, expire, retractAt;
	private final boolean lose;
	/** The machine's front (unit, flat), its middle at the tables' height, and the slot's mouth. */
	private final Vector front;
	private final Location centre, mouth;
	private final ItemStack before, after;
	private ItemDisplay gunDisplay, ring, vortex, flash;
	private Vector handOffset;
	private BukkitTask task;
	private int t;
	private float ringSpin, vortexSpin;
	/** Past the slot's mouth on its way back in: it can't be taken any more. */
	private boolean retracting;
	private boolean clunked;

	PapUse(Location key, Map<String, String> data, Game game, Player player, GunInstance gun)
	{
		this.key = key;
		this.game = game;
		this.owner = player.getUniqueId();
		this.gun = gun;
		this.slot = gun.getSlot();
		int inside = Math.max(20, (int) Math.round(COMZombies.getPlugin().getConfig().getDouble("config.gameSettings.packAPunchSeconds", 2) * 20));
		int wait = Math.max(40, (int) Math.round(COMZombies.getPlugin().getConfig().getDouble("config.gameSettings.packAPunchTakeSeconds", 15) * 20));
		this.out = IN + inside;
		this.expire = out + OUT_TICKS + wait;
		this.lose = COMZombies.getPlugin().getConfig().getBoolean("config.gameSettings.packAPunchLoseGun", true);
		this.retractAt = expire - Math.min(RETRACT_TICKS, wait / 2);
		boolean alongZ = "z".equals(data.get("axis"));
		this.front = PapMachines.frontVector(data);
		this.centre = new Location(key.getWorld(), key.getBlockX() + (alongZ ? 0.5 : 1.0), key.getBlockY(), key.getBlockZ() + (alongZ ? 1.0 : 0.5));
		// the slot's mouth: a block's width out from the middle, 12 pixels up (pap_body's slot)
		this.mouth = centre.clone().add(front.clone().multiply(0.44)).add(0, 0.75, 0);
		this.before = gun.getType().getStack().clone();
		this.after = gun.getType().getPackAPunchGun().getStack().clone();
	}

	// ------------------------------------------------------------------------------------------------------- running

	void start(Player player)
	{
		PlayerWeaponManager weapons = game.getPlayersWeapons(player);
		weapons.removeWeapon(gun);
		player.getInventory().setItem(slot, null);
		player.updateInventory();
		Location hand = player.getEyeLocation().add(player.getLocation().getDirection().setY(0).normalize().multiply(0.5)).add(0, -0.4, 0);
		handOffset = hand.toVector().subtract(mouth.toVector());
		gunDisplay = display(mouth, before, ItemDisplay.ItemDisplayTransform.GROUND, Display.Billboard.FIXED, false);
		place(gunDisplay, handOffset, gunTurnFromHand(0), 1f, 0);
		World w = key.getWorld();
		w.playSound(mouth, "mz:pap_insert", SoundCategory.BLOCKS, 1.0f, 1.0f);
		task = Bukkit.getScheduler().runTaskTimer(COMZombies.getPlugin(), this::step, STEP, STEP);
	}

	/** The gun is out and can be taken (by its owner). */
	boolean waiting()
	{
		return t >= out + OUT_TICKS / 2 && !retracting;
	}

	/** The player can't change weapon: the gun is in the machine (they are cracking their knuckles). */
	boolean holding()
	{
		return t < out;
	}

	private void step()
	{
		t += STEP;
		Player player = Bukkit.getPlayer(owner);
		if(player == null || !player.isOnline() || GameManager.INSTANCE.getGame(player) != game || game.getStatus() != Game.GameStatus.INGAME
				|| !PapMachines.isMachine(SignRegistry.INSTANCE.get(key)))
		{
			end();
			return;
		}
		World w = key.getWorld();
		PapMachines.Shown s = PapMachines.shown(key);
		if(t == CRACK_AT || t == CRACK_AT + 1)
			GunAnimMessages.knuckles(player, CRACK_TICKS);
		if(t == KNUCKLES_AT || t == KNUCKLES_AT + 1)
			w.playSound(player.getLocation(), "mz:pap_knuckles", SoundCategory.PLAYERS, 0.9f, 1.0f);

		if(t < IN)
			insert();
		else if(t < out)
			working(s, w);
		else if(t < out + OUT_TICKS)
			comingOut(s, w);
		else if(t < expire && (!lose || t < retractAt))
			hovering(s, w);
		else if(!lose)
		{
			take(player);
			return;
		}
		else if(t < expire)
			retract(w);
		else
		{
			CommandUtil.sendMessageToPlayer(player, Colors.RED + "You left your gun in the Pack-a-Punch too long. It's gone.");
			end();
			return;
		}
		if(s != null)
			PapMachines.setLit(s, t >= IN && t < out + 16);
	}

	/** Each frame moves the gun to where it should be at the next one (the move is interpolated over the step). */
	private void insert()
	{
		int next = t + STEP;
		if(next <= APPROACH)
		{
			float u = ease(next / (float) APPROACH);
			Vector at = handOffset.clone().multiply(1 - u).add(front.clone().multiply(0.35 * u)).add(new Vector(0, 0.15 * Math.sin(Math.PI * u), 0));
			place(gunDisplay, at, gunTurnFromHand(u), 1f, STEP);
		}
		else
		{
			float u = Math.min(1f, (next - APPROACH) / (float) (IN - APPROACH));
			place(gunDisplay, front.clone().multiply(0.35 - 0.75 * u), gunTurn(0), 1 - 0.65f * u, STEP);
		}
	}

	private void working(PapMachines.Shown s, World w)
	{
		int k = t - IN;
		if(k < STEP)
		{
			// in: gone from sight, and the machine starts
			remove(gunDisplay);
			gunDisplay = null;
			w.playSound(mouth, "mz:pap_working", SoundCategory.BLOCKS, 1.0f, 1.0f);
			ring = display(centre.clone().add(0, 1.95, 0), sprite("fx_pap_runes"), ItemDisplay.ItemDisplayTransform.NONE, Display.Billboard.FIXED, true);
			vortex = display(mouth.clone().add(front.clone().multiply(0.02)), sprite("fx_pap_vortex"), ItemDisplay.ItemDisplayTransform.NONE,
					Display.Billboard.FIXED, true);
			place(ring, new Vector(), flat(0), 0, 0);
			place(vortex, new Vector(), new Quaternionf(), 0, 0);
		}
		float w0 = Math.min(1f, k / 10f);
		float rise = 0.22f * ease(w0);
		if(s != null)
		{
			float sway = 0.28f * (float) Math.sin(k * 0.16) * w0;
			float bob = 0.025f * (float) Math.sin(k * 0.33);
			PapMachines.pose(s, s.head, new Vector(0, rise + bob, 0), sway, STEP);
			Vector tremble = new Vector((COMZombies.rand.nextFloat() - 0.5) * 0.02, (COMZombies.rand.nextFloat() - 0.5) * 0.01,
					(COMZombies.rand.nextFloat() - 0.5) * 0.02);
			PapMachines.pose(s, s.body, tremble.multiply(w0), 0, STEP);
		}
		ringSpin += 0.22f;
		vortexSpin -= 0.45f;
		float size = 2.2f * ease(w0);
		place(ring, new Vector(0, 0.12 * (k / (double) (out - IN)), 0), flat(ringSpin), size, STEP);
		spinVortex(ease(Math.min(1f, k / 6f)));
		// glyphs flying into the slot, motes of light drifting up, the void's sparks round the head and the ring
		Vector side = side();
		for(int i = 0; i < 4; i++)
		{
			double a = COMZombies.rand.nextDouble() * Math.PI - Math.PI / 2, r = 1.2 + COMZombies.rand.nextDouble() * 1.4;
			Vector from = front.clone().multiply(Math.cos(a) * r).add(side.clone().multiply(Math.sin(a) * r)).add(new Vector(0, COMZombies.rand.nextDouble() * 1.6 - 0.3, 0));
			w.spawnParticle(Particle.ENCHANT, mouth, 0, from.getX(), from.getY(), from.getZ(), 1.0);
		}
		for(int sgn = -1; sgn <= 1; sgn += 2)
		{
			Location tube = centre.clone().add(side.clone().multiply(sgn * 0.88)).add(front.clone().multiply(0.45)).add(0, 0.3 + COMZombies.rand.nextDouble() * 0.9, 0);
			w.spawnParticle(Particle.END_ROD, tube, 0, 0, 0.035 + COMZombies.rand.nextDouble() * 0.03, 0, 1.0);
		}
		w.spawnParticle(Particle.REVERSE_PORTAL, centre.clone().add(0, 1.8 + rise, 0), 3, 0.35, 0.2, 0.35, 0.02);
		double a = ringSpin * 1.7;
		w.spawnParticle(Particle.WITCH, centre.clone().add(Math.cos(a) * 1.05, 1.95, Math.sin(a) * 1.05), 1, 0, 0, 0, 0);
		w.spawnParticle(Particle.WITCH, centre.clone().add(-Math.cos(a) * 1.05, 1.95, -Math.sin(a) * 1.05), 1, 0, 0, 0, 0);
	}

	private void comingOut(PapMachines.Shown s, World w)
	{
		int k = t - out;
		if(k < STEP)
		{
			w.playSound(mouth, "mz:pap_done", SoundCategory.BLOCKS, 1.0f, 1.0f);
			gunDisplay = display(mouth, after, ItemDisplay.ItemDisplayTransform.GROUND, Display.Billboard.FIXED, true);
			place(gunDisplay, front.clone().multiply(-0.4), gunTurn(0), 0.35f, 0);
			flash = display(mouth.clone().add(front.clone().multiply(0.35)), sprite("fx_pap_halo"), ItemDisplay.ItemDisplayTransform.NONE,
					Display.Billboard.CENTER, true);
			place(flash, new Vector(), new Quaternionf(), 0, 0);
			Location burst = mouth.clone().add(front.clone().multiply(0.3));
			w.spawnParticle(Particle.DUST, burst, 40, 0.5, 0.4, 0.5, 0, new Particle.DustOptions(Color.fromRGB(190, 90, 255), 1.6f));
			w.spawnParticle(Particle.END_ROD, burst, 24, 0.1, 0.1, 0.1, 0.12);
			w.spawnParticle(Particle.REVERSE_PORTAL, burst, 50, 0.4, 0.5, 0.4, 0.4);
			w.spawnParticle(Particle.WITCH, centre.clone().add(0, 2.0, 0), 20, 0.6, 0.2, 0.6, 0);
		}
		float u = ease(Math.min(1f, (k + STEP) / (float) OUT_TICKS));
		place(gunDisplay, front.clone().multiply(-0.4 * (1 - u)).add(hover().multiply(u)), gunTurn(0), 0.35f + 0.65f * u, STEP);
		// the flash: up fast, gone again
		float f = k < 4 ? (k + STEP) / 4f : Math.max(0, 1 - (k - 4) / 6f);
		place(flash, new Vector(), new Quaternionf(), 2.6f * f, STEP);
		// the ring and the void closing
		float c = 1 - u;
		ringSpin += 0.3f;
		vortexSpin -= 0.6f;
		place(ring, new Vector(0, 0.12, 0), flat(ringSpin), 2.2f * c, STEP);
		spinVortex(c);
		if(s != null)
		{
			PapMachines.pose(s, s.head, new Vector(0, 0.22 * c, 0), 0, STEP);
			PapMachines.pose(s, s.body, new Vector(), 0, STEP);
		}
		if(t + STEP >= out + OUT_TICKS)
		{
			remove(ring, vortex, flash);
			ring = vortex = flash = null;
		}
	}

	private void hovering(PapMachines.Shown s, World w)
	{
		int k = t - out - OUT_TICKS;
		Vector at = hover().add(new Vector(0, 0.04 * Math.sin(k * 0.16), 0));
		place(gunDisplay, at, gunTurn(0.12f * (float) Math.sin(k * 0.07)), 1f, STEP);
		if(t % 10 < STEP)
		{
			Location g = mouth.clone().add(at);
			w.spawnParticle(Particle.WITCH, g, 2, 0.25, 0.1, 0.25, 0);
			w.spawnParticle(Particle.END_ROD, g, 0, 0, 0.03, 0, 1.0);
		}
	}

	/**
	 * Not taken: the gun drifts slowly back into the slot, still hovering (less and less), full size until it reaches the
	 * slot's mouth, the machine drawing glyphs in after it; past the mouth it can't be taken any more, and it goes on into
	 * the machine, where it is gone. The clunk of mz:pap_insert falls as it passes in.
	 */
	private void retract(World w)
	{
		Vector hover = hover();
		Vector inside = front.clone().multiply(-DEPTH);
		double crossing = crossing();
		float e = (float) along(t + STEP);
		if(!clunked && along(t + STEP + CLUNK_TICKS) >= crossing)
		{
			clunked = true;
			w.playSound(mouth, "mz:pap_insert", SoundCategory.BLOCKS, 0.9f, CLUNK_PITCH);
		}
		retracting = e >= crossing;
		int k = t - out - OUT_TICKS;
		float settle = 1 - e;
		Vector at = hover.clone().multiply(1 - e).add(inside.clone().multiply(e)).add(new Vector(0, 0.04 * Math.sin(k * 0.16) * settle, 0));
		float scale = e <= crossing ? 1f : 1f - 0.5f * (float) ((e - crossing) / (1 - crossing));
		place(gunDisplay, at, gunTurn(0.12f * (float) Math.sin(k * 0.07) * settle), scale, STEP);
		if(e < crossing)
		{
			Vector side = side();
			for(int i = 0; i < 2; i++)
			{
				double a = COMZombies.rand.nextDouble() * Math.PI - Math.PI / 2, r = 0.9 + COMZombies.rand.nextDouble() * 0.8;
				Vector from = front.clone().multiply(Math.cos(a) * r).add(side.clone().multiply(Math.sin(a) * r))
						.add(new Vector(0, COMZombies.rand.nextDouble() * 0.8 - 0.2, 0));
				w.spawnParticle(Particle.ENCHANT, mouth, 0, from.getX(), from.getY(), from.getZ(), 1.0);
			}
		}
	}

	/** How far along its way back in the slot's mouth is (0: hovering, 1: as deep as it goes). */
	private double crossing()
	{
		double out = hover().length();
		return out / (out + DEPTH);
	}

	/**
	 * How far along its way back in the gun is at a tick: drifting out there for most of the time (slowly at first), it
	 * reaches the slot's mouth at RETRACT_SHARE of the time, and is drawn in quickly after that.
	 */
	private double along(int tick)
	{
		double u = Math.max(0, Math.min(1, (tick - retractAt) / (double) (expire - retractAt)));
		double crossing = crossing();
		if(u < RETRACT_SHARE)
			return crossing * Math.pow(u / RETRACT_SHARE, 1.5);
		return crossing + (1 - crossing) * (u - RETRACT_SHARE) / (1 - RETRACT_SHARE);
	}

	/** Where the gun hovers once out: in front of the slot, over the tray. */
	private Vector hover()
	{
		return front.clone().multiply(0.62).add(new Vector(0, -0.02, 0));
	}

	// ------------------------------------------------------------------------------------------------- taking it, ending

	/** The owner takes the gun: back in their hands, Pack-a-Punched. */
	void take(Player player)
	{
		PlayerWeaponManager weapons = game.getPlayersWeapons(player);
		if(weapons == null)
		{
			end();
			return;
		}
		int to = slotFor(player, weapons);
		WeaponInstance there = weapons.getWeapon(to);
		if(there != null)
			weapons.removeWeapon(there);
		gun.setSlot(to);
		weapons.addWeapon(gun);
		gun.setPackOfPunch();
		GunAnimMessages.pickedUp(player, to);
		player.getWorld().playSound(mouth, "mz:pap_insert", SoundCategory.BLOCKS, 0.5f, 1.4f);
		CommandUtil.sendMessageToPlayer(player, Colors.DARK_GREEN + "Your " + Colors.RED + gun.getType().getName() + Colors.DARK_GREEN + " was Pack-a-Punched!");
		end();
	}

	/**
	 * Where the gun goes back: its own slot if it's still free, else another empty gun slot, else in place of the gun held
	 * (as when a gun is bought with full hands), else its own slot.
	 */
	private int slotFor(Player player, PlayerWeaponManager weapons)
	{
		if(free(player, weapons, slot))
			return slot;
		int last = game.perkManager.hasPerk(player, PerkType.MULE_KICK) ? 3 : 2;
		for(int i = 1; i <= last; i++)
			if(free(player, weapons, i))
				return i;
		int held = player.getInventory().getHeldItemSlot();
		return weapons.getGun(held) != null ? held : slot;
	}

	private static boolean free(Player player, PlayerWeaponManager weapons, int i)
	{
		ItemStack there = player.getInventory().getItem(i);
		return weapons.getWeapon(i) == null && (there == null || there.getType().isAir());
	}

	/** Everything gone, the machine back to rest and free again. */
	void end()
	{
		if(task != null)
			task.cancel();
		remove(gunDisplay, ring, vortex, flash);
		gunDisplay = ring = vortex = flash = null;
		PapMachines.Shown s = PapMachines.shown(key);
		if(s != null)
		{
			PapMachines.setLit(s, false);
			PapMachines.pose(s, s.head, new Vector(), 0, 6);
			PapMachines.pose(s, s.body, new Vector(), 0, 6);
		}
		PapMachines.ended(this);
	}

	// --------------------------------------------------------------------------------------------------------- helpers

	private static float ease(float x)
	{
		x = Math.max(0, Math.min(1, x));
		return x * x * (3 - 2 * x);
	}

	/** Along the machine's front, to the left as you face it. */
	private Vector side()
	{
		return new Vector(-front.getZ(), 0, front.getX());
	}

	/**
	 * The gun's turn: lying sideways along the slot, parallel to the machine's front (its muzzle to the left as you face
	 * the machine, its side towards you), tilted `tilt` radians in the plane of the front.
	 */
	private Quaternionf gunTurn(float tilt)
	{
		Vector side = side();
		return new Quaternionf().rotationAxis(tilt, (float) front.getX(), 0, (float) front.getZ())
				.mul(new Quaternionf().rotationY(PapMachines.yawToward(side.getX(), side.getZ())));
	}

	/** On its way from the hand: from pointing ahead into the machine (as held), u 0, to sideways along the slot, u 1. */
	private Quaternionf gunTurnFromHand(float u)
	{
		Vector side = side();
		float from = PapMachines.yawToward(-front.getX(), -front.getZ()), to = PapMachines.yawToward(side.getX(), side.getZ());
		float turn = (float) Math.IEEEremainder(to - from, 2 * Math.PI);
		return new Quaternionf().rotationY(from + turn * u);
	}

	/** A sprite laid flat (face up), spun `spin` radians. */
	private static Quaternionf flat(float spin)
	{
		return new Quaternionf().rotateY(spin).rotateX((float) -Math.PI / 2);
	}

	/** The void in the slot: square to the front, squashed to the slot's shape, spun in its own plane. */
	private void spinVortex(float size)
	{
		if(vortex == null)
			return;
		vortex.setInterpolationDelay(0);
		vortex.setInterpolationDuration(STEP);
		vortex.setTransformation(new Transformation(new Vector3f(),
				new Quaternionf().rotateY(PapMachines.yawToward(front.getX(), front.getZ())),
				new Vector3f(1.05f * size, 0.36f * size, 1), new Quaternionf().rotateZ(vortexSpin)));
	}

	private static void place(ItemDisplay d, Vector at, Quaternionf turn, float scale, int ticks)
	{
		if(d == null || !d.isValid())
			return;
		d.setInterpolationDelay(0);
		d.setInterpolationDuration(ticks);
		d.setTransformation(new Transformation(new Vector3f((float) at.getX(), (float) at.getY(), (float) at.getZ()), turn,
				new Vector3f(scale, scale, scale), new Quaternionf()));
	}

	private static ItemDisplay display(Location at, ItemStack item, ItemDisplay.ItemDisplayTransform transform, Display.Billboard billboard,
			boolean bright)
	{
		Location loc = at.clone();
		loc.setYaw(0);
		loc.setPitch(0);
		return at.getWorld().spawn(loc, ItemDisplay.class, d ->
		{
			d.setPersistent(false);
			d.setItemStack(item);
			d.setItemDisplayTransform(transform);
			d.setBillboard(billboard);
			if(bright)
				d.setBrightness(new Display.Brightness(15, 15));
			d.setShadowRadius(0);
			d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0, 0, 0), new Quaternionf()));
		});
	}

	private static ItemStack sprite(String model)
	{
		ItemStack stack = new ItemStack(Material.PAPER);
		ItemMeta meta = stack.getItemMeta();
		meta.setItemModel(new NamespacedKey("mzguns", model));
		stack.setItemMeta(meta);
		return stack;
	}

	private static void remove(ItemDisplay... displays)
	{
		for(ItemDisplay d : displays)
			if(d != null)
				d.remove();
	}
}
