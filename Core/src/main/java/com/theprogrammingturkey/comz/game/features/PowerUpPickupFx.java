package com.theprogrammingturkey.comz.game.features;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.listeners.ResourcePackListener;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * What is left where a power-up was picked up: its sprite (a mushroom cloud for the Nuke, a skull for Insta-kill, "x2", a
 * burst of rounds for Max ammo, a hammer for Carpenter, a burning "$" for Fire sale) pops up, rises, grows a little and
 * fades out over a couple of seconds, a few frames of animation playing meanwhile.
 * <p>
 * It is a text display showing one glyph of the server pack's font mz:pickup (resourcepack/make_powerup_pickup_fx.py draws
 * them): row r of the sheet, frame c is U+E100 + 16 r + c, rows in {@link #row} order. A plain vanilla entity, so players
 * without the client mod see it too; it is only shown to players with the pack (the others would see boxes). Cheap for the
 * client: one entity, a transformation and opacity sent every {@link #STEP} ticks that the client smooths in between.
 * config.gameSettings.powerUps.pickupSprite false turns it off.
 */
public final class PowerUpPickupFx
{
	private static final Key FONT = Key.key("mz", "pickup");
	private static final int FIRST = 0xE100, FRAMES = 6;
	/** Ticks each frame shows (the last one stays), ticks between updates, and the whole effect's length. */
	private static final int FRAME_TICKS = 3, STEP = 2, LIFE = 38;
	/** Where it starts fading out, and the opacity it ends at (text below about 26 is not drawn at all). */
	private static final int FADE_FROM = 14, MIN_OPACITY = 26;
	/** The glyph's middle sits this far (blocks, at scale 1) above a text display's origin. */
	private static final float GLYPH_MIDDLE = 0.125f;

	private PowerUpPickupFx()
	{
	}

	public static boolean enabled()
	{
		return COMZombies.getPlugin().getConfig().getBoolean("config.gameSettings.powerUps.pickupSprite", true);
	}

	/** Plays the sprite for the power-up at this spot, for those of the viewers with the server pack. */
	public static void play(Location at, PowerUp type, Collection<? extends Player> viewers)
	{
		int row = row(type);
		World world = at.getWorld();
		if(row < 0 || world == null || !enabled())
			return;
		List<Player> see = new ArrayList<>();
		for(Player p : viewers)
			if(p.isOnline() && p.getWorld().equals(world) && ResourcePackListener.hasPack(p))
				see.add(p);
		if(see.isEmpty())
			return;
		TextDisplay display = world.spawn(at, TextDisplay.class, d ->
		{
			d.setPersistent(false);
			d.setVisibleByDefault(false);
			d.text(glyph(row, 0));
			d.setBillboard(Display.Billboard.CENTER);
			d.setDefaultBackground(false);
			d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
			d.setShadowed(false);
			d.setSeeThrough(false);
			d.setLineWidth(1000);
			d.setBrightness(new Display.Brightness(15, 15));
			d.setTransformation(transform(0));
			d.setInterpolationDuration(STEP);
		});
		for(Player p : see)
			p.showEntity(COMZombies.getPlugin(), display);
		int[] age = {0};
		Bukkit.getScheduler().runTaskTimer(COMZombies.getPlugin(), task ->
		{
			int a = ++age[0];
			if(!display.isValid() || a >= LIFE)
			{
				display.remove();
				task.cancel();
				return;
			}
			if(a % FRAME_TICKS == 0 && a / FRAME_TICKS < FRAMES)
				display.text(glyph(row, a / FRAME_TICKS));
			if(a % STEP == 1)
			{
				// where it should be when this update has played out: the client moves it there over STEP ticks
				int to = Math.min(LIFE, a - 1 + STEP);
				display.setInterpolationDelay(0);
				display.setInterpolationDuration(STEP);
				display.setTransformation(transform(to));
				display.setTextOpacity((byte) opacity(to));
			}
		}, 1, 1);
	}

	/** The power-up's row in the sheet (make_powerup_pickup_fx.py ROWS), -1: none. */
	private static int row(PowerUp type)
	{
		return switch(type)
		{
			case NUKE -> 0;
			case INSTA_KILL -> 1;
			case DOUBLE_POINTS -> 2;
			case MAX_AMMO -> 3;
			case CARPENTER -> 4;
			case FIRE_SALE -> 5;
			default -> -1;
		};
	}

	private static Component glyph(int row, int frame)
	{
		return Component.text(String.valueOf((char) (FIRST + 16 * row + frame))).font(FONT).color(NamedTextColor.WHITE);
	}

	/** At age a: popped up from small over the first ticks, then growing a little and rising as it fades. */
	static Transformation transform(int a)
	{
		float scale, rise;
		if(a <= 5)
		{
			float k = a / 5f;
			float ease = 1 - (1 - k) * (1 - k);
			scale = 0.45f + (1.35f - 0.45f) * ease;
			rise = 0.15f * ease;
		}
		else
		{
			float k = (a - 5) / (float) (LIFE - 5);
			float ease = 1 - (1 - k) * (1 - k);
			scale = 1.35f + 0.25f * k;
			rise = 0.15f + 0.8f * ease;
		}
		return new Transformation(new Vector3f(0, rise - GLYPH_MIDDLE * scale, 0), new Quaternionf(), new Vector3f(scale, scale, scale),
				new Quaternionf());
	}

	/** At age a: solid, then fading away (0..255). */
	static int opacity(int a)
	{
		if(a <= FADE_FROM)
			return 255;
		float k = Math.min(1f, (a - FADE_FROM) / (float) (LIFE - FADE_FROM));
		return Math.round(255 - (255 - MIN_OPACITY) * k);
	}
}
