package com.theprogrammingturkey.comz.spawning;

import com.theprogrammingturkey.comz.COMZombies;
import com.theprogrammingturkey.comz.game.Game;
import com.theprogrammingturkey.comz.game.features.Barrier;
import com.theprogrammingturkey.comz.util.PeacefulArenaMobs;
import org.bukkit.Location;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Zombie;

public class ZombieSpawner extends RoundSpawner
{
	/** A zombie spawning within this many blocks of a barrier (horizontally) always breaks that barrier. */
	private static final double SPAWNED_BESIDE_RANGE = 4;

	@Override
	public Mob spawnEntity(Game game, SpawnPoint loc, int wave)
	{
		Location location = new Location(loc.getLocation().getWorld(), loc.getLocation().getBlockX(), loc.getLocation().getBlockY(), loc.getLocation().getBlockZ());
		location.add(0.5, 0, 0.5);
		// The spawn may be far from every player, in a chunk that is not loaded: a zombie spawned there never enters the world
		com.theprogrammingturkey.comz.game.ZombieAwake.load(location);
		// Marked as rising before it enters the world, so the rise model (for players without the mod) goes on from its first tick
		Zombie zomb = ownSpawn(() -> location.getWorld().spawn(location, Zombie.class, false, z ->
		{
			PeacefulArenaMobs.prepare(z);
			// Never despawned for being far from the players: Minecraft removes such a monster, and the round counted it as gone
			z.setRemoveWhenFarAway(false);
			// Adult from the start (Minecraft rolls some zombies as babies), and marked as an arena zombie for good, so
			// MZMovementPlugin gives it the zombie model for players without the mod
			z.setAdult();
			z.setMetadata("mz_zombie", new org.bukkit.metadata.FixedMetadataValue(COMZombies.getPlugin(), true));
			z.setMetadata(com.theprogrammingturkey.comz.game.ZombieRise.META, new org.bukkit.metadata.FixedMetadataValue(COMZombies.getPlugin(), com.theprogrammingturkey.comz.game.ZombieRise.TICKS));
		}));
		COMZombies.scheduleTask(10, () ->
		{
			if(zomb.getEquipment() != null)
				zomb.getEquipment().clear();
			// (a special zombie's kind marker goes back on)
			com.theprogrammingturkey.comz.game.SpecialZombies.mark(zomb);
		});
		zomb.setAdult();
		setFallTolerance(zomb);

		float strength = ((wave * 100f) + 50) / 50f;
		// An extraction's extra zombies are a little weaker, to make up for their number
		if(game.extractionManager.isFighting())
			strength *= com.theprogrammingturkey.comz.game.managers.ExtractionManager.zombieHealth();
		setMaxHealth(zomb, strength);
		zomb.setHealth(strength);

		// Now and then (from a round on) a special one: a screamer, a giant or a soldier
		String special = com.theprogrammingturkey.comz.game.SpecialZombies.roll(game, wave);
		if(special != null)
			com.theprogrammingturkey.comz.game.SpecialZombies.apply(zomb, special, strength);

		if(game.getWave() > 4 && com.theprogrammingturkey.comz.game.SpecialZombies.maySprint(zomb)
				&& COMZombies.rand.nextInt(100) < 20 + (15 * (game.getWave() - 5)))
		{
			setSpeed(zomb, 1.25f);
			com.theprogrammingturkey.comz.game.ZombieSounds.markSprinter(zomb);
		}

		// The zombie goes to the barrier between it and the nearest player and breaks it (or, when it is already broken, walks
		// through it), and only then hunts the players. No barrier close by means it goes straight for the players.
		Barrier b = game.barrierManager.chooseBarrierFor(zomb, loc);
		if(b != null)
			b.initBarrier(zomb);

		// It digs itself up out of the ground first, frozen until it is out
		com.theprogrammingturkey.comz.game.ZombieRise.start(zomb, game.spawnManager.getNearestPlayer(zomb));

		return zomb;
	}
}
