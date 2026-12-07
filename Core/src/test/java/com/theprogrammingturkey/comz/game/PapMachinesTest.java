package com.theprogrammingturkey.comz.game;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * Which way a Pack-a-Punch made of two enchanting tables faces: towards whoever placed the second table. If this is wrong
 * the machine turns its back on the players.
 */
class PapMachinesTest
{
	// Tables at x 10 and 11, z 20 (along x): the long sides are north (z < 20) and south (z > 21)
	@Test
	void alongXFacesTheSideThePlacerStoodOn()
	{
		assertEquals("north", PapMachines.facing(10, 20, false, 11.0, 18.2, 0, 1), "standing north of the pair");
		assertEquals("south", PapMachines.facing(10, 20, false, 10.4, 22.7, 0, -1), "standing south of the pair");
		// Off to one end but still a little to the south: still south
		assertEquals("south", PapMachines.facing(10, 20, false, 13.5, 21.4, -1, 0), "south of its middle, off the end");
	}

	// Tables at z 5 and 6, x -71 (along z, like the ver arena's): the long sides are west (x < -71) and east (x > -70)
	@Test
	void alongZFacesTheSideThePlacerStoodOn()
	{
		assertEquals("west", PapMachines.facing(-71, 5, true, -72.6, 6.0, 1, 0), "standing west of the pair");
		assertEquals("east", PapMachines.facing(-71, 5, true, -68.9, 5.5, -1, 0), "standing east of the pair");
	}

	/**
	 * The model's turn for each facing. Item displays draw their item turned half round, so a turn of 0 shows the model's
	 * front (-z) to the south: the first version turned west-facing machines to face east (seen in game, 2026-12-07).
	 */
	@Test
	void theModelsFrontIsTurnedToTheFacing()
	{
		assertEquals(0.0, PapMachines.yawToward(0, 1), 1e-6, "south");
		assertEquals(Math.PI, Math.abs(PapMachines.yawToward(0, -1)), 1e-6, "north");
		assertEquals(Math.PI / 2, PapMachines.yawToward(1, 0), 1e-6, "east");
		assertEquals(-Math.PI / 2, PapMachines.yawToward(-1, 0), 1e-6, "west");
	}

	@Test
	void inLineWithThePairTheLookDecides()
	{
		// Standing off the east end of an x pair, right in line with it: looking a little north (towards -z), so the
		// placer is on the south side of where they look: the front is south
		assertEquals("south", PapMachines.facing(10, 20, false, 14.0, 20.5, -1, -0.3));
		assertEquals("north", PapMachines.facing(10, 20, false, 14.0, 20.5, -1, 0.3));
		// The same for a z pair, standing off its south end, looking a little west
		assertEquals("east", PapMachines.facing(-71, 5, true, -70.5, 9.0, -0.3, -1));
	}
}
