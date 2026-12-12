package com.theprogrammingturkey.comz.game.features;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class DoorwayCentresTest
{
	@Test
	void oneDoorwayIsItsMiddle()
	{
		// tzit door 0: an iron door, both halves of two of them
		List<double[]> c = Door.doorwayCentres(List.of(new int[]{88, 0, -32}, new int[]{88, 1, -33}, new int[]{88, 0, -33},
				new int[]{88, 1, -32}), 4);
		assertEquals(1, c.size());
		assertEquals(88.5, c.get(0)[0], 1e-9);
		assertEquals(1.0, c.get(0)[1], 1e-9);
		assertEquals(-32.0, c.get(0)[2], 1e-9);
	}

	@Test
	void twoDoorwaysFarApartEachGetTheirOwn()
	{
		// tzit door 1: two double iron doors 11 blocks apart; the middle of them all was in neither
		List<double[]> c = Door.doorwayCentres(List.of(new int[]{-190, 3, -5}, new int[]{-191, 4, -5}, new int[]{-191, 3, -5},
				new int[]{-190, 4, -5}, new int[]{-197, 4, 6}, new int[]{-196, 3, 6}, new int[]{-197, 3, 6}, new int[]{-196, 4, 6}), 4);
		assertEquals(2, c.size());
		double[] a = c.get(0)[2] < 0 ? c.get(0) : c.get(1), b = c.get(0)[2] < 0 ? c.get(1) : c.get(0);
		assertEquals(-190.0, a[0], 1e-9);
		assertEquals(-4.5, a[2], 1e-9);
		assertEquals(-196.0, b[0], 1e-9);
		assertEquals(6.5, b[2], 1e-9);
	}

	@Test
	void aGapInADoorwayKeepsItOne()
	{
		List<double[]> c = Door.doorwayCentres(List.of(new int[]{0, 0, 0}, new int[]{2, 0, 0}, new int[]{4, 0, 0}), 4);
		assertEquals(1, c.size());
		assertEquals(2.5, c.get(0)[0], 1e-9);
	}

	@Test
	void biggestFirstAndNoMoreThanMax()
	{
		List<double[]> c = Door.doorwayCentres(List.of(new int[]{0, 0, 0}, new int[]{20, 0, 0}, new int[]{21, 0, 0},
				new int[]{40, 0, 0}, new int[]{60, 0, 0}), 2);
		assertEquals(2, c.size());
		assertEquals(21.0, c.get(0)[0], 1e-9);
	}
}
