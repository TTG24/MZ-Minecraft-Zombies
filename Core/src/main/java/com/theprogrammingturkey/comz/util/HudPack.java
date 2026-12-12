package com.theprogrammingturkey.comz.util;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.economy.PointManager;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.plugin.Plugin;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The bottom-right player panel for players WITHOUT the MZ-Movement mod (they get the mod's own panel through
 * {@link HudMessages}): their face, points (with a "+50" as they change) and health bar, and their teammates' faces, names
 * and points above it.
 * <p>
 * It is the title of a pink boss bar, made of the glyphs of the "nomod-hud" resource pack (MZMovementPlugin sends packs
 * named nomod-* only to players without the mod). The pack's text shader moves text in the panel's colours from where the
 * first boss bar's title is drawn (the top middle) to the bottom right corner, and makes the pink bar itself invisible. So
 * it has to be the player's first boss bar: shown before any other, or the others are taken down and put back behind it.
 * <p>
 * Glyphs, their places and sizes come from tools/hud_pack/make_hud_pack.py: keep the numbers here in step with it.
 */
public final class HudPack implements Listener
{
	private static final Key FONT = Key.key("mzhud", "hud");
	/** The panel's width: the title is padded to exactly this, so the shader can place it (make_hud_pack.py W). */
	static final int W = 150;
	private static final int MATE_ROWS = 3;

	// code points (make_hud_pack.py)
	private static final int FACE = 0xE000, MATE_FACE = 0xE010, PLATE = 0xE040, MATE_PLATE = 0xE041, SEGMENT = 0xE050;
	private static final int BIG = 0xE100, BIG_SHADOW = 0xE200, POPUP = 0xE300, MATE_TEXT = 0xE400, NEG = 0xF000, POS = 0xF010;

	/** Widths of the ASCII glyphs at 8 pixels (printed by make_hud_pack.py from the 26.3 ascii.png). */
	private static final int[] ASCII_WIDTH = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
			0, 0, 0, 0, 0, 1, 3, 5, 5, 5, 5, 1, 3, 3, 3, 5, 1, 5, 1, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 1, 1, 4, 5, 4, 5, 6, 5, 5, 5, 5,
			5, 5, 5, 5, 3, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 3, 5, 3, 5, 5, 2, 5, 5, 5, 5, 5, 4, 5, 5, 1, 5, 4, 2, 5,
			5, 5, 5, 5, 5, 5, 3, 5, 5, 5, 5, 5, 5, 3, 1, 3, 6, 0};

	// places (HUD x; the y of each is in the pack)
	private static final int FACE_X = 4, POINTS_X = 42, BAR_X = 42, BAR_SEGMENTS = 24, MATE_PLATE_X = 36, MATE_FACE_X = 41,
			MATE_NAME_X = 52, MATE_POINTS_RIGHT = 146;

	// colours: every one ends in the bits 10/01/10 the shader looks for (see mark)
	private static final TextColor WHITE = mark(0xF2EDE6), SHADOW = mark(0x1A0606), RED = mark(0xC0141A), DARK_RED = mark(0x6A0A0C),
			EMPTY = mark(0x2A0C0C), TRAIL = mark(0xF0B4B0), GAIN = mark(0x7CE05A), LOSS = mark(0xE04040), GREY = mark(0x8A8A8A),
			PLATE_TINT = mark(0xFFFFFF);
	private static final TextColor[] MATE_COLOURS = {mark(0x6FA8FF), mark(0xF2D24B), mark(0x7CE05A)};

	private static final ShadowColor NO_SHADOW = ShadowColor.shadowColor(0);

	/** Players whose client turned down or failed to load the server's packs: they would see boxes, not the panel. */
	private static final Set<UUID> noPack = ConcurrentHashMap.newKeySet();
	private static final Map<UUID, Panel> panels = new HashMap<>();
	private static long tick;

	private HudPack()
	{
	}

	/** One player's panel: its boss bar, and what changes over time. */
	private static final class Panel
	{
		final BossBar bar = BossBar.bossBar(Component.empty(), 0f, BossBar.Color.PINK, BossBar.Overlay.PROGRESS);
		boolean shown;
		Component last;
		int points = Integer.MIN_VALUE;
		int popup;
		long popupUntil;
		int segments = -1;
		int trailFrom;
		long trailUntil;
	}

	public static void start(Plugin plugin)
	{
		Bukkit.getPluginManager().registerEvents(new HudPack(), plugin);
		Bukkit.getScheduler().runTaskTimer(plugin, HudPack::update, 40L, 2L);
	}

	@EventHandler
	public void onPackStatus(PlayerResourcePackStatusEvent event)
	{
		switch(event.getStatus())
		{
			case DECLINED, FAILED_DOWNLOAD, FAILED_RELOAD, INVALID_URL, DISCARDED -> noPack.add(event.getPlayer().getUniqueId());
			case SUCCESSFULLY_LOADED -> {
				// (several packs: one that failed keeps it off)
			}
			default -> {
			}
		}
	}

	@EventHandler
	public void onQuit(PlayerQuitEvent event)
	{
		UUID id = event.getPlayer().getUniqueId();
		noPack.remove(id);
		panels.remove(id);
	}

	private static void update()
	{
		tick += 2;
		for(Player player : Bukkit.getOnlinePlayers())
		{
			Panel panel = panels.get(player.getUniqueId());
			Game game = wants(player) ? GameManager.INSTANCE.getGame(player) : null;
			if(game == null)
			{
				if(panel != null && panel.shown)
				{
					player.hideBossBar(panel.bar);
					panel.shown = false;
					panel.last = null;
					panel.points = Integer.MIN_VALUE;
				}
				continue;
			}
			if(panel == null)
				panels.put(player.getUniqueId(), panel = new Panel());
			Component title = build(player, game, panel);
			if(!title.equals(panel.last))
			{
				panel.bar.name(title);
				panel.last = title;
			}
			if(!panel.shown)
				showFirst(player, panel.bar);
			panel.shown = true;
		}
	}

	/** Is this player in a running game, without the mod, with the server's packs? */
	private static boolean wants(Player player)
	{
		if(com.theprogrammingturkey.comz.util.ModChannels.has(player, HudMessages.CHANNEL) || noPack.contains(player.getUniqueId()))
			return false;
		if(!GameManager.INSTANCE.isPlayerInGame(player))
			return false;
		Game game = GameManager.INSTANCE.getGame(player);
		return game != null && game.getStatus() == Game.GameStatus.INGAME && game.isPlayerPlaying(player);
	}

	/** Shows the bar as the player's first boss bar (the shader only moves the first one's title): any others go behind it. */
	private static void showFirst(Player player, BossBar bar)
	{
		List<BossBar> others = new ArrayList<>();
		for(BossBar b : player.activeBossBars())
			if(b != bar)
				others.add(b);
		for(BossBar b : others)
			player.hideBossBar(b);
		player.showBossBar(bar);
		for(BossBar b : others)
			player.showBossBar(b);
	}

	// ------------------------------------------------------------------ the title

	/** A teammate's row: name, points, face (as {@link Faces#of}), and 0 playing, 1 downed, 2 dead. */
	record Mate(String name, int points, int[] face, int state) {}

	/** Gathers what the panel shows for this player (and moves its popup and health trail on), then lays it out. */
	private static Component build(Player player, Game game, Panel panel)
	{
		int points = PointManager.INSTANCE.getPlayersPoints(player);
		if(panel.points != Integer.MIN_VALUE && points != panel.points)
		{
			// changes close together add up, like a burst of kills
			panel.popup = tick < panel.popupUntil ? panel.popup + points - panel.points : points - panel.points;
			panel.popupUntil = tick + 30;
		}
		panel.points = points;

		var attribute = player.getAttribute(Attribute.MAX_HEALTH);
		double max = attribute != null ? attribute.getValue() : 20;
		int filled = (int) Math.ceil(Math.max(0, Math.min(1, player.getHealth() / max)) * BAR_SEGMENTS);
		if(panel.segments >= 0 && filled < panel.segments)
		{
			panel.trailFrom = Math.max(panel.trailFrom, panel.segments);
			panel.trailUntil = tick + 14;
		}
		if(tick >= panel.trailUntil)
			panel.trailFrom = filled;
		panel.segments = filled;

		List<Mate> mates = new ArrayList<>();
		for(Player mate : game.getPlayersInGame())
			if(!mate.equals(player) && mates.size() < MATE_ROWS)
				mates.add(new Mate(mate.getName(), PointManager.INSTANCE.getPlayersPoints(mate), Faces.of(mate),
						game.isPlayerDeath(mate) ? 2 : game.isPlayerDowned(mate) ? 1 : 0));
		return layout(Faces.of(player), points, tick < panel.popupUntil ? panel.popup : 0, filled, panel.trailFrom, mates, tick);
	}

	/**
	 * The panel as one title: glyphs placed by a cursor moved with the pack's space glyphs, padded to exactly {@link #W}.
	 *
	 * @param popup    the "+50" shown by the points (0: none)
	 * @param segments health bar segments filled (of 24); {@code trail} up to which lost ones still show pale
	 * @param time     ticks, for the low-health beat and a downed teammate's blink
	 */
	static Component layout(int[] face, int points, int popup, int segments, int trail, List<Mate> mates, long time)
	{
		Line line = new Line();
		// the plate, behind everything
		line.glyph(PLATE, W + 1, PLATE_TINT);
		line.moveTo(0);

		// the face: 8 rows of 4x4 pixels, then the hat layer over it
		for(int layer = 0; layer < 2; layer++)
			for(int r = 0; r < 8; r++)
			{
				line.moveTo(FACE_X);
				for(int c = 0; c < 8; c++)
				{
					int argb = face[layer * 64 + r * 8 + c];
					if((argb >>> 24) < 128)
					{
						line.space(4);
						continue;
					}
					line.glyph(FACE + r, 5, mark(argb & 0xFFFFFF));
					line.space(-1);
				}
			}

		// points, with a shadow, and what they just changed by
		String digits = Integer.toString(points);
		line.moveTo(POINTS_X + 1);
		line.text(BIG_SHADOW, digits, 2, SHADOW);
		line.moveTo(POINTS_X);
		int end = line.text(BIG, digits, 2, WHITE);
		if(popup != 0)
		{
			line.moveTo(end + 5);
			line.text(POPUP, (popup > 0 ? "+" : "") + popup, 1, popup > 0 ? GAIN : LOSS);
		}

		// health: lost segments show pale for a moment; at a third or less it beats
		boolean low = segments <= BAR_SEGMENTS / 3;
		TextColor fill = low && (time / 8) % 2 == 0 ? DARK_RED : RED;
		line.moveTo(BAR_X);
		for(int i = 0; i < BAR_SEGMENTS; i++)
			line.glyph(SEGMENT, 3, i < segments ? fill : i < trail ? TRAIL : EMPTY);

		// teammates, bottom up
		for(int slot = 0; slot < mates.size() && slot < MATE_ROWS; slot++)
		{
			Mate mate = mates.get(slot);
			line.moveTo(MATE_PLATE_X);
			line.glyph(MATE_PLATE + slot, W - MATE_PLATE_X + 1, PLATE_TINT);
			for(int r = 0; r < 8; r++)
			{
				line.moveTo(MATE_FACE_X);
				for(int c = 0; c < 8; c++)
				{
					int hat = mate.face()[64 + r * 8 + c];
					int argb = (hat >>> 24) >= 128 ? hat : mate.face()[r * 8 + c];
					line.glyph(MATE_FACE + 8 * slot + r, 2, mark(argb & 0xFFFFFF));
					line.space(-1);
				}
			}
			TextColor colour = MATE_COLOURS[slot % MATE_COLOURS.length];
			TextColor nameColour = mate.state() == 2 ? GREY : mate.state() == 1 ? ((time / 6) % 2 == 0 ? LOSS : DARK_RED) : colour;
			String p = Integer.toString(mate.points());
			int pointsX = MATE_POINTS_RIGHT - width(p, 1);
			// the name, cut short before the points
			String name = mate.name();
			while(!name.isEmpty() && MATE_NAME_X + width(name, 1) > pointsX - 4)
				name = name.substring(0, name.length() - 1);
			int base = MATE_TEXT + 0x100 * slot;
			line.moveTo(MATE_NAME_X);
			line.text(base, name, 1, nameColour);
			line.moveTo(pointsX);
			line.text(base, p, 1, mate.state() == 2 ? GREY : WHITE);
		}

		line.moveTo(W);
		return line.done();
	}

	/** How wide a string of ASCII glyphs drawn at this scale (1 or 2) is: each glyph's width scaled, plus 1. */
	static int width(String s, int scale)
	{
		int w = 0;
		for(int i = 0; i < s.length(); i++)
		{
			char ch = s.charAt(i);
			w += (ch < ASCII_WIDTH.length ? ASCII_WIDTH[ch] : 5) * scale + 1;
		}
		return w;
	}

	/** The colour, its red, green and blue made to end in the bits 10, 01, 10: the shader's sign for "panel". */
	static TextColor mark(int rgb)
	{
		int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
		return TextColor.color((r & ~3) | 2, (g & ~3) | 1, (b & ~3) | 2);
	}

	/** Builds the title: glyphs of one colour run together into one component; spaces go in whatever run is open. */
	static final class Line
	{
		private final TextComponent.Builder root = Component.text().font(FONT).shadowColor(NO_SHADOW);
		private final StringBuilder run = new StringBuilder();
		private TextColor runColour;
		int x;

		void glyph(int codepoint, int advance, TextColor colour)
		{
			if(colour != runColour && !run.isEmpty())
				flush();
			runColour = colour;
			run.appendCodePoint(codepoint);
			x += advance;
		}

		/** ASCII text with one of the pack's ASCII glyph sets; returns where it ends. */
		int text(int base, String s, int scale, TextColor colour)
		{
			for(int i = 0; i < s.length(); i++)
			{
				char ch = s.charAt(i);
				if(ch <= 0x20 || ch >= 0x7F)
					continue;
				glyph(base + ch, ASCII_WIDTH[ch] * scale + 1, colour);
			}
			return x;
		}

		void moveTo(int target)
		{
			space(target - x);
		}

		void space(int n)
		{
			int base = n < 0 ? NEG : POS;
			int left = Math.abs(n);
			for(int i = 7; i >= 0; i--)
				while(left >= (1 << i))
				{
					run.appendCodePoint(base + i);
					left -= 1 << i;
				}
			x += n;
		}

		private void flush()
		{
			if(run.isEmpty())
				return;
			root.append(Component.text(run.toString(), runColour != null ? runColour : PLATE_TINT));
			run.setLength(0);
		}

		Component done()
		{
			flush();
			return root.build();
		}
	}

	// ------------------------------------------------------------------ faces

	/** Players' faces from their skins: 64 face then 64 hat-layer pixels (ARGB), fetched once per skin. */
	static final class Faces
	{
		private static final Map<String, int[]> BY_SKIN = new ConcurrentHashMap<>();
		private static final Set<String> FETCHING = ConcurrentHashMap.newKeySet();
		private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
		/** Until the skin is in: a plain grey face. */
		private static final int[] PLACEHOLDER = new int[128];

		static
		{
			for(int i = 0; i < 64; i++)
				PLACEHOLDER[i] = 0xFF5A5A5A;
		}

		static int[] of(Player player)
		{
			java.net.URL skin;
			try
			{
				skin = player.getPlayerProfile().getTextures().getSkin();
			}
			catch(RuntimeException e)
			{
				skin = null;
			}
			if(skin == null)
				return PLACEHOLDER;
			String url = skin.toString();
			int[] face = BY_SKIN.get(url);
			if(face != null)
				return face;
			if(FETCHING.add(url))
				HTTP.sendAsync(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).build(), HttpResponse.BodyHandlers.ofByteArray())
						.thenAccept(r ->
						{
							try
							{
								BufferedImage img = ImageIO.read(new ByteArrayInputStream(r.body()));
								BY_SKIN.put(url, img != null ? read(img) : PLACEHOLDER);
							}
							catch(Exception e)
							{
								BY_SKIN.put(url, PLACEHOLDER); // (not asked for again every 2 ticks)
								COMZombies.log.warning("[HudPack] Could not read the skin " + url + ": " + e);
							}
						})
						.whenComplete((r, t) ->
						{
							if(t != null)
								BY_SKIN.putIfAbsent(url, PLACEHOLDER); // (the download failed: a grey face, not a new request every 2 ticks)
							FETCHING.remove(url);
						});
			return PLACEHOLDER;
		}

		/** The face (8..15, 8..15) and the hat layer over it (40..47, 8..15) of a skin. */
		static int[] read(BufferedImage skin)
		{
			int[] out = new int[128];
			for(int r = 0; r < 8; r++)
				for(int c = 0; c < 8; c++)
				{
					out[r * 8 + c] = skin.getRGB(8 + c, 8 + r) | 0xFF000000;
					out[64 + r * 8 + c] = skin.getWidth() >= 48 ? skin.getRGB(40 + c, 8 + r) : 0;
				}
			return out;
		}
	}
}
