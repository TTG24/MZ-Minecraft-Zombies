package com.theprogrammingturkey.comz.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The no-mod HUD's title: padded to exactly the HUD's width (the shader places it by that), every glyph one the pack has,
 * and every colour carrying the shader's mark. Writes sample titles to build/hud-samples/ for a look in a real client
 * (tools/hud_pack/preview.py puts one on a boss bar in the dev client's world).
 */
class HudPackTest
{
	private static final String CLIENT_JAR = System.getProperty("user.home") + "/.gradle/caches/fabric-loom/26.3/minecraft-client.jar";

	private static int[] skinFace(String name) throws Exception
	{
		File jar = new File(CLIENT_JAR);
		if(!jar.isFile())
		{
			int[] face = new int[128];
			java.util.Arrays.fill(face, 0, 64, 0xFF8A5A3C);
			return face;
		}
		try(ZipFile zip = new ZipFile(jar))
		{
			BufferedImage img = ImageIO.read(zip.getInputStream(zip.getEntry("assets/minecraft/textures/entity/player/wide/" + name + ".png")));
			return HudPack.Faces.read(img);
		}
	}

	/** A few moments of a game, as the HUD would show them. */
	private static Map<String, HudPack.View> samples() throws Exception
	{
		int[] steve = skinFace("steve"), alex = skinFace("alex");
		List<HudPack.Mate> mates = List.of(new HudPack.Mate("sooyummy", 2350, alex, 0), new HudPack.Mate("A_Very_Long_Name1", 120, steve, 1),
				new HudPack.Mate("tzit", 0, alex, 2));
		Map<String, HudPack.View> out = new LinkedHashMap<>();
		// mid-game: a gun with a low clip, two perks (one new), a power-up, a link running, hurt a little, hit just now
		out.put("game", new HudPack.View(steve, false, 12340, List.of(new int[]{50, 2}, new int[]{-950, 12}), 15, 19, false, 0.4f,
				List.of(new int[]{1, 10}), mates,
				new HudPack.Card("M1911", 1, true, 2, 8, 32, false, -1, true, 2),
				new HudPack.Round(7, 6, 0.6f, false), 24, true, List.of(new int[]{0, 400}, new int[]{3, 2}), 3, 75,
				List.of(new float[]{1, 21.5f, 0.7f}, new float[]{2, 3.2f, 0.1f}), new float[]{0.6f, 0.1f, 0f, 0.1f, 0}, 2, 0, new float[]{0, 0}));
		// low on health and downed-ish: the interference, the heartbeat, a Pack-a-Punched gun reloading, round past 10
		out.put("low", new HudPack.View(steve, true, 410, List.of(), 4, 9, true, 0.85f, List.of(new int[]{0, 2}, new int[]{4, 60}), mates.subList(0, 1),
				new HudPack.Card("Ray Gun", 1, true, 0, 20, 140, true, 0.45f, false, -1),
				new HudPack.Round(23, 22, 1f, false), 3, false, List.of(new int[]{1, 900}), -1, -1,
				List.of(), new float[]{1f, 0.9f, 0.3f, 0f, 3}, 0, 3, new float[]{0, 0}));
		// the game starting: round 1 big in the middle, a knife in hand, no teammates
		out.put("start", new HudPack.View(alex, false, 500, List.of(), 24, 24, false, 0f, List.of(), List.of(),
				new HudPack.Card("Bowie Knife", 1, false, 0, 0, 0, false, -1, false, -1),
				new HudPack.Round(1, 0, 1f, true), 6, false, List.of(), -1, -1, List.of(), new float[]{0, 0, 0, 0, 0}, 0, 0, new float[]{0, 0}));
		// on fire (walked through a fire): the flames on the screen's edges, over a little blood, just hit
		out.put("fire", new HudPack.View(steve, false, 3120, List.of(), 18, 20, false, 0.25f, List.of(), mates.subList(0, 2),
				new HudPack.Card("Olympia", 1, true, 2, 2, 38, false, -1, false, -1),
				new HudPack.Round(4, 3, 0f, false), 11, false, List.of(new int[]{0, 400}), -1, -1, List.of(),
				new float[]{0.3f, 0f, 0f, 0.08f, 0}, 1, 0, new float[]{0.75f, 0}));
		// in lava: fuller flames, and hurt badly
		out.put("lava", new HudPack.View(steve, true, 3120, List.of(), 7, 12, true, 0.7f, List.of(new int[]{2, 4}), mates.subList(0, 2),
				new HudPack.Card("Olympia", 1, true, 2, 2, 38, false, -1, false, -1),
				new HudPack.Round(4, 3, 0f, false), 11, false, List.of(new int[]{0, 400}), -1, -1, List.of(),
				new float[]{1f, 0.6f, 0.2f, 0.1f, 2}, 2, 1, new float[]{1f, 1f}));
		return out;
	}

	@Test
	void titlesAreExactlyTheHudWideAndMarked() throws Exception
	{
		File dir = new File("build/hud-samples");
		dir.mkdirs();
		for(Map.Entry<String, HudPack.View> e : samples().entrySet())
		{
			Component title = HudPack.layout(e.getValue(), 40);
			// every glyph advance, added up the way the client does it, comes to W
			assertEquals(HudPack.W, advance(title), e.getKey() + ": title width");
			assertEquals(HudPack.HIDDEN, title.color(), e.getKey() + ": the glyphs themselves are hidden");
			for(Component child : title.children())
			{
				ShadowColor c = child.shadowColor();
				assertTrue(c != null && c.alpha() == HudPack.MARK_ALPHA && (c.red() & 3) == 2 && (c.green() & 3) == 1,
						e.getKey() + ": unmarked shadow colour " + c);
				assertNull(child.color(), e.getKey() + ": a colour of its own");
			}
			Files.writeString(new File(dir, e.getKey() + ".json").toPath(), GsonComponentSerializer.gson().serialize(title),
					StandardCharsets.UTF_8);
		}
	}

	@Test
	void marksCarryAnchorAndEffects()
	{
		TextColor c = HudPack.mark(0xFFFFFF, HudPack.C, true, 3, 2);
		assertEquals(4, (c.blue() & 3) | (((c.red() >> 2) & 1) << 2), "anchor");
		assertEquals(1, (c.red() >> 3) & 1, "pulse");
		assertEquals(3, (c.green() >> 2) & 3, "shake");
		assertEquals(2, (c.blue() >> 2) & 3, "interference");
		TextColor s = HudPack.screenMark(9, 2, true);
		assertEquals(7, (s.blue() & 3) | (((s.red() >> 2) & 1) << 2), "whole-screen anchor");
		assertEquals(9, (s.red() >> 4) & 15, "alpha");
		assertEquals(2, (s.green() >> 4) & 3, "beat");
		assertEquals(1, (s.green() >> 6) & 1, "beat only");
		assertEquals(2, s.red() & 3);
		assertEquals(1, s.green() & 3);
		assertEquals(0, (s.green() >> 7) & 1, "no flicker");
		TextColor f = HudPack.screenMark(15, 0, false, true);
		assertEquals(1, (f.green() >> 7) & 1, "flicker");
		assertEquals(15, (f.red() >> 4) & 15, "fire alpha");
		assertEquals(0, (f.green() >> 4) & 7, "fire: no beat");
	}

	@Test
	void fireShowsItsGlyphs() throws Exception
	{
		for(String name : List.of("fire", "lava"))
		{
			String plain = ((TextComponent) HudPack.layout(samples().get(name), 40)).children().stream()
					.map(c -> ((TextComponent) c).content()).reduce("", String::concat);
			assertTrue(plain.indexOf(HudPack.G.cp("FIRE_GLOW")) >= 0, name + ": the glow");
			int frames = 0;
			for(int i = 1; i <= 4; i++)
				if(plain.indexOf(HudPack.G.cp("FIRE_" + i)) >= 0)
					frames++;
			assertEquals(name.equals("lava") ? 3 : 2, frames, name + ": flames");
		}
		String calm = ((TextComponent) HudPack.layout(samples().get("game"), 40)).children().stream()
				.map(c -> ((TextComponent) c).content()).reduce("", String::concat);
		assertTrue(calm.indexOf(HudPack.G.cp("FIRE_GLOW")) < 0, "no fire when not burning");
	}

	/** The title's advance from the glyphs themselves (the pack's own table), independent of the layout's cursor. */
	private static int advance(Component title)
	{
		int x = 0;
		for(Component child : title.children())
			for(int cp : ((TextComponent) child).content().codePoints().toArray())
				x += HudPack.G.advance(cp);
		return x;
	}
}
