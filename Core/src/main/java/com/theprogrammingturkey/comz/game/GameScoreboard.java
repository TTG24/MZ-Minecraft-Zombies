package com.theprogrammingturkey.comz.game;

import com.theprogrammingturkey.comz.economy.PointManager;
import org.bukkit.Bukkit;
import com.theprogrammingturkey.comz.util.Colors;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;
import org.bukkit.scoreboard.Team;

import java.util.HashMap;

public class GameScoreboard
{

	private final Game game;
	private final ScoreboardManager manager = Bukkit.getScoreboardManager();
	private final Scoreboard board;
	private final Team team;
	/** For players who see the no-mod HUD (HudPack): the same team, but no sidebar (the HUD shows all of it). */
	private final Scoreboard hudBoard;
	private final Team hudTeam;
	private int linkSeconds = -1;
	private final Objective objective;
	private final Score round;
	private final Score zombiesLeft;
	private final HashMap<Player, Score> playerScores = new HashMap<>();

	public GameScoreboard(Game game)
	{
		this.game = game;
		board = manager.getNewScoreboard();
		team = board.registerNewTeam(game.getName());
		team.displayName(Colors.legacy(Colors.RED + game.getName()));
		team.setCanSeeFriendlyInvisibles(true);
		team.setAllowFriendlyFire(false);
		hudBoard = manager.getNewScoreboard();
		hudTeam = hudBoard.registerNewTeam(game.getName());
		hudTeam.displayName(Colors.legacy(Colors.RED + game.getName()));
		hudTeam.setCanSeeFriendlyInvisibles(true);
		hudTeam.setAllowFriendlyFire(false);
		objective = board.registerNewObjective(this.game.getName(), Criteria.DUMMY, Colors.legacy(Colors.RED + this.game.getName()));
		objective.setDisplaySlot(DisplaySlot.SIDEBAR);
		round = objective.getScore(Colors.RED + "Round");
		round.setScore(0);
		zombiesLeft = objective.getScore(Colors.RED + "Zombies Left");
		zombiesLeft.setScore(0);
	}

	public void addPlayer(Player player)
	{
		team.addEntry(player.getName());
		hudTeam.addEntry(player.getName());
		if(!game.isPlayerSpectating(player))
		{
			Score s = objective.getScore(player.getName());
			playerScores.put(player, s);
			for(Player pl : game.getPlayersInGame())
				if(pl.isValid())
					pl.setScoreboard(boardFor(pl));
			s.setScore(500);
		}
		game.signManager.updateGame();
	}

	public void removePlayer(Player player)
	{
		team.removeEntry(player.getName());
		hudTeam.removeEntry(player.getName());
		board.resetScores(player.getName());
		player.setScoreboard(manager.getNewScoreboard());
		playerScores.remove(player);
		game.signManager.updateGame();
	}

	private static final String LINK_ENTRY = Colors.AQUA + "Link Teleporter";

	/** Shows the teleporter link countdown on the sidebar (seconds left), or hides it with a negative value. */
	public void setLinkTimer(int seconds)
	{
		linkSeconds = seconds;
		if(seconds < 0)
			board.resetScores(LINK_ENTRY);
		else
			objective.getScore(LINK_ENTRY).setScore(seconds);
	}

	/** The teleporter link's seconds left, or -1 when none runs. */
	public int linkSeconds()
	{
		return linkSeconds;
	}

	/** Zombies still to kill this round: those still to come and those alive. */
	public int zombiesLeft()
	{
		return (game.spawnManager.getMobsToSpawn() - game.spawnManager.getMobsSpawned()) + game.spawnManager.getZombiesAlive();
	}

	/** Is this one of this game's boards (with the sidebar or without it)? */
	public boolean owns(Scoreboard scoreboard)
	{
		return scoreboard == board || scoreboard == hudBoard;
	}

	/** The board this player should have: without the sidebar while they see the no-mod HUD. */
	public Scoreboard boardFor(Player player)
	{
		return com.theprogrammingturkey.comz.util.HudPack.covers(player) ? hudBoard : board;
	}

	public void update()
	{
		round.setScore(game.getWave());
		zombiesLeft.setScore(zombiesLeft());

		for(Player player : playerScores.keySet())
			playerScores.get(player).setScore(PointManager.INSTANCE.getPlayersPoints(player));

		game.signManager.updateGame();
	}
}
