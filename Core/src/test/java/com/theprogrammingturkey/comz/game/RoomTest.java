package com.theprogrammingturkey.comz.game;

import com.sk89q.worldedit.math.BlockVector2;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Polygonal2DRegion;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoomTest
{
	/** The L-shaped room from the owner's sketch: an upper box and a taller box below it to the right. */
	private static Room.Part lShape()
	{
		return new Room.Part(new int[]{0, 10, 10, 2, 2, 0}, new int[]{0, 0, 12, 12, 4, 4}, 64, 68);
	}

	@Test
	void lShapeHoldsItsBlocksOnly()
	{
		Room.Part p = lShape();
		assertTrue(p.contains(1, 65, 1));      // upper box
		assertTrue(p.contains(8, 65, 10));     // lower right box
		assertTrue(p.contains(0, 64, 0));      // a corner
		assertTrue(p.contains(2, 66, 8));      // on an edge
		assertFalse(p.contains(1, 65, 8));     // the cut-out (where the door's other room is)
		assertFalse(p.contains(5, 63, 5));     // below the floor
		assertFalse(p.contains(5, 69, 5));     // above the ceiling
		assertFalse(p.contains(11, 65, 5));    // outside
	}

	@Test
	void sameBlocksAsWorldEditPolygon()
	{
		Random random = new Random(42);
		for(int shape = 0; shape < 200; shape++)
		{
			int n = 3 + random.nextInt(6);
			int[] xs = new int[n], zs = new int[n];
			List<BlockVector2> points = new ArrayList<>();
			for(int i = 0; i < n; i++)
			{
				xs[i] = random.nextInt(21) - 10;
				zs[i] = random.nextInt(21) - 10;
				points.add(BlockVector2.at(xs[i], zs[i]));
			}
			Room.Part part = new Room.Part(xs, zs, 0, 3);
			for(int x = -12; x <= 12; x++)
				for(int z = -12; z <= 12; z++)
					for(int y = -1; y <= 4; y++)
						assertEquals(Polygonal2DRegion.contains(points, 0, 3, BlockVector3.at(x, y, z)), part.contains(x, y, z),
								"shape " + shape + " at " + x + "," + y + "," + z);
		}
	}

	@Test
	void boxFromTwoCorners()
	{
		Room.Part box = Room.Part.box(5, 70, -3, 1, 66, 2);
		assertEquals(4, box.corners());
		assertTrue(box.contains(1, 66, -3));
		assertTrue(box.contains(5, 70, 2));
		assertTrue(box.contains(3, 68, 0));
		assertFalse(box.contains(6, 68, 0));
		assertFalse(box.contains(3, 71, 0));
	}

	@Test
	void roomOfSeveralPartsAndNearness()
	{
		Room room = new Room("hall", List.of(lShape(), Room.Part.box(20, 70, 0, 24, 74, 4)));
		assertTrue(room.contains(22, 72, 2));
		assertTrue(room.contains(1, 65, 1));
		assertFalse(room.contains(15, 65, 2));
		// A window in the wall just outside the outline belongs to it; one two blocks out does not
		assertTrue(room.isNear(11, 66, 5, 1));
		assertFalse(room.isNear(12, 66, 5, 1));
		assertTrue(room.isNear(1, 65, 1, 0));
	}

	@Test
	void savesAndLoads()
	{
		Room room = new Room("start", List.of(lShape(), Room.Part.box(0, 70, 0, 3, 72, 3)));
		Room again = Room.load(room.save());
		assertEquals("start", again.getName());
		assertEquals(2, again.getParts().size());
		assertFalse(again.hasManualSpawns());
		for(int x = -1; x <= 11; x++)
			for(int z = -1; z <= 13; z++)
				for(int y = 63; y <= 73; y++)
					assertEquals(room.contains(x, y, z), again.contains(x, y, z));

		room.setManualSpawns(List.of("a1", "b2"));
		Room picked = Room.load(room.save());
		assertTrue(picked.hasManualSpawns());
		assertEquals(List.of("a1", "b2"), picked.getManualSpawns());

		room.setManualSpawns(List.of());
		assertTrue(Room.load(room.save()).hasManualSpawns());
	}

	@Test
	void rejectsShapesThatAreNotRooms()
	{
		assertThrows(IllegalArgumentException.class, () -> new Room.Part(new int[]{0, 1}, new int[]{0, 1}, 0, 1));
		assertThrows(IllegalArgumentException.class, () -> new Room("x", List.of()));
	}
}
