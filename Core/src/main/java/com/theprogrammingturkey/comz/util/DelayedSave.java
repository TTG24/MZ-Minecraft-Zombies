package com.theprogrammingturkey.comz.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

import com.theprogrammingturkey.comz.COMZombies;

/**
 * Saves that are asked for in bursts (every sign of a copied arena, every setting a player clicks): each owner's save runs
 * once, 2 seconds after the first ask, however many follow. Everything waiting is written when the plugin shuts down.
 */
public final class DelayedSave
{
	private static final Map<Object, Runnable> PENDING = new LinkedHashMap<>();

	private DelayedSave()
	{
	}

	public static void request(Object owner, Runnable save)
	{
		boolean first = PENDING.put(owner, save) == null;
		if(!first)
			return;
		if(COMZombies.getPlugin() == null || !COMZombies.getPlugin().isEnabled())
		{
			run(owner);
			return;
		}
		COMZombies.scheduleTask(40, () -> run(owner));
	}

	private static void run(Object owner)
	{
		Runnable save = PENDING.remove(owner);
		if(save != null)
			save.run();
	}

	/** Writes everything waiting now (shutdown). */
	public static void flushAll()
	{
		for(Object owner : new ArrayList<>(PENDING.keySet()))
			run(owner);
	}
}
