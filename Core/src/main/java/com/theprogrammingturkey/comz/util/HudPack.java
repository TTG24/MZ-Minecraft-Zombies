package com.theprogrammingturkey.comz.util;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.economy.PointManager;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.GameManager;
import com.theprogrammingturkey.comz.game.features.PerkType;
import com.theprogrammingturkey.comz.game.managers.PlayerWeaponManager;
import com.theprogrammingturkey.comz.game.weapons.GunInstance;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.scoreboard.Scoreboard;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The zombies game HUD for players WITHOUT the MZ-Movement mod, made to look as much like the mod's own HUD as the server
 * can (players with the mod get theirs through {@link HudMessages} and the mod's other channels):
 * <ul>
 * <li>bottom-right: their face, points (with "+50"s floating up off them), health bar (a pale trail on a hit, beating when
 * low), the face getting bloodier as they are hurt with fresh blood on each hit; above it the weapon in hand (its name, the
 * clip big and the reserve small, the clip's rounds, the reload's progress), and above that the teammates' faces, names
 * and points</li>
 * <li>bottom-left, in one row under the chat: the round as red tally marks (a number past 10; round 1 big in the middle
 * first; the old round blinking out between rounds), the zombies left, the perks as tiles (the new one's name over them)</li>
 * <li>bottom-middle (above the hotbar): the power-ups running, with the time they have left</li>
 * <li>top-left: a teleporter link's countdown; under the crosshair: RELOAD / LOW AMMO / NO AMMO</li>
 * <li>the whole screen: blood creeping in from the edges as health drops, throbbing with a heartbeat when low; a red flash
 * on a hit; the HUD shakes when hit and breaks into wavering bands when low on health; flames creeping in from the edges
 * while burning (fire, lava, a magma block), fuller in lava</li>
 * </ul>
 * The mod's HUD sway with the view, its 3D portrait, its chat cards and its weapons-only scroll wheel cannot be done from
 * the server, and the vanilla hotbar, hearts and chat stay (a resource pack cannot hide them only during a game).
 * <p>
 * It is the title of a pink boss bar, made of the glyphs of the "nomod-hud" resource pack (MZMovementPlugin sends packs
 * named nomod-* only to players without the mod; tools/hud_pack/make_hud_pack.py makes it). The pack's text shader moves
 * every glyph of the title whose shadow colour carries the HUD's mark ({@link #MARK_ALPHA}) to its place on the screen, by
 * the anchor and effects written into the colour's low bits ({@link #mark}). It only looks at the first boss bar's title, so this bar is always
 * shown before any other. These players also get a scoreboard without the sidebar (the HUD shows all of it), no "Round N"
 * titles and no power-up boss bars.
 * <p>
 * The glyphs' code points and advances come from hud_glyphs.json, which make_hud_pack.py writes into the plugin's
 * resources; the places and sizes marked (pack) must match make_hud_pack.py.
 */
public final class HudPack implements Listener
{
	private static final Key FONT = Key.key("mzhud", "hud");
	static final Glyphs G = Glyphs.load();
	/** The title's width: it is padded to exactly this, so the shader knows where it is drawn (pack). */
	static final int W = G.width;

	// anchors (pack)
	static final int BR = 0, BL = 1, BC = 2, TL = 3, C = 4, FS = 7;
	private static final int MID = W / 2;

	// places (HUD x; the y of each is in the pack)
	private static final int MATE_ROWS = 7;
	private static final int FACE_X = 4, POINTS_X = 42, BAR_X = 42, BAR_SEGMENTS = 24, MATE_PLATE_X = 36, MATE_FACE_X = 41,
			MATE_NAME_X = 52, MATE_POINTS_RIGHT = 146, BLOOD_X = 2, SPLAT_X = 4;
	private static final int PERK = 18, PERK_GAP = 4, LINK_X = 8, POWER = 26, POWER_GAP = 6, POWER_SEGMENTS = 13;
	private static final int MARK_GAP = 5, MARK_W = 2, GROUP_GAP = 9, GROUP_W = 4 * MARK_GAP + MARK_W, TALLY_MAX = 10;
	private static final int BAR_MAX_W = 118, ROUND_PIECES = 24;

	// colours (the mod's)
	private static final int WHITE = 0xF2EDE6, SHADOW = 0x1A0606, RED = 0xC0141A, DARK_RED = 0x6A0A0C, EMPTY = 0x2A0C0C,
			TRAIL = 0xF0B4B0, GAIN = 0x7CE05A, LOSS = 0xE04040, GREY = 0x8A8A8A, PLATE = 0xFFFFFF, MARK_RED = 0xA80F0F,
			DARK = 0x3A0000, DIM = 0x9A8A8A, LOW = 0xE23B30, AMBER = 0xF2D16B, SPENT = 0x2A1616, PAP_A = 0x7FB2FF,
			PAP_B = 0xD08CFF, LINK = 0x6FE3E3, SPACED_SHADOW = 0x100000, RELOAD_FILL = 0xE03020, POWER_FILL = 0xD02018,
			POWER_EMPTY = 0x3A0A08;
	private static final int[] MATE_COLOURS = {0x6FA8FF, 0xF2D16B, 0x7FD37F, 0xD98CFF, 0xFF9C5A, 0x6FE3E3, 0xFF7FA8};
	/** The perks as the mod knows them (PerkType order), and each one's colour. */
	static final String[] PERKS = {"Juggernog", "Speed Cola", "Quick Revive", "Double Tap", "Stamina Up", "PHD Flopper",
			"Deadshot Daiquiri", "Mule Kick", "Electric Cherry"};
	private static final int[] PERK_COLOURS = {0xD8302A, 0x3DCB55, 0x5FC2F0, 0xF0A030, 0xF2D94A, 0x9A5CE8, 0x8FA3B5, 0x8DB04A,
			0x4A8CFF};

	// times (ticks)
	private static final int POPUP_TIME = 23, POPUP_STEPS = 6, TRAIL_HOLD = 9, HIT_SHAKE = 9, HIT_EDGE = 14, HIT_FLASH = 5,
			SHOT_FLASH = 3, PERK_POP = 5, PERK_NAME = 70, ZOMBIES_FLASH = 7;
	/**
	 * The fire on the screen's edges (PlayerHud.renderFire): it holds this long after a burn while the player is still
	 * burning (on fire, in lava, on a magma block: burning damage comes once a second on fire), then fades out over
	 * FIRE_FADE; a new moment of the flames every FIRE_FRAME.
	 */
	private static final int FIRE_HOLD = 42, FIRE_FADE = 27, FIRE_FRAME = 2, FIRE_FRAMES = 4;
	private static final float LOW_HEALTH = 0.45f;
	private static final long NEVER = Long.MIN_VALUE / 4;

	/**
	 * What tells the HUD's glyphs from all other text (pack). They are drawn by their shadows, in a shadow colour with
	 * exactly this alpha: a name's own letters are always solid (255), and so are the shadows Minecraft gives them, so no
	 * name can match it, whatever its colours. (Up to 1.14.30 the mark was in the text's colour alone, and one letter in
	 * sixteen or so of a colour-gradient name in the tab list was taken for the HUD's.)
	 */
	static final int MARK_ALPHA = 253;
	/** The colour of the glyphs themselves, which the shader leaves out where the HUD's title is (pack). */
	static final TextColor HIDDEN = TextColor.color(0x4D5A01);

	/** Players whose client turned down or failed to load the server's packs: they would see boxes, not the HUD. */
	private static final Set<UUID> noPack = ConcurrentHashMap.newKeySet();
	private static final Map<UUID, Panel> panels = new HashMap<>();
	private static final Random RANDOM = new Random();
	private static long tick;

	private HudPack()
	{
	}

	/** One player's HUD: its boss bar, and what changes over time. */
	private static final class Panel
	{
		final BossBar bar = BossBar.bossBar(Component.empty(), 0f, BossBar.Color.PINK, BossBar.Overlay.PROGRESS);
		boolean shown;
		Component last;
		// points
		int points = Integer.MIN_VALUE;
		final List<long[]> popups = new ArrayList<>();      // {amount, since}
		// health
		double lastHealth = -1;
		long hitAt = NEVER;
		float hitSize;
		int segments = -1, trailFrom;
		long trailUntil;
		final List<long[]> splats = new ArrayList<>();      // {variant, since}
		// weapon
		int cardSlot = -1;
		String cardName = "";
		int lastClip = -1, spentRound = -1;
		long shotAt = NEVER;
		// round
		int round, previous;
		long roundAt = NEVER;
		boolean intro, ended;
		int zombies = -1;
		long zombiesAt = NEVER;
		final Map<Integer, Long> perkSince = new LinkedHashMap<>();
		// burning: the last burn, whether it was lava, how much of the fire (0..1) and of the lava's extra shows, and
		// whether the last hit was a burn (it does not flash the blood on the edges)
		long burnAt = NEVER;
		boolean burnLava, hitBurn;
		float fire, lava;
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
			default -> {
				// (several packs: one that failed keeps it off)
			}
		}
	}

	/** Burnt (in fire, on fire, lava, a magma block): the fire on the screen's edges of a player who sees the HUD. */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onDamage(EntityDamageEvent event)
	{
		if(!(event.getEntity() instanceof Player player))
			return;
		switch(event.getCause())
		{
			case FIRE, FIRE_TICK, LAVA, HOT_FLOOR, CAMPFIRE -> {
				Panel panel = panels.get(player.getUniqueId());
				if(panel != null)
				{
					panel.burnAt = tick;
					panel.burnLava = event.getCause() == EntityDamageEvent.DamageCause.LAVA || player.isInLava();
				}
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

	/** Does this player see the HUD: in a running game, playing, without the mod, with the server's packs? */
	public static boolean covers(Player player)
	{
		if(ModChannels.has(player, HudMessages.CHANNEL) || noPack.contains(player.getUniqueId()))
			return false;
		if(!GameManager.INSTANCE.isPlayerInGame(player))
			return false;
		Game game = GameManager.INSTANCE.getGame(player);
		return game != null && game.getStatus() == Game.GameStatus.INGAME && game.isPlayerPlaying(player);
	}

	private static void update()
	{
		tick += 2;
		for(Player player : Bukkit.getOnlinePlayers())
		{
			Panel panel = panels.get(player.getUniqueId());
			boolean covered = covers(player);
			Game game = covered ? GameManager.INSTANCE.getGame(player) : null;
			if(game == null)
			{
				if(panel != null && panel.shown)
				{
					player.hideBossBar(panel.bar);
					panel.shown = false;
					panel.last = null;
					switchBoard(player);
					panels.remove(player.getUniqueId());
				}
				continue;
			}
			if(panel == null)
				panels.put(player.getUniqueId(), panel = new Panel());
			Component title;
			try
			{
				title = layout(view(player, game, panel), tick);
			}
			catch(RuntimeException e)
			{
				COMZombies.log.warning("[HudPack] Could not build the HUD for " + player.getName() + ": " + e);
				continue;
			}
			if(!title.equals(panel.last))
			{
				panel.bar.name(title);
				panel.last = title;
			}
			if(!panel.shown)
			{
				showFirst(player, panel.bar);
				switchBoard(player);
			}
			panel.shown = true;
		}
	}

	/** The player's game board, with the sidebar or without it (as they see the HUD or not), if they have one of the game's. */
	private static void switchBoard(Player player)
	{
		Game game = GameManager.INSTANCE.getGame(player);
		if(game == null || game.scoreboard == null)
			return;
		Scoreboard now = player.getScoreboard();
		if(game.scoreboard.owns(now))
		{
			Scoreboard want = game.scoreboard.boardFor(player);
			if(want != now)
				player.setScoreboard(want);
		}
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

	// ------------------------------------------------------------------ what the HUD shows

	/** A teammate's row: name, points, face (as {@link Faces#of}), and 0 playing, 1 downed, 2 dead. */
	record Mate(String name, int points, int[] face, int state) {}

	/** The weapon in hand: its name, and for a gun the clip, its size, the reserve, Pack-a-Punched, the reload's progress (-1 none). */
	record Card(String name, int count, boolean gun, int clip, int clipSize, int reserve, boolean pap, float reload, boolean shot,
				int spentRound) {}

	/** The round tally: the round, how many of its marks are new, how white they still are (0..1), big in the middle or not. */
	record Round(int round, int previous, float fresh, boolean intro) {}

	/** Everything the HUD shows at one moment. */
	record View(int[] face, boolean faceHit, int points, List<int[]> popups, int segments, int trail, boolean healthFlash, float hurt,
				List<int[]> splats, List<Mate> mates, Card card, Round round, int zombies, boolean zombiesFlash, List<int[]> perks,
				int newestPerk, int linkSeconds, List<float[]> powerUps, float[] edges, int shake, int noise, float[] fire) {}

	/** Gathers what the HUD shows for this player now, and moves its own animations on (popups, health trail, blood). */
	private static View view(Player player, Game game, Panel p)
	{
		// points, and what they changed by: each change floats up on its own
		int points = PointManager.INSTANCE.getPlayersPoints(player);
		if(p.points != Integer.MIN_VALUE && points != p.points)
		{
			p.popups.add(new long[]{points - p.points, tick});
			while(p.popups.size() > 4)
				p.popups.remove(0);
		}
		p.points = points;
		p.popups.removeIf(pop -> tick - pop[1] >= POPUP_TIME);
		List<int[]> popups = new ArrayList<>();
		for(long[] pop : p.popups)
			popups.add(new int[]{(int) pop[0], (int) (tick - pop[1])});

		// health: a hit (how big), the pale trail, the blood
		var attribute = player.getAttribute(Attribute.MAX_HEALTH);
		double max = attribute != null ? attribute.getValue() : 20;
		double health = player.getHealth();
		if(p.lastHealth >= 0 && health < p.lastHealth - 0.01)
		{
			float size = (float) ((p.lastHealth - health) / max);
			long since = tick - p.hitAt;
			p.hitSize = Math.min(1f, since < HIT_SHAKE ? p.hitSize * (1 - since / (float) HIT_SHAKE) + size : size);
			p.hitAt = tick;
			p.hitBurn = tick - p.burnAt <= 2;
			for(int i = 0, n = size > 0.2f ? 2 : 1; i < n; i++)
				p.splats.add(new long[]{RANDOM.nextInt(6), tick});
			while(p.splats.size() > 4)
				p.splats.remove(0);
		}
		p.lastHealth = health;
		float fraction = (float) Math.max(0, Math.min(1, health / max));
		boolean downed = game.isPlayerDowned(player);
		float hurt = Math.max(1 - fraction, downed ? 0.75f : 0f);
		int filled = (int) Math.ceil(fraction * BAR_SEGMENTS);
		if(p.segments >= 0 && filled < p.segments)
		{
			p.trailFrom = Math.max(p.trailFrom, p.segments);
			p.trailUntil = tick + TRAIL_HOLD;
		}
		if(tick >= p.trailUntil)
			p.trailFrom = Math.max(filled, p.trailFrom - 1);     // the trail drains, a segment at a time
		p.segments = filled;
		// healed up: the blood dries away quicker
		long splatLife = hurt < 0.1f ? 100 : 240;
		p.splats.removeIf(s -> tick - s[1] > splatLife);
		List<int[]> splats = new ArrayList<>();
		for(long[] s : p.splats)
			splats.add(new int[]{(int) s[0], (int) (tick - s[1])});

		long sinceHit = tick - p.hitAt;
		int shake = 0;
		if(sinceHit < HIT_SHAKE)
		{
			float fade = (1 - sinceHit / (float) HIT_SHAKE);
			shake = Math.max(1, Math.round(3 * fade * fade * (0.3f + 0.7f * Math.min(1, p.hitSize * 3))));
		}
		float low = Math.max(smooth(0, 1, 1 - Math.min(1, fraction / LOW_HEALTH)), downed ? 0.8f : 0f);
		int noise = low < 0.05f ? 0 : Math.max(1, Math.round(low * 3));

		List<Mate> mates = new ArrayList<>();
		for(Player mate : game.getPlayersInGame())
			if(!mate.equals(player) && mates.size() < MATE_ROWS)
				mates.add(new Mate(mate.getName(), PointManager.INSTANCE.getPlayersPoints(mate), Faces.of(mate),
						game.isPlayerDeath(mate) ? 2 : game.isPlayerDowned(mate) ? 1 : 0));

		return new View(Faces.of(player), sinceHit < HIT_FLASH, points, popups, filled, p.trailFrom, sinceHit < 2, hurt, splats, mates,
				card(player, game, p), round(game, p), zombies(game, p), tick - p.zombiesAt < ZOMBIES_FLASH, perks(player, game, p),
				newestPerk(p), game.scoreboard.linkSeconds(), powerUps(game), edges(hurt, p.hitBurn ? HIT_EDGE : sinceHit, p.hitSize), shake, noise,
				fire(player, p));
	}

	/**
	 * The fire on the screen's edges (PlayerHud.animateFire): {how strongly it shows 0..1, how much of the lava's extra
	 * 0..1}. Full at a burn; held while the player is still burning and burns keep coming; else fading out.
	 */
	private static float[] fire(Player player, Panel p)
	{
		long since = tick - p.burnAt;
		boolean burning = since < 6 || (since < FIRE_HOLD && (player.getFireTicks() > 0 || player.isInLava()
				|| (player.isOnGround() && !player.isSneaking()
				&& player.getLocation().subtract(0, 0.2, 0).getBlock().getType() == Material.MAGMA_BLOCK)));
		p.fire = burning ? 1 : Math.max(0, p.fire - 2f / FIRE_FADE);
		float lava = p.burnLava && p.fire > 0 ? 1 : 0;
		p.lava = lava > p.lava ? lava : Math.max(0, p.lava - 2f / 30);
		// fire 0.75, lava all of it
		return new float[]{p.fire * (0.75f + 0.25f * p.lava), p.lava};
	}

	/** The weapon in hand, or null (nothing, or a perk). */
	private static Card card(Player player, Game game, Panel p)
	{
		int slot = player.getInventory().getHeldItemSlot();
		PlayerWeaponManager weapons = game.getPlayersWeapons(player);
		GunInstance gun = weapons != null ? weapons.getGun(slot) : null;
		if(gun != null)
		{
			String name = gun.getType().getName();
			int clip = gun.getClip();
			if(slot != p.cardSlot || !name.equals(p.cardName))
			{
				p.cardSlot = slot;
				p.cardName = name;
				p.lastClip = clip;
				p.spentRound = -1;
			}
			else if(clip < p.lastClip && !gun.isReloading())
			{
				p.shotAt = tick;
				p.spentRound = clip;
			}
			p.lastClip = clip;
			return new Card(name, 1, true, clip, gun.getClipSize(), gun.getReserve(), gun.isPackOfPunched(),
					gun.isReloading() ? gun.reloadProgress() : -1, tick - p.shotAt <= SHOT_FLASH, tick - p.shotAt < 6 ? p.spentRound : -1);
		}
		p.cardSlot = -1;
		p.cardName = "";
		ItemStack item = player.getInventory().getItemInMainHand();
		if(item.getType().isAir())
			return null;
		ItemMeta meta = item.getItemMeta();
		String name = meta != null && meta.hasDisplayName() && meta.displayName() != null
				? PlainTextComponentSerializer.plainText().serialize(meta.displayName()) : prettyName(item);
		if(perkIndex(name) >= 0)
			return null;
		return new Card(name, item.getAmount(), false, 0, 0, 0, false, -1, false, -1);
	}

	private static String prettyName(ItemStack item)
	{
		String raw = item.getType().name().toLowerCase().replace('_', ' ');
		return raw.isEmpty() ? "" : Character.toUpperCase(raw.charAt(0)) + raw.substring(1);
	}

	private static int perkIndex(String name)
	{
		String plain = name == null ? "" : name.trim();
		for(int i = 0; i < PERKS.length; i++)
			if(PERKS[i].equalsIgnoreCase(plain))
				return i;
		return -1;
	}

	/** The round tally's state, moved on the way the mod's RoundHud does it; null when nothing is to be drawn. */
	private static Round round(Game game, Panel p)
	{
		int r = game.getWave();
		if(game.changingRound && r > 1)
			r = -(r - 1);                                        // between rounds: the old one has ended
		if(r < 0)
		{
			if(!p.ended)
			{
				boolean wasShown = p.round == -r;
				p.ended = true;
				p.round = -r;
				p.previous = p.round;
				p.intro = false;
				p.roundAt = wasShown ? tick : NEVER;
			}
		}
		else if(r != p.round || p.ended)
		{
			p.previous = r >= p.round ? p.round : 0;
			p.round = r;
			p.ended = false;
			p.roundAt = tick;
			p.intro = r == 1;
		}
		if(p.round <= 0)
			return null;
		float since = (tick - p.roundAt) / 20f;
		if(p.ended)
		{
			// blinks on and off for five seconds, the last "on" stays a second, then gone until the next round
			if(p.roundAt == NEVER || since >= 6 || (since < 5 && ((int) (since * 4)) % 2 == 1))
				return null;
			return new Round(p.round, p.round, 0, false);
		}
		boolean introPhase = p.intro && since < 3.1f;
		float age = since - (p.intro ? 3.1f : 0);
		float fresh = introPhase ? 1 : Math.max(0, Math.min(1, 1 - (age - 1.25f) / 1.25f));
		return new Round(p.round, p.previous, fresh, introPhase);
	}

	/** The zombies still to kill (and when that last changed, for its flash). */
	private static int zombies(Game game, Panel p)
	{
		int left = game.scoreboard.zombiesLeft();
		if(left != p.zombies)
		{
			if(p.zombies >= 0)
				p.zombiesAt = tick;
			p.zombies = left;
		}
		return left;
	}

	/** The perks held, in order: {index into PERKS, ticks since it was first seen}. */
	private static List<int[]> perks(Player player, Game game, Panel p)
	{
		List<int[]> out = new ArrayList<>();
		List<Integer> held = new ArrayList<>();
		for(PerkType type : game.perkManager.getPlayersPerks(player))
			if(type.ordinal() < PERKS.length)
				held.add(type.ordinal());
		p.perkSince.keySet().removeIf(i -> !held.contains(i));
		for(int i : held)
			out.add(new int[]{i, (int) (tick - p.perkSince.computeIfAbsent(i, k -> tick))});
		return out;
	}

	/** The newest perk, while its name shows beside the row; -1 none. */
	private static int newestPerk(Panel p)
	{
		int newest = -1;
		long at = NEVER;
		for(Map.Entry<Integer, Long> e : p.perkSince.entrySet())
			if(e.getValue() >= at)
			{
				at = e.getValue();
				newest = e.getKey();
			}
		return newest >= 0 && tick - at < PERK_NAME ? newest : -1;
	}

	/** The power-ups running: {id, seconds left, fraction left}. */
	private static List<float[]> powerUps(Game game)
	{
		long now = Bukkit.getCurrentTick();
		List<float[]> out = new ArrayList<>();
		for(long[] r : PowerUpHud.running(game))
			out.add(new float[]{r[0], (r[1] - now) / 20f, Math.max(0, Math.min(1, (r[1] - now) / (float) Math.max(1, r[2])))});
		return out;
	}

	/**
	 * The blood at the screen's edges (PlayerHud.renderEdges): {rim alpha, deep alpha, beat-only darkening alpha, red wash
	 * alpha, heartbeat level 0..3}.
	 */
	private static float[] edges(float hurt, long sinceHit, float hitSize)
	{
		float hit = sinceHit >= HIT_EDGE ? 0 : (1 - sinceHit / (float) HIT_EDGE) * (1 - sinceHit / (float) HIT_EDGE);
		float big = Math.min(1, 0.4f + hitSize * 4);
		float health = 1 - hurt;
		int beat = health >= LOW_HEALTH ? 0 : 1 + Math.min(2, (int) ((1 - health / LOW_HEALTH) * 3));
		float rim = Math.max(smooth(0.12f, 0.45f, hurt), hit * big * 0.9f);
		float deep = Math.max(smooth(0.45f, 0.85f, hurt), hit * Math.max(0, Math.min(1, hitSize * 3 - 0.3f)) * 0.8f);
		float darken = beat > 0 ? 0.35f * (0.4f + 0.6f * smooth(0.55f, 1.0f, hurt)) : 0;
		return new float[]{Math.min(1, rim), Math.min(1, deep), darken, hit * big * 0.16f, beat};
	}

	// ------------------------------------------------------------------ the title

	/** The whole HUD as one title: glyphs placed by a cursor moved with the pack's space glyphs, padded to exactly {@link #W}. */
	static Component layout(View v, long time)
	{
		Line line = new Line(v.shake(), v.noise());

		// the whole screen first, under everything else
		float[] e = v.edges();
		line.screen("WASH", e[3], 0, false);
		line.screen("EDGES_1", e[0], (int) e[4], false);
		line.screen("EDGES_2", e[1], (int) e[4], false);
		line.screen("EDGES_2", e[2], (int) e[4], true);
		fire(line, v.fire(), time);

		panel(line, v, time);
		if(v.card() != null)
			card(line, v.card(), time);
		mates(line, v.mates(), time);
		corner(line, v, time);
		if(v.linkSeconds() >= 0)
			link(line, v.linkSeconds(), time);
		powerUps(line, v.powerUps(), time);

		line.moveTo(W);
		return line.done();
	}

	/**
	 * Burning (PlayerHud.renderFire): the heat glow, then the flames: this moment of them and the next one half over it
	 * (the next update shows that one in full, so they run on without a jump); in lava a third, later one to thicken them.
	 * The shader flickers them.
	 */
	private static void fire(Line line, float[] fire, long time)
	{
		float a = fire[0], lava = fire[1];
		if(a <= 0.03f)
			return;
		line.screen("FIRE_GLOW", a * (0.5f + 0.35f * lava), 0, false, true);
		int frame = (int) ((time / FIRE_FRAME) % FIRE_FRAMES);
		line.screen("FIRE_" + (frame + 1), a, 0, false, true);
		line.screen("FIRE_" + ((frame + 1) % FIRE_FRAMES + 1), a * 0.5f, 0, false, true);
		if(lava > 0.03f)
			line.screen("FIRE_" + ((frame + 2) % FIRE_FRAMES + 1), a * lava * 0.6f, 0, false, true);
	}

	/** Bottom-right: the plate, the face (bloodier as hurt), points with their popups, the health bar. */
	private static void panel(Line line, View v, long time)
	{
		line.moveTo(0);
		line.glyph("PLATE", line.c(PLATE, BR));

		// the face: 8 rows of 4x4 pixels, then the hat layer over it; red for a moment when hit
		for(int layer = 0; layer < 2; layer++)
			for(int r = 0; r < 8; r++)
			{
				line.moveTo(FACE_X);
				for(int col = 0; col < 8; col++)
				{
					int argb = v.face()[layer * 64 + r * 8 + col];
					if((argb >>> 24) < 128)
					{
						line.space(4);
						continue;
					}
					int rgb = argb & 0xFFFFFF;
					line.glyph("FACE_" + r, line.c(v.faceHit() ? mix(rgb, 0xE03020, 0.55f) : rgb, BR));
					line.space(-1);
				}
			}
		// blood over it, more the more hurt (PlayerHud's stages), and fresh blood from the last hits, drying darker
		float[] stages = {smooth(0.12f, 0.28f, v.hurt()), smooth(0.38f, 0.55f, v.hurt()), smooth(0.62f, 0.8f, v.hurt())};
		for(int i = 0; i < 3; i++)
			if(stages[i] > 0.5f)
			{
				line.moveTo(BLOOD_X);
				line.glyph("BLOOD_" + (i + 1), line.c(PLATE, BR));
			}
		for(int[] s : v.splats())
		{
			float dry = Math.min(1, s[1] / 100f);
			line.moveTo(SPLAT_X);
			line.glyph("SPLAT_" + s[0], line.c(mix(0xFFFFFF, 0x6A6A6A, dry), BR));
		}

		// points, with a shadow, and what they just changed by, each floating up and away
		String digits = Integer.toString(v.points());
		line.moveTo(POINTS_X + 1);
		line.text("BIG_SHADOW", digits, 0, line.c(SHADOW, BR));
		line.moveTo(POINTS_X);
		int end = line.text("BIG", digits, 0, line.c(WHITE, BR));
		for(int[] pop : v.popups())
		{
			int step = Math.min(POPUP_STEPS - 1, pop[1] * POPUP_STEPS / POPUP_TIME);
			float fade = pop[1] / (float) POPUP_TIME;
			int colour = mix(pop[0] > 0 ? GAIN : LOSS, 0x1A1010, fade * fade);
			line.moveTo(end + 5 - step);
			line.text("POPUP_" + step, (pop[0] > 0 ? "+" : "") + pop[0], 0, line.c(colour, BR));
		}

		// health: lost segments show pale for a moment; white on a hit; at a third or less it beats
		boolean low = v.segments() <= BAR_SEGMENTS / 3;
		int fill = v.healthFlash() ? 0xFFFFFF : low && (time / 8) % 2 == 0 ? DARK_RED : RED;
		line.moveTo(BAR_X);
		for(int i = 0; i < BAR_SEGMENTS; i++)
			line.glyph("SEGMENT", line.c(i < v.segments() ? fill : i < v.trail() ? TRAIL : EMPTY, BR));
	}

	/** Teammates, bottom up above the weapon card. */
	private static void mates(Line line, List<Mate> mates, long time)
	{
		for(int slot = 0; slot < mates.size() && slot < MATE_ROWS; slot++)
		{
			Mate mate = mates.get(slot);
			line.moveTo(MATE_PLATE_X);
			line.glyph("MATE_PLATE_" + slot, line.c(PLATE, BR));
			for(int r = 0; r < 8; r++)
			{
				line.moveTo(MATE_FACE_X);
				for(int col = 0; col < 8; col++)
				{
					int hat = mate.face()[64 + r * 8 + col];
					int argb = (hat >>> 24) >= 128 ? hat : mate.face()[r * 8 + col];
					line.glyph("MATE_FACE_" + slot + "_" + r, line.c(argb & 0xFFFFFF, BR));
					line.space(-1);
				}
			}
			int colour = MATE_COLOURS[slot % MATE_COLOURS.length];
			int nameColour = mate.state() == 2 ? GREY : mate.state() == 1 ? ((time / 6) % 2 == 0 ? LOSS : DARK_RED) : colour;
			String p = Integer.toString(mate.points());
			String set = "MATE_TEXT_" + slot;
			int pointsX = MATE_POINTS_RIGHT - G.width(set, p, 0);
			String name = mate.name();
			while(!name.isEmpty() && MATE_NAME_X + G.width(set, name, 0) > pointsX - 4)
				name = name.substring(0, name.length() - 1);
			line.moveTo(MATE_NAME_X);
			line.text(set, name, 0, line.c(nameColour, BR));
			line.moveTo(pointsX);
			line.text(set, p, 0, line.c(mate.state() == 2 ? GREY : WHITE, BR));
		}
	}

	/** The weapon in hand, above the panel: its name between red rules, the clip and reserve, the clip's rounds. */
	private static void card(Line line, Card card, long time)
	{
		line.moveTo(0);
		line.glyph("CARD_GLOW", line.c(PLATE, BR));

		String name = card.name().toUpperCase() + (!card.gun() && card.count() > 1 ? "  x" + card.count() : "");
		int nameW = G.width("CARD_NAME", name, 1);
		int nx = MID - nameW / 2;
		line.moveTo(nx - 6 - 44);
		line.glyph("RULE_LEFT", line.c(RED, BR));
		line.moveTo(nx + nameW + 6);
		line.glyph("RULE_RIGHT", line.c(RED, BR));
		float t = time / 20f;
		line.spaced("CARD_NAME", name, nx, 1, i ->
		{
			if(!card.pap())
				return WHITE;
			// Pack-a-Punched: the letters ripple blue to violet, and a white sheen runs across now and then
			float sheen = (float) Math.exp(-Math.pow(((t * 0.6f) % 1.6f) * (name.length() + 6) - 3 - i, 2) / 2.0f);
			int c = mix(PAP_A, PAP_B, 0.5f + 0.5f * (float) Math.sin(t * 2.2f + i * 0.45f));
			return mix(c, 0xFFFFFF, sheen * 0.85f);
		}, BR);
		if(!card.gun())
			return;

		int max = Math.max(1, Math.max(card.clip(), card.clipSize()));
		boolean low = card.clip() <= Math.max(1, max / 4);
		// the clip's rounds: one by one when they fit (as many pixels each as there is room for), else as a bar
		int tickW = max <= 60 ? Math.max(1, Math.min(4, (BAR_MAX_W + 1) / max - 1)) : 0;
		int pieces = tickW > 0 ? max : ROUND_PIECES;
		String piece = "TICK_" + (tickW > 0 ? tickW : 4);
		int pieceAdvance = (tickW > 0 ? tickW : 4) + 1;
		int barW = pieces * pieceAdvance - 1;
		line.moveTo(MID - barW / 2);
		if(card.reload() >= 0)
		{
			int done = Math.round(pieces * card.reload());
			for(int i = 0; i < pieces; i++)
				line.glyph(piece, line.c(i < done ? RELOAD_FILL : SPENT, BR));
			String text = "RELOADING";
			line.spaced("CARD_RELOAD", text, MID - G.width("CARD_RELOAD", text, 2) / 2, 2,
					i -> mix(DIM, WHITE, 0.5f + 0.5f * (float) Math.sin(t * 6 - i * 0.5f)), BR);
			return;
		}
		int full = low ? LOW : WHITE;
		int in = tickW > 0 ? card.clip() : Math.round(pieces * card.clip() / (float) max);
		for(int i = 0; i < pieces; i++)
			line.glyph(piece, line.c(i < in ? full : tickW > 0 && i == card.spentRound() ? 0xC0B0B0 : SPENT, BR));

		// the clip, big, left of the slash (a flash with every shot), the reserve small right of it
		String clip = Integer.toString(card.clip());
		int clipColour = card.clip() == 0 ? LOW : low ? LOW : WHITE;
		if(card.shot())
			clipColour = mix(clipColour, 0xFFFFFF, 0.6f);
		int cx = MID - 5 - G.width("CARD_CLIP", clip, 0);
		line.moveTo(cx + 1);
		line.text("CARD_CLIP_SHADOW", clip, 0, line.c(DARK, BR));
		line.moveTo(cx);
		line.text("CARD_CLIP", clip, 0, low && card.clip() > 0 ? line.pulse(clipColour, BR) : line.c(clipColour, BR));
		line.moveTo(MID - 2);
		line.glyph("SLASH", line.c(RED, BR));
		String reserve = Integer.toString(card.reserve());
		int reserveColour = card.reserve() == 0 ? LOW : DIM;
		line.moveTo(MID + 6);
		line.text("CARD_RESERVE_SHADOW", reserve, 0, line.c(shadowOf(reserveColour), BR));
		line.moveTo(MID + 5);
		line.text("CARD_RESERVE", reserve, 0, line.c(reserveColour, BR));

		// under the crosshair: RELOAD, LOW AMMO or NO AMMO
		String text;
		int colour;
		boolean pulse = false;
		if(card.clip() == 0 && card.reserve() == 0)
		{
			text = "NO AMMO";
			colour = LOW;
		}
		else if(low && card.reserve() > 0)
		{
			text = "RELOAD";
			colour = LOW;
			pulse = true;
		}
		else if(low)
		{
			text = "LOW AMMO";
			colour = AMBER;
		}
		else
			return;
		line.moveTo(MID - 48);
		line.glyph("PROMPT_GLOW", line.c(PLATE, C));
		final int promptColour = colour;
		line.spaced("PROMPT", text, MID - G.width("PROMPT", text, 2) / 2, 2, i -> promptColour, C, pulse);
	}

	/** Bottom-left: the round (big in the middle for round 1), the zombies left beside it, the perks above it. */
	private static void corner(Line line, View v, long time)
	{
		Round round = v.round();
		int tallyW = -1;
		if(round != null)
		{
			int r = round.round();
			if(round.intro())
			{
				// round 1: its mark, big, in the middle of the screen
				line.moveTo(MID - 4 - 8);
				line.glyph("MARK_BIG_0", line.c(mix(MARK_RED, WHITE, round.fresh()), C));
			}
			else if(r > TALLY_MAX)
			{
				String digits = Integer.toString(r);
				int rgb = round.previous() < r ? mix(MARK_RED, WHITE, round.fresh()) : MARK_RED;
				line.moveTo(1);
				line.text("ROUND_NUM_SHADOW", digits, 0, line.c(DARK, BL));
				line.moveTo(0);
				tallyW = line.text("ROUND_NUM", digits, 0, line.c(rgb, BL));
			}
			else
			{
				int groups = (r + 4) / 5;
				for(int gi = 0; gi < groups; gi++)
				{
					int gx = gi * (GROUP_W + GROUP_GAP);
					int inGroup = Math.min(5, r - gi * 5);
					for(int m = 0; m < Math.min(4, inGroup); m++)
					{
						int index = gi * 5 + m;
						boolean isNew = index >= round.previous() && index < r;
						line.moveTo(gx + m * MARK_GAP - 2);
						line.glyph("MARK_" + (index % 4), line.c(isNew ? mix(MARK_RED, WHITE, round.fresh()) : MARK_RED, BL));
					}
					if(inGroup == 5)
					{
						int index = gi * 5 + 4;
						boolean isNew = index >= round.previous() && index < r;
						line.moveTo(gx - 4);
						line.glyph("TALLY_SLASH", line.c(isNew ? mix(MARK_RED, WHITE, round.fresh()) : MARK_RED, BL));
					}
				}
				tallyW = groups == 1 && r < 5 ? (r - 1) * MARK_GAP + MARK_W : groups * GROUP_W + (groups - 1) * GROUP_GAP;
			}
		}

		// the zombies left, beside the tally (while it is in the corner)
		int perksX = tallyW >= 0 ? tallyW + 12 : 0;
		if(tallyW >= 0 && v.zombies() >= 0)
		{
			int x = tallyW + 12;
			String count = Integer.toString(v.zombies());
			int colour = v.zombiesFlash() ? LOW : WHITE;
			line.moveTo(x + 1);
			line.text("ZOMBIES_NUM_SHADOW", count, 0, line.c(shadowOf(colour), BL));
			line.moveTo(x);
			line.text("ZOMBIES_NUM", count, 0, line.c(colour, BL));
			line.spaced("ZOMBIES_LABEL", "ZOMBIES", x, 1, i -> DIM, BL);
			perksX = x + Math.max(G.width("ZOMBIES_NUM", count, 0), G.width("ZOMBIES_LABEL", "ZOMBIES", 1)) + 10;
		}

		// the perks, on the same row (under the chat, which would hide anything higher up): tiles in their colours with
		// the bottle in them, a shine as one is new, its name over them for a while
		List<int[]> perks = v.perks();
		for(int i = 0; i < perks.size(); i++)
		{
			int perk = perks.get(i)[0];
			int x = perksX + i * (PERK + PERK_GAP);
			line.moveTo(x);
			line.glyph("PERK_TILE", line.c(PERK_COLOURS[perk], BL));
			line.moveTo(x + 3);
			line.glyph("BOTTLE_" + perk, line.c(0xFFFFFF, BL));
			if(perks.get(i)[1] < PERK_POP)
			{
				line.moveTo(x + 1);
				line.glyph("PERK_SHINE", line.c(0xFFFFFF, BL));
			}
		}
		if(v.newestPerk() >= 0)
		{
			int colour = mix(PERK_COLOURS[v.newestPerk()], 0xFFFFFF, 0.25f);
			line.spaced("PERK_NAME", PERKS[v.newestPerk()].toUpperCase(), perksX, 1, i -> colour, BL);
		}
	}

	/** Top-left: the teleporter link's countdown (red, pulsing, in the last ten seconds). */
	private static void link(Line line, int seconds, long time)
	{
		String time2 = seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
		line.moveTo(LINK_X);
		line.glyph("LINK_BAND", line.c(PLATE, TL));
		line.moveTo(LINK_X);
		line.glyph("LINK_EDGE", line.c(LINK, TL));
		int lw = G.width("LINK_LABEL", "LINK", 2);
		line.spaced("LINK_LABEL", "LINK", LINK_X + 7, 2, i -> LINK, TL);
		int x = LINK_X + 7 + lw + 8;
		boolean end = seconds <= 10;
		int colour = end ? mix(WHITE, LOW, 0.8f) : WHITE;
		line.moveTo(x + 1);
		line.text("LINK_TIME_SHADOW", time2, 0, line.c(shadowOf(colour), TL));
		line.moveTo(x);
		line.text("LINK_TIME", time2, 0, end ? line.pulse(colour, TL) : line.c(colour, TL));
	}

	/** Bottom-middle, above the hotbar: each power-up's icon (blinking as it runs out) and a bar of the time it has left. */
	private static void powerUps(Line line, List<float[]> running, long time)
	{
		if(running.isEmpty())
			return;
		int total = running.size() * POWER + (running.size() - 1) * POWER_GAP;
		int x = MID - total / 2;
		for(float[] r : running)
		{
			float left = r[1];
			boolean on = left > 5 || ((int) (left * (left > 2 ? 4 : 10))) % 2 == 0;
			if(on)
			{
				line.moveTo(x - 2);
				line.glyph("POWERUP_GLOW", line.c(PLATE, BC));
				line.moveTo(x);
				line.glyph("POWERUP_" + (int) r[0], line.c(0xFFFFFF, BC));
			}
			int filled = Math.round(POWER_SEGMENTS * r[2]);
			line.moveTo(x);
			for(int i = 0; i < POWER_SEGMENTS; i++)
			{
				line.glyph("POWERUP_SEG", line.c(i < filled ? POWER_FILL : POWER_EMPTY, BC));
				line.space(-1);
			}
			x += POWER + POWER_GAP;
		}
	}

	// ------------------------------------------------------------------ colours

	/**
	 * The colour with the HUD's mark and where it goes in its low bits (text.vsh): red ends in 10 (and its bit 2 is the
	 * anchor's bit 2, its bit 3 the pulse), green in 01 (its bits 2-3: the hit shake), blue's bits 0-1 the anchor's bits
	 * 0-1 (its bits 2-3: the low-health interference).
	 */
	static TextColor mark(int rgb, int anchor, boolean pulse, int shake, int noise)
	{
		int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
		r = (r & ~0xF) | 2 | (((anchor >> 2) & 1) << 2) | (pulse ? 8 : 0);
		g = (g & ~0xF) | 1 | ((shake & 3) << 2);
		b = (b & ~0xF) | (anchor & 3) | ((noise & 3) << 2);
		return TextColor.color(r, g, b);
	}

	/** A whole-screen glyph's "colour": its alpha (0..15), heartbeat level (0..3), and whether it shows only on the beat. */
	static TextColor screenMark(int alpha, int beat, boolean beatOnly)
	{
		return screenMark(alpha, beat, beatOnly, false);
	}

	/** ... and whether it flickers like fire. */
	static TextColor screenMark(int alpha, int beat, boolean beatOnly, boolean flicker)
	{
		int r = ((alpha & 15) << 4) | 4 | 2;                     // anchor 7: bit 2 of red...
		int g = (flicker ? 128 : 0) | (beatOnly ? 64 : 0) | ((beat & 3) << 4) | 1;
		int b = 3;                                               // ...and blue's bits 0-1
		return TextColor.color(r, g, b);
	}

	private static int shadowOf(int rgb)
	{
		return (rgb & 0xFCFCFC) >> 2;
	}

	static int mix(int a, int b, float t)
	{
		t = Math.max(0, Math.min(1, t));
		int r = Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
		int g = Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
		int bl = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
		return (r << 16) | (g << 8) | bl;
	}

	private static float smooth(float from, float to, float x)
	{
		float t = Math.max(0, Math.min(1, (x - from) / (to - from)));
		return t * t * (3 - 2 * t);
	}

	// ------------------------------------------------------------------ the glyphs

	/** The pack's glyphs (hud_glyphs.json, written by make_hud_pack.py): code points by name, and every code point's advance. */
	static final class Glyphs
	{
		final int width;
		final Map<String, Integer> names = new HashMap<>();
		final Map<Integer, Integer> advances = new HashMap<>();

		private Glyphs(int width)
		{
			this.width = width;
		}

		static Glyphs load()
		{
			try(InputStream in = HudPack.class.getResourceAsStream("/hud_glyphs.json"))
			{
				if(in == null)
					throw new IllegalStateException("hud_glyphs.json is missing from the plugin");
				JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
				Glyphs g = new Glyphs(json.get("width").getAsInt());
				for(var e : json.getAsJsonObject("names").entrySet())
					g.names.put(e.getKey(), Integer.parseInt(e.getValue().getAsString(), 16));
				for(var e : json.getAsJsonObject("advances").entrySet())
					g.advances.put(Integer.parseInt(e.getKey(), 16), e.getValue().getAsInt());
				return g;
			}
			catch(java.io.IOException e)
			{
				throw new IllegalStateException("Could not read hud_glyphs.json", e);
			}
		}

		int cp(String name)
		{
			Integer cp = names.get(name);
			if(cp == null)
				throw new IllegalArgumentException("no glyph " + name + " in hud_glyphs.json");
			return cp;
		}

		int advance(int cp)
		{
			Integer a = advances.get(cp);
			if(a == null)
				throw new IllegalArgumentException("no advance for U+" + Integer.toHexString(cp).toUpperCase());
			return a;
		}

		/** How wide this text is in one of the pack's ASCII sets, with `spacing` more between the letters. */
		int width(String set, String s, int spacing)
		{
			int base = cp(set), w = 0, n = 0;
			for(int i = 0; i < s.length(); i++)
			{
				char ch = s.charAt(i);
				if(ch == ' ')
					w += 4;
				else if(ch > 0x20 && ch < 0x7F)
					w += advance(base + ch);
				else
					continue;
				n++;
			}
			return w + Math.max(0, n - 1) * spacing;
		}
	}

	/** Builds the title: glyphs of one colour run together into one component; spaces go in whatever run is open. */
	static final class Line
	{
		private final TextComponent.Builder root = Component.text().font(FONT).color(HIDDEN);
		private final StringBuilder run = new StringBuilder();
		private final int shake, noise;
		private TextColor runColour;
		int x;

		Line(int shake, int noise)
		{
			this.shake = shake;
			this.noise = noise;
		}

		/** The colour, marked for this anchor (with the HUD's shake and interference). */
		TextColor c(int rgb, int anchor)
		{
			return mark(rgb, anchor, false, shake, noise);
		}

		/** The colour, marked for this anchor, pulsing. */
		TextColor pulse(int rgb, int anchor)
		{
			return mark(rgb, anchor, true, shake, noise);
		}

		void glyph(String name, TextColor colour)
		{
			int cp = G.cp(name);
			add(cp, G.advance(cp), colour);
		}

		/** A whole-screen glyph at the pack's square (FS_X): alpha 0..1, as sixteenths; nothing at all when too faint. */
		void screen(String name, float alpha, int beat, boolean beatOnly)
		{
			screen(name, alpha, beat, beatOnly, false);
		}

		/** ... flickering like fire, or not. */
		void screen(String name, float alpha, int beat, boolean beatOnly, boolean flicker)
		{
			int a = Math.round(Math.max(0, Math.min(1, alpha)) * 15);
			if(a <= 0)
				return;
			moveTo(0);
			glyph(name, screenMark(a, beat, beatOnly, flicker));
		}

		private void add(int cp, int advance, TextColor colour)
		{
			if(colour != runColour && !run.isEmpty())
				flush();
			runColour = colour;
			run.appendCodePoint(cp);
			x += advance;
		}

		/** Text in one of the pack's ASCII sets, `spacing` more between the letters; returns where it ends. */
		int text(String set, String s, int spacing, TextColor colour)
		{
			int base = G.cp(set);
			boolean first = true;
			for(int i = 0; i < s.length(); i++)
			{
				char ch = s.charAt(i);
				if(!first && spacing != 0)
					space(spacing);
				first = false;
				if(ch == ' ')
					space(4);
				else if(ch > 0x20 && ch < 0x7F)
					add(base + ch, G.advance(base + ch), colour);
			}
			return x;
		}

		/** GameHud.spaced: spaced-out text, each letter its own colour (by index), with a dark shadow down and right. */
		void spaced(String set, String s, int at, int spacing, java.util.function.IntUnaryOperator colour, int anchor)
		{
			spaced(set, s, at, spacing, colour, anchor, false);
		}

		void spaced(String set, String s, int at, int spacing, java.util.function.IntUnaryOperator colour, int anchor, boolean pulse)
		{
			moveTo(at + 1);
			text(set + "_SHADOW", s, spacing, c(SPACED_SHADOW, anchor));
			moveTo(at);
			int base = G.cp(set);
			for(int i = 0; i < s.length(); i++)
			{
				char ch = s.charAt(i);
				if(i > 0)
					space(spacing);
				if(ch == ' ')
					space(4);
				else if(ch > 0x20 && ch < 0x7F)
					add(base + ch, G.advance(base + ch), mark(colour.applyAsInt(i), anchor, pulse, shake, noise));
			}
		}

		void moveTo(int target)
		{
			space(target - x);
		}

		void space(int n)
		{
			int base = n < 0 ? G.cp("NEG") : G.cp("POS");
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
			TextColor colour = runColour != null ? runColour : mark(PLATE, BR, false, 0, 0);
			root.append(Component.text(run.toString()).shadowColor(ShadowColor.shadowColor(colour, MARK_ALPHA)));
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
