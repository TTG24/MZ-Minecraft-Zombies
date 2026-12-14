package com.theprogrammingturkey.comz.game;

import java.io.IOException;
import java.util.Set;

import org.bukkit.World;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.entity.BaseEntity;
import com.sk89q.worldedit.entity.Entity;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.function.operation.ForwardExtentCopy;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;

/** One live map snapshot per template, reused for every slot. Requires WorldEdit or FAWE. */
public final class ArenaSelectionCopy implements AutoCloseable
{
	/**
	 * Entity types copied into instances: decoration only (armor stands, paintings, item frames, displays, boats, minecarts...).
	 * No mobs or animals at all: copying live mobs (rabbits...) into every copy failed for many of them, and an arena copy
	 * only needs its build and its decorations.
	 */
	private static final Set<String> DECOR_ENTITIES = Set.of(
			"armor_stand", "painting", "item_frame", "glow_item_frame", "leash_knot", "end_crystal",
			"item_display", "block_display", "text_display", "interaction", "mannequin");

	/** True when the entity is not decoration, so it is not snapshotted into instances. */
	private static boolean isExcluded(Entity entity)
	{
		var type = entity.getType();
		if(type == null)
			return true; // Unknown type; safer to leave it out than to bake it into every copy.
		String name = type.getName();
		int ns = name.indexOf(':');
		String n = ns >= 0 ? name.substring(ns + 1) : name;
		return !(DECOR_ENTITIES.contains(n) || n.contains("minecart") || n.endsWith("boat") || n.endsWith("_raft"));
	}

	private final Clipboard clipboard;
	private ArenaSelectionCopy(Clipboard clipboard) { this.clipboard = clipboard; }

	@Override public void close()
	{
		// FAWE may back a clipboard with temporary files; ordinary WorldEdit needs no cleanup.
		if(clipboard instanceof AutoCloseable resource)
			try { resource.close(); }
			catch(Exception failure) { com.theprogrammingturkey.comz.COMZombies.log.log(java.util.logging.Level.WARNING, () -> "Could not close arena clipboard: " + failure.getMessage()); }
	}

	public static ArenaSelectionCopy capture(Game template) throws IOException
	{
		var min = template.arena.getMin();
		var max = template.arena.getMax();
		// A corner set below the bottom of the world (or above its top) just means "all the way down/up"
		org.bukkit.World w = template.getWorld();
		int lowY = w.getMinHeight(), highY = w.getMaxHeight() - 1;
		CuboidRegion region = new CuboidRegion(BukkitAdapter.adapt(w),
				BlockVector3.at(min.getBlockX(), Math.max(lowY, Math.min(highY, min.getBlockY())), min.getBlockZ()),
				BlockVector3.at(max.getBlockX(), Math.max(lowY, Math.min(highY, max.getBlockY())), max.getBlockZ()));
		long limit = com.theprogrammingturkey.comz.COMZombies.getPlugin().getConfig().getLong("config.instances.maxCopyBlocks", 5000000L);
		if(region.getVolume() > limit)
			throw new IOException("Arena box contains " + region.getVolume() + " blocks; exceeds config.instances.maxCopyBlocks=" + limit);
		validateLocations(template.saveGame(), region, "arena");
		ArenaSelectionCopy captured = null;
		try
		{
			Clipboard snapshot = new BlockArrayClipboard(region);
			captured = new ArenaSelectionCopy(snapshot);
			snapshot.setOrigin(region.getMinimumPoint());
			ForwardExtentCopy copy = new ForwardExtentCopy(BukkitAdapter.adapt(template.getWorld()), region, snapshot, region.getMinimumPoint());
			// Blocks+biomes come from the ForwardExtentCopy. Entities are snapshotted separately
			// below instead: running FAWE's own entity retrieval against a raw BukkitWorld warns
			// about a missing IQueueExtent and only sees loaded chunks, while collecting them
			// explicitly lets us filter out live mobs, items and projectiles.
			copy.setCopyingEntities(false);
			copy.setCopyingBiomes(true);
			Operations.complete(copy);
			int skipped = 0;
			for(Entity entity : BukkitAdapter.adapt(template.getWorld()).getEntities(region))
			{
				if(isExcluded(entity))
					continue;
				// FAWE's adapter wraps a live entity in a lazy BaseEntity whose NBT is only
				// computed on first getNbt() call, via a version-specific NMS bridge that can
				// fail silently and yield null. Resolve it now, while the entity is live: an
				// entity we cannot serialize is skipped instead of crashing every paste.
				BaseEntity state = entity.getState();
				if(state == null || state.getNbt() == null)
				{
					skipped++;
					continue;
				}
				// ClipboardEntity requires the location's world to be the clipboard itself,
				// so re-anchor the entity's (WorldEdit-space) coordinates on the snapshot.
				var loc = entity.getLocation();
				((BlockArrayClipboard) snapshot).createEntity(
						new com.sk89q.worldedit.util.Location(snapshot, loc.x(), loc.y(), loc.z(), loc.getYaw(), loc.getPitch()),
						state);
			}
			if(skipped > 0)
			{
				final int skippedCount = skipped;
				final String templateName = template.getName();
				com.theprogrammingturkey.comz.COMZombies.log.log(java.util.logging.Level.WARNING,
						() -> "Instance snapshot: skipped " + skippedCount + " entity(ies) in " + templateName
								+ " that could not be serialized by WorldEdit/FAWE (e.g. unsupported on this server version).");
			}
			return captured;
		}
		catch(Exception | LinkageError failure)
		{
			if(captured != null) captured.close();
			throw new IOException("Could not capture arena selection", failure);
		}
	}

	static void validateLocations(JsonElement value, CuboidRegion region, String path) throws IOException
	{
		if(value.isJsonObject())
		{
			JsonObject object = value.getAsJsonObject();
			if(object.has("x") && object.has("y") && object.has("z"))
			{
				BlockVector3 point = BlockVector3.at((int) Math.floor(object.get("x").getAsDouble()),
						(int) Math.floor(object.get("y").getAsDouble()), (int) Math.floor(object.get("z").getAsDouble()));
				if(!region.contains(point))
					throw new IOException(path + " at " + point + " is outside the arena copy box. Expand the arena's two corners to include it.");
			}
			for(var entry : object.entrySet())
			{
				// The corners themselves may sit past the world's height (the copy box is clamped to it)
				if(path.endsWith("save_data") && (entry.getKey().equals("p1") || entry.getKey().equals("p2")))
					continue;
				validateLocations(entry.getValue(), region, path + "." + entry.getKey());
			}
		}
		else if(value.isJsonArray())
		{
			int index = 0;
			for(JsonElement element : value.getAsJsonArray()) validateLocations(element, region, path + "[" + index++ + "]");
		}
	}

	/**
	 * Splits the arena box into about {@code parts} slabs along its longest side, so a copy can be pasted a slab per tick
	 * (a whole paste at once stalls the server for a moment).
	 */
	public java.util.List<CuboidRegion> slices(int parts)
	{
		var region = clipboard.getRegion();
		BlockVector3 min = region.getMinimumPoint(), max = region.getMaximumPoint();
		boolean alongX = max.x() - min.x() >= max.z() - min.z();
		int from = alongX ? min.x() : min.z(), to = alongX ? max.x() : max.z();
		int length = to - from + 1;
		int n = Math.max(1, Math.min(parts, length));
		java.util.List<CuboidRegion> out = new java.util.ArrayList<>(n);
		for(int i = 0; i < n; i++)
		{
			int a = from + (int) ((long) length * i / n), b = from + (int) ((long) length * (i + 1) / n) - 1;
			if(b < a)
				continue;
			out.add(alongX
					? new CuboidRegion(BlockVector3.at(a, min.y(), min.z()), BlockVector3.at(b, max.y(), max.z()))
					: new CuboidRegion(BlockVector3.at(min.x(), min.y(), a), BlockVector3.at(max.x(), max.y(), b)));
		}
		return out;
	}

	/** Pastes one slab (blocks and biomes, no entities) at the same coordinates. */
	public void pasteSlice(World destination, CuboidRegion slice) throws IOException
	{
		try(var session = pasteSession(destination))
		{
			ForwardExtentCopy copy = new ForwardExtentCopy(clipboard, slice, session, slice.getMinimumPoint());
			copy.setCopyingEntities(false);
			copy.setCopyingBiomes(true);
			Operations.complete(copy);
		}
		catch(Exception failure) { throw new IOException("Could not paste arena slice", failure); }
	}

	/**
	 * Starts pasting one slab off the server thread, on FAWE's own workers (the paste used to run on the server thread and
	 * was most of its work while copies were made: a slab of a large arena cost hundreds of ms). Without FAWE (plain
	 * WorldEdit cannot edit off the server thread) the slab is pasted right here and an already finished result is
	 * returned. Only one slab of a snapshot is ever in flight: the clipboard is read by one paste at a time.
	 */
	public java.util.concurrent.Future<?> pasteSliceAsync(World destination, CuboidRegion slice)
	{
		if(org.bukkit.Bukkit.getPluginManager().isPluginEnabled("FastAsyncWorldEdit"))
			return FaweAsync.submit(() -> { pasteSlice(destination, slice); return null; });
		try
		{
			pasteSlice(destination, slice);
			return java.util.concurrent.CompletableFuture.completedFuture(null);
		}
		catch(IOException failure) { return java.util.concurrent.CompletableFuture.failedFuture(failure); }
	}

	/** Kept in its own class so FAWE's classes are only loaded when FAWE is installed. */
	private static final class FaweAsync
	{
		static java.util.concurrent.Future<?> submit(java.util.concurrent.Callable<Object> work)
		{
			return com.fastasyncworldedit.core.Fawe.instance().getQueueHandler().async(work);
		}
	}

	/**
	 * An edit session for pasting a copy: no undo history (FAWE otherwise saves an undo file for every paste, hundreds of
	 * MB that are never used, since a copy is thrown away, never undone).
	 */
	private static com.sk89q.worldedit.EditSession pasteSession(World destination)
	{
		return WorldEdit.getInstance().newEditSessionBuilder().world(BukkitAdapter.adapt(destination))
				.changeSetNull().limitUnlimited().build();
	}

	/**
	 * Places the snapshotted decor entities (armor stands, item frames...) once every slab is pasted. Done with the same copy
	 * the full paste uses (which placed them fine), with a mask that matches no block, so only the entities are copied.
	 * (Creating them one by one failed with "Error creating entity" for every one.) Runs on the server thread.
	 */
	public void pasteEntities(World destination) throws IOException
	{
		if(clipboard.getEntities().isEmpty())
			return;
		// The chunks they go in are loaded first (placing an entity in a chunk that is not loaded fails)
		for(Entity entity : clipboard.getEntities())
		{
			var loc = entity.getLocation();
			destination.getChunkAt((int) Math.floor(loc.x()) >> 4, (int) Math.floor(loc.z()) >> 4);
		}
		try(var session = pasteSession(destination))
		{
			ForwardExtentCopy copy = new ForwardExtentCopy(clipboard, clipboard.getRegion(), session, clipboard.getOrigin());
			copy.setSourceMask(com.sk89q.worldedit.function.mask.Masks.alwaysFalse());
			copy.setCopyingEntities(true);
			copy.setCopyingBiomes(false);
			Operations.complete(copy);
		}
		catch(Exception failure) { throw new IOException("Could not place arena entities", failure); }
	}

	public void paste(World destination) throws IOException
	{
		// Pasting with a direct ForwardExtentCopy (clipboard -> world) instead of a
		// ClipboardHolder is deliberate. A ClipboardHolder is Closeable, and closing it
		// would call Clipboard.close() on the shared snapshot, releasing FAWE's disk-backed
		// buffer. This snapshot is pasted once per instance slot, so it must stay open
		// until every slot is done; only the EditSession is closed here, and the single
		// shared clipboard is closed exactly once by the caller (ArenaInstances).
		try(var session = pasteSession(destination))
		{
			ForwardExtentCopy copy = new ForwardExtentCopy(clipboard, clipboard.getRegion(), session, clipboard.getOrigin());
			// Entity copying is safe here: the source is the clipboard (which FAWE never warns
			// about) and it already holds exactly the entities capture() snapshotted, so this
			// does not depend on which chunks are loaded when the instance is pasted.
			copy.setCopyingEntities(true);
			copy.setCopyingBiomes(true);
			Operations.complete(copy);
		}
		catch(Exception failure) { throw new IOException("Could not paste arena selection", failure); }
	}
}
