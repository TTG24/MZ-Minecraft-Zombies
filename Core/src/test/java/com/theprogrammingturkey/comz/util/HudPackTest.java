package com.theprogrammingturkey.comz.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The no-mod player panel's title: padded to exactly the panel's width (the shader places it by that), and every colour
 * carries the shader's mark. Writes a sample title to build/hud-sample.json for a look in a real client
 * (tools/hud_pack/preview.py puts it on a boss bar in the dev client's world).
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

	@Test
	void titleIsExactlyThePanelWide() throws Exception
	{
		int[] steve = skinFace("steve"), alex = skinFace("alex");
		List<HudPack.Mate> mates = List.of(new HudPack.Mate("sooyummy", 2350, alex, 0), new HudPack.Mate("A_Very_Long_Name1", 120, steve, 1),
				new HudPack.Mate("tzit", 0, alex, 2));
		Component title = HudPack.layout(steve, 12340, 50, 15, 19, mates, 0);

		// every glyph advance, added up the way the client does it, comes to W
		assertEquals(HudPack.W, advance(title));
		for(Component child : title.children())
		{
			var c = child.color();
			assertTrue(c != null && (c.red() & 3) == 2 && (c.green() & 3) == 1 && (c.blue() & 3) == 2, "unmarked colour " + c);
		}
		File out = new File("build/hud-sample.json");
		out.getParentFile().mkdirs();
		Files.writeString(out.toPath(), GsonComponentSerializer.gson().serialize(title), StandardCharsets.UTF_8);
	}

	/** The title's advance from the glyphs themselves, independent of the layout's own cursor (make_hud_pack.py sizes). */
	private static int advance(Component title)
	{
		int x = 0;
		for(Component child : title.children())
			for(int cp : ((TextComponent) child).content().codePoints().toArray())
				x += advanceOf(cp);
		return x;
	}

	private static final int[] ASCII = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
			0, 1, 3, 5, 5, 5, 5, 1, 3, 3, 3, 5, 1, 5, 1, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 1, 1, 4, 5, 4, 5, 6, 5, 5, 5, 5, 5, 5, 5, 5,
			3, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 3, 5, 3, 5, 5, 2, 5, 5, 5, 5, 5, 4, 5, 5, 1, 5, 4, 2, 5, 5, 5, 5, 5,
			5, 5, 3, 5, 5, 5, 5, 5, 5, 3, 1, 3, 6, 0};

	private static int advanceOf(int cp)
	{
		if(cp >= 0xF000 && cp < 0xF008)
			return -(1 << (cp - 0xF000));
		if(cp >= 0xF010 && cp < 0xF018)
			return 1 << (cp - 0xF010);
		if(cp >= 0xE000 && cp < 0xE008)
			return (int) (0.5 + 4 * 1f) + 1; // 4x4 at scale 1
		if(cp >= 0xE010 && cp < 0xE028)
			return 2;
		if(cp == 0xE040)
			return 151;
		if(cp >= 0xE041 && cp < 0xE044)
			return 115;
		if(cp == 0xE050)
			return 3;
		if(cp >= 0xE100 && cp < 0xE300)
			return (int) (0.5 + ASCII[cp & 0x7F] * 2f) + 1;
		if(cp >= 0xE300 && cp < 0xE700)
			return (int) (0.5 + ASCII[cp & 0x7F] * 1f) + 1;
		throw new AssertionError("unknown glyph " + Integer.toHexString(cp));
	}
}
