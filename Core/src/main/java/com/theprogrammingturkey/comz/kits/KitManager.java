package com.theprogrammingturkey.comz.kits;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.theprogrammingturkey.comz.config.ConfigManager;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.config.COMZConfig;
import org.bukkit.entity.Player;

import com.theprogrammingturkey.comz.game.GameManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

public class KitManager
{
	private static final Kit ERROR_KIT = new Kit();
	private static final List<Kit> kits = new ArrayList<>();
	private static final Map<Player, Kit> selectedKits = new HashMap<>();

	private KitManager()
	{

	}

	public static Kit getKit(String name)
	{
		for(Kit k : kits)
			if(k.getName().equalsIgnoreCase(name))
				return k;
		return ERROR_KIT;
	}

	public static void loadKits()
	{
		JsonElement jsonElement = ConfigManager.getConfig(COMZConfig.KITS).getJson();
		if(jsonElement.isJsonNull())
		{
			COMZombies.log.log(Level.SEVERE, "Failed to load the kits from the kits config!");
			return;
		}
		JsonObject jsonObject = jsonElement.getAsJsonObject();
		kits.clear(); // a reload would otherwise add every kit a second time
		for(Map.Entry<String, JsonElement> kitJson : jsonObject.entrySet())
		{
			if(kitJson.getValue().isJsonObject())
			{
				Kit kit = new Kit(kitJson.getKey());
				kit.load(kitJson.getValue().getAsJsonObject());
				kits.add(kit);
			}
		}
	}

	public static void giveOutKits(Game game)
	{
		for(Map.Entry<Player, Kit> e : new ArrayList<>(selectedKits.entrySet()))
			if(GameManager.INSTANCE.getGame(e.getKey()) == game)
				e.getValue().givePlayerStartingItems(e.getKey());
	}

	public static void giveOutKitRoundRewards(Game game)
	{
		for(Map.Entry<Player, Kit> e : new ArrayList<>(selectedKits.entrySet()))
			if(GameManager.INSTANCE.getGame(e.getKey()) == game)
				e.getValue().handOutRoundRewards(game.getWave() - 1, e.getKey());
	}

	/** Forgets the kits picked in this match (and any picked by players who have since left), so they don't carry into the next one. */
	public static void clearSelections(Game game)
	{
		selectedKits.keySet().removeIf(p -> !p.isOnline() || GameManager.INSTANCE.getGame(p) == game || GameManager.INSTANCE.getGame(p) == null);
	}

	public static void addPlayersSelectedKit(Player player, Kit kit)
	{
		selectedKits.put(player, kit);
	}
}
