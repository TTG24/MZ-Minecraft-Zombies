package com.theprogrammingturkey.comz.util;

import com.theprogrammingturkey.comz.COMZombies;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.nio.ByteBuffer;

/**
 * A bullet or the knife hit a block: players with the client mod are told where, and it leaves a mark there (a bullet
 * hole, a knife cut, the Ray Gun's scorch) that suits the block. Players without the mod get a puff of the block.
 * <p>
 * Wire format: the point (3 doubles), the block (3 ints), the side hit (byte: Minecraft's down, up, north, south, west,
 * east), the kind (byte: 0 bullet, 1 knife, 2 scorch, 3 red scorch: the Pack-a-Punched Ray Gun's; a mod older than
 * 1.8.12 draws it as a bullet hole), and the direction of the shot or cut (3 floats).
 */
public final class ImpactMessages
{
	public static final String CHANNEL = "tacticalmovement:impact";
	public static final byte BULLET = 0, KNIFE = 1, SCORCH = 2, SCORCH_RED = 3;
	private static final double RANGE_SQUARED = 64 * 64;

	private ImpactMessages()
	{
	}

	public static void register(COMZombies plugin)
	{
		plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
	}

	public static void send(Block block, Vector point, BlockFace face, byte kind, Vector dir)
	{
		// (the arena's invisible barriers take no mark)
		if(block.getType() == Material.BARRIER || block.getType().isAir() || face == null)
			return;
		byte side = (byte) switch(face)
		{
			case DOWN -> 0;
			case UP -> 1;
			case NORTH -> 2;
			case SOUTH -> 3;
			case WEST -> 4;
			default -> 5;
		};
		byte[] data = ByteBuffer.allocate(24 + 12 + 2 + 12).putDouble(point.getX()).putDouble(point.getY()).putDouble(point.getZ())
				.putInt(block.getX()).putInt(block.getY()).putInt(block.getZ()).put(side).put(kind)
				.putFloat((float) dir.getX()).putFloat((float) dir.getY()).putFloat((float) dir.getZ()).array();
		Location at = point.toLocation(block.getWorld());
		for(Player player : block.getWorld().getPlayers())
		{
			if(player.getLocation().distanceSquared(at) > RANGE_SQUARED)
				continue;
			if(com.theprogrammingturkey.comz.util.ModChannels.has(player, CHANNEL))
				player.sendPluginMessage(COMZombies.getPlugin(), CHANNEL, data);
			else
				player.spawnParticle(Particle.BLOCK, at.clone().add(face.getDirection().multiply(0.05)), kind == KNIFE ? 4 : 6,
						0.04, 0.04, 0.04, 0, block.getBlockData());
		}
	}

	// The material family of a hit block, for the bullet-impact sound: the same words as the client mod's decal
	// material (BlockMarks), so the sound matches the mark the hit leaves. Returns stone, metal, wood, glass, cloth,
	// snow or dirt (the soft family: dirt, sand, grass, gravel, mud and the rest).
	public static String material(Block block)
	{
		org.bukkit.NamespacedKey sk = org.bukkit.Registry.SOUNDS.getKey(block.getBlockData().getSoundGroup().getBreakSound());
		String sound = sk == null ? "" : sk.getKey(); // e.g. block.wool.break
		if(has(sound, "bricks")) // (mud bricks are bricks, not mud)
			return "stone";
		if(has(sound, "wood", "stem", "bamboo", "ladder", "bookshelf", "scaffolding", "hanging_sign", "shelf"))
			return "wood";
		if(has(sound, "metal", "copper", "anvil", "chain", "iron", "netherite", "lantern", "vault", "spawner"))
			return "metal";
		if(has(sound, "glass"))
			return "glass";
		if(has(sound, "wool", "cobweb", "sponge"))
			return "cloth";
		if(has(sound, "snow"))
			return "snow";
		if(has(sound, "gravel", "sand", "grass", "mud", "soul", "moss", "dirt", "crop", "leaves", "wart", "fungus", "root",
				"roots", "vine", "vines", "slime", "honey", "clay", "azalea", "dripleaf", "petals", "leaf_litter", "sprouts", "bush",
				"sapling", "blossom", "flower", "shrub"))
			return "dirt";
		return "stone";
	}

	private static boolean has(String sound, String... words)
	{
		// the block's own part of "block.<name>.break": "sandstone" is stone, not sand
		String[] parts = sound.split("\\.");
		String block = parts.length > 1 ? parts[1] : sound;
		for(String word : words)
		{
			if(block.equals(word) || block.startsWith(word + "_") || block.endsWith("_" + word) || block.contains("_" + word + "_"))
				return true;
		}
		return false;
	}
}
