package com.theprogrammingturkey.comz.game.bus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The bus's folding doors, from bus.json: shut, the four panels of each doorway fill it edge to edge; open, they fold
 * into the bus (never out into the street) and stay in the doorway, each panel joined to the next where they fold.
 */
class BusDoorTest
{
	/** Where a panel's far edge is (its foot), posed as the plugin poses it. */
	private static Vector3f tip(BusShape.Door door, float[] p)
	{
		Vector3f along = new Quaternionf().rotateY(p[3]).transform(new Vector3f(0, 0, p[4] * door.panelLength()));
		return along.add(p[0], p[1], p[2]);
	}

	@Test
	void shutTheyFillTheDoorway()
	{
		BusShape shape = BusShape.get();
		assertEquals(2, shape.doors.size());
		for(BusShape.Door d : shape.doors)
		{
			float[][] ps = d.panels(0);
			assertEquals(d.hingeA() + 2 * d.panelLength(), tip(d, ps[1]).z, 1e-5);
			assertEquals(d.hingeB() - 2 * d.panelLength(), tip(d, ps[3]).z, 1e-5);
			for(float[] p : ps)
				assertEquals(d.hingeX(), tip(d, p).x, 1e-5);
			// in the doorway, in the bus's right side (-x)
			assertTrue(d.hingeA() > d.z0() && d.hingeB() < d.z1() && d.hingeX() < -1.3);
		}
	}

	@Test
	void openTheyFoldInwardsAndStayJoined()
	{
		BusShape shape = BusShape.get();
		for(BusShape.Door d : shape.doors)
		{
			for(double open = 0.1; open <= 1.0001; open += 0.1)
			{
				float[][] ps = d.panels(Math.toRadians(shape.doorFold) * open);
				for(int leaf = 0; leaf < 2; leaf++)
				{
					float[] first = ps[leaf * 2], second = ps[leaf * 2 + 1];
					Vector3f fold = tip(d, first);
					assertEquals(second[0], fold.x, 1e-5);
					assertEquals(second[2], fold.z, 1e-5);
					assertTrue(fold.x > d.hingeX(), "folds in");
					assertTrue(fold.x < -1.1, "not past the step");
					Vector3f end = tip(d, second);
					assertEquals(d.hingeX(), end.x, 1e-5);
					assertTrue(end.z >= d.hingeA() - 1e-5 && end.z <= d.hingeB() + 1e-5);
				}
			}
		}
	}
}
