package com.theprogrammingturkey.comz.spawning;

import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

/**
 * A match's zombies (and hellhounds, denizens) don't bump into each other: two in a doorway one block wide used to push
 * against each other and both stay stuck there. They are put on one team of the server's main scoreboard (the one the
 * server goes by for collisions, whatever scoreboard players are shown) whose members collide only with entities that
 * aren't on it: players still bump into them and can't walk through them. config.gameSettings.zombiesCollide: true turns
 * it off.
 */
public final class MobCollision
{
	private static final String TEAM = "mz_zombies";
	private static boolean cleared;

	private MobCollision()
	{
	}

	private static boolean enabled()
	{
		return !com.theprogrammingturkey.comz.COMZombies.getPlugin().getConfig().getBoolean("config.gameSettings.zombiesCollide", false);
	}

	private static Team team()
	{
		Scoreboard main = Bukkit.getScoreboardManager().getMainScoreboard();
		Team team = main.getTeam(TEAM);
		if(team == null)
			team = main.registerNewTeam(TEAM);
		// (left over from before a restart: mobs long gone)
		if(!cleared)
		{
			cleared = true;
			for(String entry : team.getEntries())
				team.removeEntry(entry);
		}
		if(team.getOption(Team.Option.COLLISION_RULE) != Team.OptionStatus.FOR_OTHER_TEAMS)
			team.setOption(Team.Option.COLLISION_RULE, Team.OptionStatus.FOR_OTHER_TEAMS);
		return team;
	}

	/** A mob of a match: no longer bumps into the others. */
	public static void add(Entity mob)
	{
		if(mob != null && enabled())
			team().addEntry(mob.getUniqueId().toString());
	}

	/** A mob gone from its match: off the team (so the team doesn't fill up with the dead). */
	public static void remove(Entity mob)
	{
		if(mob == null)
			return;
		Team team = Bukkit.getScoreboardManager().getMainScoreboard().getTeam(TEAM);
		if(team != null)
			team.removeEntry(mob.getUniqueId().toString());
	}
}
