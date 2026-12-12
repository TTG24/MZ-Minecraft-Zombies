package com.theprogrammingturkey.comz.config;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.logging.Level;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.theprogrammingturkey.comz.COMZombies;

public class CustomConfig
{
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private File file;

	private final COMZConfig config;

	public CustomConfig(COMZConfig config)
	{
		this.config = config;
		this.loadConfigFromExisting();
	}

	private void loadConfigFromExisting()
	{
		COMZombies plugin = COMZombies.getPlugin();

		if(file == null)
			file = new File(plugin.getDataFolder(), config.getFileName());

		File legacyFile = new File(plugin.getDataFolder(), config.getLegacyFileName());
		if(legacyFile.exists())
		{
			try
			{
				// An old-format file (from the original plugin) is only converted when there is no current file yet: the
				// conversion writes a whole new file, which would replace arenas, guns or stats already in use.
				if(file.exists() && file.length() > 0)
				{
					COMZombies.log.log(Level.WARNING, COMZombies.CONSOLE_PREFIX + "Found the old " + config.getLegacyFileName() + " next to "
							+ config.getFileName() + ": " + config.getFileName() + " is kept as it is, and the old file was moved to legacy_cache/ without converting it.");
				}
				else
				{
					if(!file.exists() && !file.createNewFile())
					{
						COMZombies.log.log(Level.SEVERE, "FAILED TO CONVERT A LEGACY FILE! {0}", new Object[]{config.getLegacyFileName()});
						return;
					}
					LegacyConfig.convertLegacyConfig(legacyFile, this);
					// Nothing converted (an empty or unreadable old file): start from the default instead of an empty file
					if(file.length() == 0)
						file.delete();
				}
				// Moved aside under a name that is free, so it can never be found (and converted) again
				File legacyCacheFolder = new File(plugin.getDataFolder(), "legacy_cache");
				if(legacyCacheFolder.exists() || legacyCacheFolder.mkdir())
				{
					File target = new File(legacyCacheFolder, config.getLegacyFileName());
					if(target.exists())
						target = new File(legacyCacheFolder, config.getLegacyFileName() + "." + System.currentTimeMillis());
					Files.move(Paths.get(legacyFile.getAbsolutePath()), Paths.get(target.getAbsolutePath()));
				}
			} catch(IOException e)
			{
				COMZombies.log.log(Level.SEVERE, COMZombies.CONSOLE_PREFIX + "Failed to convert legacy " + config.getLegacyFileName() + "!", e);
			}
		}

		if(!file.exists())
		{
			try
			{
				file.createNewFile();
				try(Reader defConfigStream = new InputStreamReader(plugin.getResource(config.getFileName()), StandardCharsets.UTF_8);
				    BufferedReader reader = new BufferedReader(defConfigStream);
				    BufferedWriter writer = new BufferedWriter(new FileWriter(file.getAbsolutePath())))
				{
					String line;
					while((line = reader.readLine()) != null)
						writer.write(line + "\n");
				}
			} catch(IOException e)
			{
				COMZombies.log.log(Level.SEVERE, COMZombies.CONSOLE_PREFIX + "Unable to load the default " + config.getFileName() + " config!", e);
			}
		}
	}

	public JsonElement getJson()
	{
		try(FileReader reader = new FileReader(file))
		{
			return JsonParser.parseReader(reader);
		} catch(IOException e)
		{
			COMZombies.log.log(Level.SEVERE, COMZombies.CONSOLE_PREFIX + "Unable to read " + config.getFileName() + "!", e);
		}
		return JsonNull.INSTANCE;
	}

	public void saveConfig(JsonObject json)
	{
		// Written beside the file and moved over it, so a crash mid-write cannot leave a half-written (or empty) file
		java.nio.file.Path target = file.toPath();
		java.nio.file.Path temp = target.resolveSibling(file.getName() + ".tmp");
		try(Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8))
		{
			GSON.toJson(json, writer);
			writer.close();
			try
			{
				Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
			} catch(java.nio.file.AtomicMoveNotSupportedException e)
			{
				Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
		} catch(IOException e)
		{
			COMZombies.log.log(Level.SEVERE, COMZombies.CONSOLE_PREFIX + "Unable to save " + config.getFileName() + "!", e);
		}
	}

	public COMZConfig getConfig()
	{
		return config;
	}

	/***
	 * Custom FileConfig calls
	 *
	 */
	public static int getInt(JsonObject json, String key, int defaultVal)
	{
		if(json.has(key))
		{
			JsonElement elem = json.get(key);
			if(elem.isJsonPrimitive())
				return elem.getAsInt();
		}
		return defaultVal;
	}

	public static double getDouble(JsonObject json, String key, double defaultVal)
	{
		if(json.has(key))
		{
			JsonElement elem = json.get(key);
			if(elem.isJsonPrimitive())
				return elem.getAsDouble();
		}
		return defaultVal;
	}

	public static String getString(JsonObject json, String key, String defaultVal)
	{
		if(json.has(key))
		{
			JsonElement elem = json.get(key);
			if(elem.isJsonPrimitive())
				return elem.getAsString();
		}
		return defaultVal;
	}

	public static boolean getBoolean(JsonObject json, String key, boolean defaultVal)
	{
		if(json.has(key))
		{
			JsonElement elem = json.get(key);
			if(elem.isJsonPrimitive())
				return elem.getAsBoolean();
		}
		return defaultVal;
	}

	public static Location getLocation(JsonObject json, String key)
	{
		JsonObject locationJson;
		if(key.isEmpty())
		{
			locationJson = json;
		}
		else
		{
			if(!json.has(key))
				return null;
			locationJson = json.get(key).getAsJsonObject();
		}

		String worldName = getString(locationJson, "world", "Undefined");
		World world = Bukkit.getWorld(worldName);
		if(world == null)
		{
			COMZombies.log.log(Level.CONFIG, "Failed to find world: {0}! And thus could not get the location!", new Object[]{worldName});
			return null;
		}
		return readLocation(locationJson, world);
	}

	public static Location getLocationNoWorld(JsonObject json, String key)
	{
		JsonObject locationJson;
		if(key.isEmpty())
		{
			locationJson = json;
		}
		else
		{
			if(!json.has(key))
				return null;
			locationJson = json.get(key).getAsJsonObject();
		}

		return readLocation(locationJson, null);
	}

	public static Location getLocationWithWorld(JsonObject json, String key, World world)
	{
		JsonObject locationJson;
		if(key.isEmpty())
		{
			locationJson = json;
		}
		else
		{
			if(!json.has(key))
				return null;
			locationJson = json.get(key).getAsJsonObject();
		}

		return readLocation(locationJson, world);
	}

	private static Location readLocation(JsonObject json, World world)
	{
		return new Location(world, getDouble(json, "x", 0), getDouble(json, "y", 0),
				getDouble(json, "z", 0), (float) getDouble(json, "yaw", 0),
				(float) getDouble(json, "pitch", 0));
	}

	/** Saves a teleport destination, including the player's facing direction. */
	public static JsonObject warpLocationToJsonNoWorld(Location loc)
	{
		JsonObject locJson = locationToJsonNoWorld(loc);
		locJson.addProperty("yaw", loc.getYaw());
		locJson.addProperty("pitch", loc.getPitch());
		return locJson;
	}

	public static JsonObject locationToJson(Location loc)
	{
		JsonObject locJson = locationToJsonNoWorld(loc);
		locJson.addProperty("world", loc.getWorld() != null ? loc.getWorld().getName() : "NULL");
		return locJson;
	}

	public static JsonObject locationToJsonNoWorld(Location loc)
	{
		JsonObject locJson = new JsonObject();
		locJson.addProperty("x", loc.getX());
		locJson.addProperty("y", loc.getY());
		locJson.addProperty("z", loc.getZ());
		return locJson;
	}
}
