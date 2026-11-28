package com.theprogrammingturkey.comz.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A room of an arena (/z roomadd): the part of the map a player is in, so zombies spawn only where they can reach that
 * player. A room is one or more parts; each part is an outline of corner points (block x/z, in order around the room)
 * between two heights, like a WorldEdit polygon selection (//sel poly). A plain box is a part with four corners. Several
 * parts make one room out of shapes a single outline can't give (an upper floor, a gallery).
 * <p>
 * Saved in the arena as "rooms", without a world: arena copies use the same coordinates.
 */
public class Room
{
	/** One outline between two heights (both inclusive, block y). */
	public static final class Part
	{
		private final int[] xs;
		private final int[] zs;
		public final int minY, maxY;
		public final int minX, maxX, minZ, maxZ;

		/**
		 * @param xs the corners' block x, in order around the outline (at least 3 corners)
		 * @param zs the corners' block z, same order
		 */
		public Part(int[] xs, int[] zs, int y1, int y2)
		{
			if(xs.length != zs.length || xs.length < 3)
				throw new IllegalArgumentException("A room part needs at least 3 corners");
			this.xs = xs.clone();
			this.zs = zs.clone();
			minY = Math.min(y1, y2);
			maxY = Math.max(y1, y2);
			int x1 = Integer.MAX_VALUE, x2 = Integer.MIN_VALUE, z1 = Integer.MAX_VALUE, z2 = Integer.MIN_VALUE;
			for(int i = 0; i < xs.length; i++)
			{
				x1 = Math.min(x1, xs[i]);
				x2 = Math.max(x2, xs[i]);
				z1 = Math.min(z1, zs[i]);
				z2 = Math.max(z2, zs[i]);
			}
			minX = x1;
			maxX = x2;
			minZ = z1;
			maxZ = z2;
		}

		/** A box from two opposite corners. */
		public static Part box(int x1, int y1, int z1, int x2, int y2, int z2)
		{
			int ax = Math.min(x1, x2), bx = Math.max(x1, x2), az = Math.min(z1, z2), bz = Math.max(z1, z2);
			return new Part(new int[]{ax, bx, bx, ax}, new int[]{az, az, bz, bz}, y1, y2);
		}

		public int corners()
		{
			return xs.length;
		}

		public int x(int i)
		{
			return xs[i];
		}

		public int z(int i)
		{
			return zs[i];
		}

		/**
		 * Is the block inside the outline (its edges and corners count as inside) and between the heights? Same rule as
		 * WorldEdit's polygon selection, so a room imported from //sel poly holds exactly the blocks WorldEdit shows.
		 */
		public boolean contains(int x, int y, int z)
		{
			if(y < minY || y > maxY || x < minX || x > maxX || z < minZ || z > maxZ)
				return false;
			boolean inside = false;
			int n = xs.length;
			int xOld = xs[n - 1], zOld = zs[n - 1];
			for(int i = 0; i < n; i++)
			{
				int xNew = xs[i], zNew = zs[i];
				if(xNew == x && zNew == z)
					return true;
				int x1, z1, x2, z2;
				if(xNew > xOld)
				{
					x1 = xOld;
					z1 = zOld;
					x2 = xNew;
					z2 = zNew;
				}
				else
				{
					x1 = xNew;
					z1 = zNew;
					x2 = xOld;
					z2 = zOld;
				}
				if(x1 <= x && x <= x2)
				{
					long cross = ((long) z - z1) * (x2 - x1) - ((long) z2 - z1) * (x - x1);
					if(cross == 0)
					{
						// On the line through this edge: inside when on the edge itself
						if((z1 <= z) == (z <= z2))
							return true;
					}
					else if(cross < 0 && x1 != x)
						inside = !inside;
				}
				xOld = xNew;
				zOld = zNew;
			}
			return inside;
		}

		JsonObject save()
		{
			JsonObject json = new JsonObject();
			JsonArray points = new JsonArray();
			for(int i = 0; i < xs.length; i++)
			{
				JsonArray p = new JsonArray();
				p.add(xs[i]);
				p.add(zs[i]);
				points.add(p);
			}
			json.add("points", points);
			json.addProperty("min_y", minY);
			json.addProperty("max_y", maxY);
			return json;
		}

		static Part load(JsonObject json)
		{
			JsonArray points = json.getAsJsonArray("points");
			int[] xs = new int[points.size()], zs = new int[points.size()];
			for(int i = 0; i < points.size(); i++)
			{
				JsonArray p = points.get(i).getAsJsonArray();
				xs[i] = p.get(0).getAsInt();
				zs[i] = p.get(1).getAsInt();
			}
			return new Part(xs, zs, json.get("min_y").getAsInt(), json.get("max_y").getAsInt());
		}
	}

	private String name;
	private final List<Part> parts;
	/** Ids of the zombie spawns picked by hand (/z roomspawns); null = worked out from the room's barriers. */
	private List<String> manualSpawns;

	public Room(String name, List<Part> parts)
	{
		if(parts.isEmpty())
			throw new IllegalArgumentException("A room needs at least one part");
		this.name = name;
		this.parts = List.copyOf(parts);
	}

	public String getName()
	{
		return name;
	}

	/** Only through RoomManager.renameRoom, which also re-keys the room. */
	public void setName(String name)
	{
		this.name = name;
	}

	public List<Part> getParts()
	{
		return parts;
	}

	public boolean contains(int x, int y, int z)
	{
		for(Part p : parts)
			if(p.contains(x, y, z))
				return true;
		return false;
	}

	/** Is the block in the room or within {@code margin} blocks of it (any direction, diagonals too)? */
	public boolean isNear(int x, int y, int z, int margin)
	{
		for(Part p : parts)
		{
			if(x < p.minX - margin || x > p.maxX + margin || y < p.minY - margin || y > p.maxY + margin
					|| z < p.minZ - margin || z > p.maxZ + margin)
				continue;
			for(int dx = -margin; dx <= margin; dx++)
				for(int dy = -margin; dy <= margin; dy++)
					for(int dz = -margin; dz <= margin; dz++)
						if(p.contains(x + dx, y + dy, z + dz))
							return true;
		}
		return false;
	}

	public boolean hasManualSpawns()
	{
		return manualSpawns != null;
	}

	/** The spawn ids picked by hand, or an empty list when the room works them out itself. */
	public List<String> getManualSpawns()
	{
		return manualSpawns == null ? List.of() : Collections.unmodifiableList(manualSpawns);
	}

	/** null = work them out from the room's barriers again. */
	public void setManualSpawns(List<String> ids)
	{
		manualSpawns = ids == null ? null : new ArrayList<>(ids);
	}

	public JsonObject save()
	{
		JsonObject json = new JsonObject();
		json.addProperty("name", name);
		JsonArray partsJson = new JsonArray();
		for(Part p : parts)
			partsJson.add(p.save());
		json.add("parts", partsJson);
		if(manualSpawns != null)
		{
			JsonArray spawns = new JsonArray();
			manualSpawns.forEach(spawns::add);
			json.add("spawns", spawns);
		}
		return json;
	}

	/** @throws RuntimeException when the saved room is broken (the caller skips it) */
	public static Room load(JsonObject json)
	{
		List<Part> parts = new ArrayList<>();
		for(JsonElement e : json.getAsJsonArray("parts"))
			parts.add(Part.load(e.getAsJsonObject()));
		Room room = new Room(json.get("name").getAsString(), parts);
		if(json.has("spawns") && json.get("spawns").isJsonArray())
		{
			List<String> ids = new ArrayList<>();
			for(JsonElement e : json.getAsJsonArray("spawns"))
				ids.add(e.getAsString());
			room.setManualSpawns(ids);
		}
		return room;
	}
}
