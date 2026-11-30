package com.theprogrammingturkey.comz.game.managers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The numbers behind an extraction, without a running server. */
class ExtractionRulesTest
{
	@Test
	void everyFifthRoundFromRoundFive()
	{
		for(int wave = 1; wave <= 40; wave++)
			assertEquals(wave >= 5 && wave % 5 == 0, ExtractionManager.isExtractionRound(wave, 5, 5), "round " + wave);
	}

	@Test
	void otherStartsAndSteps()
	{
		assertTrue(ExtractionManager.isExtractionRound(11, 11, 5));
		assertTrue(ExtractionManager.isExtractionRound(16, 11, 5));
		assertFalse(ExtractionManager.isExtractionRound(10, 11, 5));
		assertTrue(ExtractionManager.isExtractionRound(8, 8, 0));
		assertFalse(ExtractionManager.isExtractionRound(16, 8, 0));
		assertFalse(ExtractionManager.isExtractionRound(5, 0, 5));
	}

	@Test
	void moreThanHalfHaveToAgree()
	{
		int[] needed = {1, 1, 2, 2, 3, 3, 4, 4, 5};
		for(int players = 0; players < needed.length; players++)
			assertEquals(needed[players], ExtractionManager.votesNeeded(players), players + " players");
	}

	@Test
	void theQuotaGrowsWithThePlayers()
	{
		assertEquals(20, ExtractionManager.killQuota(1, 20, 10));
		assertEquals(50, ExtractionManager.killQuota(4, 20, 10));
		assertEquals(20, ExtractionManager.killQuota(0, 20, 10));
		assertEquals(1, ExtractionManager.killQuota(3, -50, 0));
	}
}
