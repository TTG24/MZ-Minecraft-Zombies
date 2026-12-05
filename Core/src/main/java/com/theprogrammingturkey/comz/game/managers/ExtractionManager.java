package com.theprogrammingturkey.comz.game.managers;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.Room;
import com.theprogrammingturkey.comz.game.features.DownedPlayer;
import com.theprogrammingturkey.comz.util.Colors;
import com.theprogrammingturkey.comz.util.Highlight;
import com.theprogrammingturkey.comz.util.TitleHold;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Extraction: a way out of a match with bonus money. The arena's extraction points are areas drawn like rooms
 * (/z extractadd); with none set up nothing happens.
 * <ol>
 * <li><b>Open</b>: every extraction round (5, 10, 15...) the points light up for the first minute. A player standing in
 * one presses F.</li>
 * <li><b>Vote</b>: more than half of the players still alive have to press F within 15 seconds (alone: it starts at
 * once).</li>
 * <li><b>Fight</b>: more zombies, with less health. Kill the number asked for and be in the point before the time runs
 * out. It succeeds as soon as everyone alive is in it, or at the end of the time with whoever is in it (the others die).
 * Out of time otherwise, everyone dies. The round can't end meanwhile.</li>
 * <li><b>Accept</b>: the zombies die and those in the point have 15 seconds to press F there: they leave the match with
 * bonus money, watching the arena and its leaderboard for a moment before going home. The others play on from the next
 * round.</li>
 * </ol>
 */
public class ExtractionManager
{
	public enum State
	{
		IDLE, OPEN, VOTING, ACTIVE, ACCEPT
	}

	/** The prompt for a player (subtitle / action bar). Urgent ones replace the prompt of a door or machine in reach. */
	public record Prompt(String text, boolean urgent) {}

	/** How often mz:extract_music is played again: the file is this long plus the 1.5 s it overlaps the next one. */
	public static final int MUSIC_LOOP_TICKS = 640;
	/** The music comes in this long after the start sound. */
	private static final int MUSIC_DELAY_TICKS = 50;

	private static final Color OPEN_COLOR = Color.fromRGB(255, 190, 40);
	private static final Color VOTE_COLOR = Color.fromRGB(255, 255, 255);
	private static final Color FIGHT_COLOR = Color.fromRGB(255, 80, 40);
	private static final Color READY_COLOR = Color.fromRGB(60, 255, 90);

	private final Game game;
	private final Map<String, Room> points = new LinkedHashMap<>();
	/** The floor height of each point's parts, looked up the first time it is drawn. */
	private final Map<Room.Part, Double> floors = new HashMap<>();

	private State state = State.IDLE;
	/** Changes with every new phase of the loop, so an old loop stops itself. */
	private int token;
	/** Server ticks at which things end (or are due). */
	private int openEnd, voteEnd, fightEnd, acceptEnd, nextMusic, nextDraw;
	/** The point being voted on or extracted from. */
	private Room chosen;
	private final Set<UUID> votes = new LinkedHashSet<>();
	/** Who made it to the point and may still accept. */
	private final Set<UUID> eligible = new LinkedHashSet<>();
	/** Who pressed F to accept and is leaving (next tick). */
	private final Set<UUID> leaving = new HashSet<>();
	/** Who has extracted from this match: they can only watch the rest of it. */
	private final Set<UUID> extracted = new HashSet<>();
	private int kills, killsNeeded;
	private BossBar bar;
	private final Set<UUID> barViewers = new HashSet<>();

	public ExtractionManager(Game game)
	{
		this.game = game;
	}

	// ------------------------------------------------------------------------------------------------------------ points

	public void load(JsonArray json)
	{
		points.clear();
		floors.clear();
		for(JsonElement e : json)
		{
			try
			{
				Room point = Room.load(e.getAsJsonObject());
				points.put(point.getName().toLowerCase(), point);
			}
			catch(RuntimeException ex)
			{
				COMZombies.log.log(Level.WARNING, "Skipped a broken extraction point in {0}: {1}", new Object[]{game.getName(), e});
			}
		}
	}

	public JsonArray save()
	{
		JsonArray json = new JsonArray();
		for(Room point : points.values())
			json.add(point.save());
		return json;
	}

	public Collection<Room> getPoints()
	{
		return points.values();
	}

	public boolean hasPoints()
	{
		return !points.isEmpty();
	}

	public Room getPoint(String name)
	{
		return points.get(name.toLowerCase());
	}

	/** Adds the point, or replaces the one with the same name. */
	public void setPoint(Room point)
	{
		points.put(point.getName().toLowerCase(), point);
		floors.clear();
	}

	public boolean removePoint(String name)
	{
		return points.remove(name.toLowerCase()) != null;
	}

	/** Every point at this spot (the block of the feet, or failing that the block under them: a point drawn on its floor). */
	public List<Room> pointsAt(Location loc)
	{
		List<Room> out = new ArrayList<>();
		if(points.isEmpty() || loc == null || loc.getWorld() == null || !loc.getWorld().equals(game.getWorld()))
			return out;
		for(Room point : points.values())
			if(holds(point, loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()))
				out.add(point);
		return out;
	}

	private static boolean holds(Room point, int x, int y, int z)
	{
		return point.contains(x, y, z) || point.contains(x, y - 1, z);
	}

	private boolean isIn(Player player, Room point)
	{
		Location l = player.getLocation();
		return point != null && l.getWorld() != null && l.getWorld().equals(game.getWorld())
				&& holds(point, l.getBlockX(), l.getBlockY(), l.getBlockZ());
	}

	// ------------------------------------------------------------------------------------------------------------- rules

	/** Round 5, 10, 15... with first 5 and every 5. every 0 = only the first one. */
	static boolean isExtractionRound(int wave, int first, int every)
	{
		if(first < 1 || wave < first)
			return false;
		return every <= 0 ? wave == first : (wave - first) % every == 0;
	}

	/** More than half of the players: 1 of 1, 2 of 2, 2 of 3, 3 of 4. */
	static int votesNeeded(int players)
	{
		return players <= 1 ? 1 : players / 2 + 1;
	}

	static int killQuota(int players, int kills, int perExtraPlayer)
	{
		return Math.max(1, kills + Math.max(0, players - 1) * perExtraPlayer);
	}

	private static int setting(String name, int fallback)
	{
		return COMZombies.getPlugin().getConfig().getInt("config.gameSettings.extraction." + name, fallback);
	}

	private static double setting(String name, double fallback)
	{
		return COMZombies.getPlugin().getConfig().getDouble("config.gameSettings.extraction." + name, fallback);
	}

	/** The health of a zombie spawned during an extraction, as a share of the round's: never more than the round's. */
	public static float zombieHealth()
	{
		return (float) Math.max(0.1, Math.min(1.0, setting("zombieHealth", 0.8)));
	}

	// ------------------------------------------------------------------------------------------------------------- state

	public State getState()
	{
		return state;
	}

	/** True while the fight or the accept time runs: the round does not end, and nobody joins in. */
	public boolean isRunning()
	{
		return state == State.ACTIVE || state == State.ACCEPT;
	}

	/** True during the fight: zombies spawn faster and weaker. */
	public boolean isFighting()
	{
		return state == State.ACTIVE;
	}

	public boolean hasExtracted(Player player)
	{
		return extracted.contains(player.getUniqueId());
	}

	/** A round's zombies start coming: in an extraction round the points open. */
	public void roundStarted(int wave)
	{
		close();
		if(game.getStatus() != Game.GameStatus.INGAME || points.isEmpty()
				|| !COMZombies.getPlugin().getConfig().getBoolean("config.gameSettings.extraction.enabled", true)
				|| !isExtractionRound(wave, setting("firstRound", 5), setting("everyRounds", 5)))
			return;
		int seconds = Math.max(5, setting("windowSeconds", 60));
		state = State.OPEN;
		openEnd = Bukkit.getCurrentTick() + seconds * 20;
		for(Player p : game.getAudience())
		{
			tell(p, Colors.GOLD + "Extraction is available for " + Game.formatMillis(seconds * 1000L) + "! Go to a lit extraction point and press "
					+ DoorProximityManager.INSTANCE.getKeyLabel() + ".");
			p.playSound(p, Sound.BLOCK_BEACON_ACTIVATE, SoundCategory.MASTER, 1f, 1.4f);
		}
		loop(token);
	}

	/** The round is over (before the next one's countdown): an extraction not started yet is gone. */
	public void roundEnded()
	{
		if(!isRunning())
			close();
	}

	/**
	 * The match is over.
	 *
	 * @return whether an extraction failed with it: a real game over during the fight
	 */
	public boolean endMatch(boolean realGameOver)
	{
		boolean failed = realGameOver && state == State.ACTIVE;
		close();
		extracted.clear();
		return failed;
	}

	/** Drops whatever extraction is going on (a new match, a forced round). */
	public void reset()
	{
		close();
	}

	private void close()
	{
		if(state == State.ACTIVE)
			stopSound("mz:extract_music");
		state = State.IDLE;
		token++;
		chosen = null;
		votes.clear();
		eligible.clear();
		leaving.clear();
		hideBar();
	}

	// -------------------------------------------------------------------------------------------------------------- keys

	/** F while accepting, in the point: the player extracts. Checked before doors and machines. */
	public boolean onAcceptKey(Player player)
	{
		UUID id = player.getUniqueId();
		if(state != State.ACCEPT || !eligible.contains(id) || !isIn(player, chosen))
			return false;
		if(leaving.add(id))
		{
			int running = token;
			// A tick later, out of the middle of the key event
			game.scheduleMatchTask(1, () ->
			{
				if(running == token)
					extract(player);
			});
		}
		return true;
	}

	/**
	 * F that did nothing else: starts the vote (in an open point) or agrees to it. F next to a downed teammate is left to
	 * reviving.
	 */
	public boolean onVoteKey(Player player)
	{
		if(!game.getActivePlayers().contains(player))
			return false;
		if((state != State.OPEN && state != State.VOTING) || reviveInReach(player))
			return false;
		if(state == State.OPEN)
		{
			List<Room> here = pointsAt(player.getLocation());
			if(here.isEmpty() || game.isPlayerDowned(player))
				return false;
			startVote(player, here.get(0));
			return true;
		}
		if(votes.add(player.getUniqueId()))
		{
			broadcast(Colors.GOLD + player.getName() + " agrees to extract (" + agreed() + "/" + votesNeeded(game.getActivePlayers().size()) + ").");
			checkVotes();
		}
		return true;
	}

	private boolean reviveInReach(Player player)
	{
		if(game.isPlayerDowned(player))
			return false;
		double range = com.theprogrammingturkey.comz.config.ConfigManager.getMainConfig().reviveRange;
		for(Player other : game.getActivePlayers())
			if(other != player && game.isPlayerDowned(other) && other.getWorld().equals(player.getWorld())
					&& other.getLocation().distanceSquared(player.getLocation()) <= range * range)
				return true;
		return false;
	}

	private void startVote(Player player, Room point)
	{
		state = State.VOTING;
		chosen = point;
		votes.clear();
		votes.add(player.getUniqueId());
		voteEnd = Bukkit.getCurrentTick() + Math.max(5, setting("voteSeconds", 15)) * 20;
		int needed = votesNeeded(game.getActivePlayers().size());
		if(needed > 1)
			for(Player p : game.getAudience())
			{
				tell(p, Colors.GOLD + player.getName() + " wants to extract at " + point.getName() + ". Press " + DoorProximityManager.INSTANCE.getKeyLabel()
						+ " to agree (1/" + needed + "). If it fails, you die.");
				p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BELL, SoundCategory.MASTER, 1f, 1f);
			}
		checkVotes();
	}

	/** Votes from players who are still alive. */
	private int agreed()
	{
		int n = 0;
		for(Player p : game.getActivePlayers())
			if(votes.contains(p.getUniqueId()))
				n++;
		return n;
	}

	private void checkVotes()
	{
		int players = game.getActivePlayers().size();
		if(state == State.VOTING && players > 0 && agreed() >= votesNeeded(players))
			begin();
	}

	// ------------------------------------------------------------------------------------------------------------- fight

	private void begin()
	{
		int players = Math.max(1, game.getActivePlayers().size());
		int seconds = Math.max(10, setting("timeSeconds", 120));
		state = State.ACTIVE;
		kills = 0;
		killsNeeded = killQuota(players, setting("kills", 20), setting("killsPerExtraPlayer", 10));
		fightEnd = Bukkit.getCurrentTick() + seconds * 20;
		nextMusic = Bukkit.getCurrentTick() + MUSIC_DELAY_TICKS;
		nextDraw = 0;

		game.pauseAmbientMusic();
		stopSound("mz:round_start");
		play("mz:extract_start", 1f);
		for(Player p : game.getAudience())
		{
			TitleHold.show(p, Colors.legacy(Colors.RED + "EXTRACTION"), Colors.legacy(Colors.GRAY + "Kill " + killsNeeded + " zombies, then get to the point"), 5, 60, 10);
			tell(p, Colors.RED + "Extraction started at " + chosen.getName() + "! Kill " + killsNeeded + " zombies and be at the point within "
					+ Game.formatMillis(seconds * 1000L) + ".");
		}
		// Alone this is the spawn delay; every further player brings them a quarter faster
		game.spawnManager.startExtraction(setting("spawnSeconds", 2.0) / (1 + 0.25 * (players - 1)));
	}

	/** A player killed a zombie. */
	public void zombieKilled()
	{
		zombiesNuked(1);
	}

	/** Zombies died to a player or a Nuke: they count towards the extraction. */
	public void zombiesNuked(int amount)
	{
		if(state != State.ACTIVE || amount <= 0)
			return;
		boolean before = kills >= killsNeeded;
		kills += amount;
		if(!before && kills >= killsNeeded)
			for(Player p : game.getAudience())
			{
				tell(p, Colors.GREEN + "Enough zombies down. Get to the extraction point!");
				p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BELL, SoundCategory.MASTER, 1f, 1.6f);
			}
	}

	private void tickFight(int now)
	{
		if(now >= nextMusic)
		{
			play("mz:extract_music", (float) setting("musicVolume", 1.0));
			nextMusic += MUSIC_LOOP_TICKS;
		}
		List<Player> alive = game.getActivePlayers();
		List<Player> inside = new ArrayList<>();
		for(Player p : alive)
			if(isIn(p, chosen))
				inside.add(p);
		boolean enough = kills >= killsNeeded;
		if(enough && !alive.isEmpty() && inside.size() == alive.size())
			succeed(inside);
		else if(now >= fightEnd)
		{
			if(enough && !inside.isEmpty())
				succeed(inside);
			else
				fail();
		}
	}

	private void fail()
	{
		for(Player p : game.getAudience())
		{
			TitleHold.show(p, Colors.legacy(Colors.RED + "EXTRACTION FAILED"), Component.empty(), 5, 60, 20);
			tell(p, Colors.RED + "The extraction failed.");
		}
		for(Player p : game.getActivePlayers())
			game.recordExtractionDeath(p);
		// Ends as an extraction failure (the state is still ACTIVE): the death music plays instead of the game over
		game.endGame();
	}

	private void succeed(List<Player> inside)
	{
		stopSound("mz:extract_music");
		state = State.ACCEPT;
		int seconds = Math.max(5, setting("acceptSeconds", 15));
		acceptEnd = Bukkit.getCurrentTick() + seconds * 20;
		eligible.clear();
		for(Player p : inside)
			eligible.add(p.getUniqueId());

		// A quiet moment to decide in: no more zombies
		game.spawnManager.pauseExtraction();
		game.spawnManager.nuke();

		List<Player> left = new ArrayList<>(game.getActivePlayers());
		left.removeAll(inside);
		for(Player p : left)
		{
			tell(p, Colors.RED + "You did not reach the extraction point.");
			game.dieInExtraction(p);
		}
		// Anyone who made it while down gets up, so they can decide
		for(Player p : inside)
		{
			DownedPlayer down = game.downedPlayerManager.getDownedPlayer(p);
			if(down != null)
			{
				down.cancelRevive();
				down.revivePlayer();
			}
		}
		chime(inside);
		for(Player p : inside)
		{
			TitleHold.show(p, Colors.legacy(Colors.GREEN + "EXTRACTION READY"), Colors.legacy(Colors.GRAY + "Press " + DoorProximityManager.INSTANCE.getKeyLabel()
					+ " at the point to leave"), 5, 60, 10);
			tell(p, Colors.GREEN + "You made it! Press " + DoorProximityManager.INSTANCE.getKeyLabel() + " at the point within " + seconds
					+ " seconds to leave with " + Colors.GOLD + "Ƶ" + bonus() + Colors.GREEN + " bonus, or stay to play on.");
		}
	}

	/** Three rising notes: the way out is ready. (The success music is kept for actually leaving.) */
	private void chime(List<Player> players)
	{
		float[] notes = {1f, 1.26f, 1.5f};
		for(int i = 0; i < notes.length; i++)
		{
			float pitch = notes[i];
			Runnable note = () ->
			{
				for(Player p : players)
					if(p.isOnline())
						p.playSound(p, Sound.BLOCK_NOTE_BLOCK_CHIME, SoundCategory.MASTER, 1f, pitch);
			};
			if(i == 0)
				note.run();
			else
				game.scheduleMatchTask(i * 4, note);
		}
	}

	private int bonus()
	{
		return Math.max(0, setting("bonusMoney", 50) + setting("bonusMoneyPerRound", 10) * game.getWave());
	}

	private void extract(Player player)
	{
		UUID id = player.getUniqueId();
		leaving.remove(id);
		if(state != State.ACCEPT || !eligible.remove(id) || !player.isOnline() || !game.getActivePlayers().contains(player))
			return;
		int bonus = bonus();
		extracted.add(id);
		// How long they watch the arena and its leaderboard before going home
		int stay = Math.max(0, setting("leaveSeconds", 13));
		game.extractPlayer(player, bonus, stay * 20);
		tell(player, Colors.GREEN + "You extracted with " + Colors.GOLD + "Ƶ" + bonus + Colors.GREEN + " bonus!");
		if(stay > 0)
		{
			TitleHold.show(player, Colors.legacy(Colors.GREEN + "EXTRACTED"), Colors.legacy(Colors.GOLD + "+Ƶ" + bonus + " bonus"), 5, 60, 20);
			tell(player, Colors.GRAY + "Going back in " + stay + " seconds (/z leave to go now).");
		}
		broadcast(Colors.GREEN + player.getName() + " extracted.");
		float volume = (float) setting("musicVolume", 1.0);
		Runnable music = () ->
		{
			if(player.isOnline() && volume > 0)
				player.playSound(player, "mz:extract_success", SoundCategory.MASTER, volume, 1f);
		};
		// The success music plays once, over the leaderboard. Sent home at once, it waits until they are there (changing
		// worlds would cut it off)
		if(stay > 0)
			music.run();
		else
			COMZombies.scheduleTask(20, music);
		if(eligible.isEmpty())
			finish();
	}

	/** The accept time is over: on with the next round, or the end of the match when nobody is left to play it. */
	private void finish()
	{
		boolean anyoneLeft = !game.getActivePlayers().isEmpty();
		close();
		game.spawnManager.endExtraction();
		if(!anyoneLeft)
		{
			game.endGame();
			return;
		}
		broadcast(Colors.GRAY + "The extraction has left. On with the next round.");
		game.resumeAmbientMusic();
		game.nextWave();
	}

	// -------------------------------------------------------------------------------------------------------------- loop

	private void loop(int running)
	{
		if(running != token || state == State.IDLE || game.getStatus() != Game.GameStatus.INGAME)
			return;
		tick();
		if(running == token && state != State.IDLE)
			game.scheduleMatchTask(2, () -> loop(running));
	}

	private void tick()
	{
		int now = Bukkit.getCurrentTick();
		switch(state)
		{
			case OPEN ->
			{
				if(now >= openEnd)
				{
					broadcast(Colors.GRAY + "Extraction is no longer available.");
					close();
					return;
				}
			}
			case VOTING ->
			{
				checkVotes();
				if(state == State.VOTING && now >= voteEnd)
				{
					broadcast(Colors.GRAY + "Not enough players agreed to extract.");
					if(now >= openEnd)
					{
						broadcast(Colors.GRAY + "Extraction is no longer available.");
						close();
						return;
					}
					state = State.OPEN;
					chosen = null;
					votes.clear();
				}
			}
			case ACTIVE -> tickFight(now);
			case ACCEPT ->
			{
				// Someone who left, or went down for good, can't accept any more
				eligible.removeIf(id -> game.getActivePlayers().stream().noneMatch(p -> p.getUniqueId().equals(id)));
				if(leaving.isEmpty() && (eligible.isEmpty() || now >= acceptEnd))
				{
					finish();
					return;
				}
			}
			default ->
			{
			}
		}
		if(state == State.IDLE)
			return;
		updateBar(now);
		if(now >= nextDraw)
		{
			nextDraw = now + com.theprogrammingturkey.comz.util.Highlight.REDRAW_TICKS;
			draw();
		}
	}

	// ----------------------------------------------------------------------------------------------------------- showing

	private void updateBar(int now)
	{
		String text;
		float progress;
		BossBar.Color color;
		switch(state)
		{
			case OPEN ->
			{
				text = Colors.GOLD + "Extraction available " + Colors.WHITE + clock(openEnd - now);
				progress = (openEnd - now) / (Math.max(5, setting("windowSeconds", 60)) * 20f);
				color = BossBar.Color.YELLOW;
			}
			case VOTING ->
			{
				text = Colors.GOLD + "Extract? " + Colors.WHITE + agreed() + "/" + votesNeeded(game.getActivePlayers().size()) + " agreed, "
						+ clock(voteEnd - now);
				progress = (voteEnd - now) / (Math.max(5, setting("voteSeconds", 15)) * 20f);
				color = BossBar.Color.WHITE;
			}
			case ACTIVE ->
			{
				boolean enough = kills >= killsNeeded;
				text = (enough ? Colors.GREEN + "Get to the extraction point! " : Colors.RED + "Extraction: " + Math.min(kills, killsNeeded) + "/" + killsNeeded + " zombies ")
						+ Colors.WHITE + clock(fightEnd - now);
				progress = (fightEnd - now) / (Math.max(10, setting("timeSeconds", 120)) * 20f);
				color = enough ? BossBar.Color.GREEN : BossBar.Color.RED;
			}
			default ->
			{
				text = Colors.GREEN + "Leave now: " + DoorProximityManager.INSTANCE.getKeyLabel() + " at the point " + Colors.WHITE + clock(acceptEnd - now);
				progress = (acceptEnd - now) / (Math.max(5, setting("acceptSeconds", 15)) * 20f);
				color = BossBar.Color.GREEN;
			}
		}
		progress = Math.max(0f, Math.min(1f, progress));
		if(bar == null)
			bar = BossBar.bossBar(Colors.legacy(text), progress, color, BossBar.Overlay.PROGRESS);
		else
			bar.name(Colors.legacy(text)).progress(progress).color(color);
		Set<UUID> now2 = new HashSet<>();
		for(Player p : game.getAudience())
		{
			now2.add(p.getUniqueId());
			if(barViewers.add(p.getUniqueId()))
				p.showBossBar(bar);
		}
		barViewers.removeIf(id ->
		{
			if(now2.contains(id))
				return false;
			Player p = Bukkit.getPlayer(id);
			if(p != null)
				p.hideBossBar(bar);
			return true;
		});
	}

	private void hideBar()
	{
		if(bar != null)
			for(UUID id : barViewers)
			{
				Player p = Bukkit.getPlayer(id);
				if(p != null)
					p.hideBossBar(bar);
			}
		barViewers.clear();
		bar = null;
	}

	private static String clock(int ticks)
	{
		return Game.formatMillis(Math.max(0, ticks) * 50L);
	}

	/** Lights up the points that can be used: all of them while open, then the chosen one. */
	private void draw()
	{
		Collection<Room> shown = state == State.OPEN || chosen == null ? points.values() : List.of(chosen);
		Color color = switch(state)
		{
			case VOTING -> VOTE_COLOR;
			case ACTIVE -> kills >= killsNeeded ? READY_COLOR : FIGHT_COLOR;
			case ACCEPT -> READY_COLOR;
			default -> OPEN_COLOR;
		};
		for(Player p : game.getAudience())
			for(Room point : shown)
				drawPoint(p, point, color);
	}

	/** A point's outline on its floor, seen through walls. */
	public void drawPoint(Player player, Room point, Color color)
	{
		for(Room.Part part : point.getParts())
			Highlight.floorOutline(player, game.getWorld(), part,
					floors.computeIfAbsent(part, p -> Highlight.floor(game.getWorld(), p)), color);
	}

	/** The prompt for the player right now, or null. */
	public Prompt prompt(Player player)
	{
		if(state == State.IDLE || !game.getActivePlayers().contains(player))
			return null;
		switch(state)
		{
			case OPEN ->
			{
				if(!game.isPlayerDowned(player) && !pointsAt(player.getLocation()).isEmpty())
					return new Prompt(message("start", "&6Press {key} to start extraction &7- if it fails, you die"), false);
			}
			case VOTING ->
			{
				boolean voted = votes.contains(player.getUniqueId());
				String text = voted ? message("voted", "&7Waiting for the others to agree ({votes}/{needed})")
						: message("vote", "&6Press {key} to agree to extract ({votes}/{needed}) &7- if it fails, you die");
				return new Prompt(text.replace("{votes}", String.valueOf(agreed()))
						.replace("{needed}", String.valueOf(votesNeeded(game.getActivePlayers().size()))), false);
			}
			case ACTIVE ->
			{
				if(kills >= killsNeeded && !isIn(player, chosen))
					return new Prompt(message("go", "&aGet to the extraction point!"), false);
			}
			case ACCEPT ->
			{
				if(!eligible.contains(player.getUniqueId()))
					return null;
				String text = isIn(player, chosen) ? message("accept", "&aPress {key} to extract &7- &6Ƶ{bonus} &7bonus")
						: message("return", "&eGo back to the extraction point to leave");
				return new Prompt(text.replace("{bonus}", String.valueOf(bonus())), true);
			}
			default ->
			{
			}
		}
		return null;
	}

	private static String message(String name, String fallback)
	{
		String value = COMZombies.getPlugin().getConfig().getString("config.interaction.extraction.tooltip." + name, fallback);
		if(value == null)
			value = fallback;
		return Colors.translateAlternateColorCodes('&', value.replace("{key}", DoorProximityManager.INSTANCE.getKeyLabel()));
	}

	// ------------------------------------------------------------------------------------------------------------ sounds

	private void play(String sound, float volume)
	{
		if(volume <= 0)
			return;
		// Played on the player, so it stays with them as they move
		for(Player p : game.getAudience())
			p.playSound(p, sound, SoundCategory.MASTER, volume, 1f);
	}

	private void stopSound(String sound)
	{
		for(Player p : game.getAudience())
			p.stopSound(sound, SoundCategory.MASTER);
	}

	private void broadcast(String text)
	{
		for(Player p : game.getAudience())
			tell(p, text);
	}

	private static void tell(Player player, String text)
	{
		player.sendRawMessage(COMZombies.PREFIX + text);
	}
}
