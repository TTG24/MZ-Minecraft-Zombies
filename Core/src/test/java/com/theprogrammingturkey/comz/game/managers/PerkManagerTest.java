package com.theprogrammingturkey.comz.game.managers;

import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PerkManagerTest
{
	@Test
	void modRequiresProneEvenWhenSneaking()
	{
		for(int stance = 0; stance <= 4; stance++)
		{
			assertEquals(stance == 1, PerkManager.searching(true, stance, false));
			assertEquals(stance == 1, PerkManager.searching(true, stance, true));
			assertFalse(PerkManager.searching(false, stance, false));
			assertTrue(PerkManager.searching(false, stance, true));
		}
	}

	@Test
	void claimsBelongToEachPlayerAndMachineUntilMatchReset()
	{
		PerkManager perks = new PerkManager();
		UUID player = UUID.randomUUID(), world = UUID.randomUUID();
		assertTrue(perks.firstClaim(player, world, 223, -48, -114));
		assertFalse(perks.firstClaim(player, world, 223, -48, -114));
		assertTrue(perks.firstClaim(UUID.randomUUID(), world, 223, -48, -114));
		assertTrue(perks.firstClaim(player, world, 224, -48, -114));
		assertTrue(perks.firstClaim(player, UUID.randomUUID(), 223, -48, -114));
		perks.clearPerks();
		assertTrue(perks.firstClaim(player, world, 223, -48, -114));
	}
}
