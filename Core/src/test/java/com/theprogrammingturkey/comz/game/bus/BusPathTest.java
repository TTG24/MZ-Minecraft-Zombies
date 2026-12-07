package com.theprogrammingturkey.comz.game.bus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * The bus's route as a curve: it must run smoothly through the points it was given, close back on itself, bend the right
 * way (or the body leans the wrong way and the front wheels steer out of the bend), and slow the bus for the bends.
 */
class BusPathTest
{
	/** Eight points on a circle of radius 20 round (100, 64, 100), anticlockwise seen from above (x east, z south). */
	private static BusPath circle(boolean anticlockwise)
	{
		List<double[]> pts = new ArrayList<>();
		for(int i = 0; i < 8; i++)
		{
			double a = (anticlockwise ? -1 : 1) * i * Math.PI / 4;
			pts.add(new double[]{100 + 20 * Math.cos(a), 64, 100 + 20 * Math.sin(a)});
		}
		return new BusPath(pts);
	}

	@Test
	void runsThroughItsPointsAndClosesOnItself()
	{
		BusPath path = circle(false);
		assertEquals(2 * Math.PI * 20, path.length(), 1.0, "about a circle's length round");
		double[] start = path.pos(0), again = path.pos(path.length());
		assertEquals(start[0], again[0], 1e-6);
		assertEquals(start[2], again[2], 1e-6);
		for(int i = 0; i < 8; i++)
		{
			double[] p = path.pos(path.nodeS(i));
			double a = i * Math.PI / 4;
			assertEquals(100 + 20 * Math.cos(a), p[0], 0.15, "point " + i);
			assertEquals(100 + 20 * Math.sin(a), p[2], 0.15, "point " + i);
			assertEquals(64, p[1], 1e-9);
		}
		// every point of the curve about 20 from the middle
		for(double s = 0; s < path.length(); s += 0.7)
		{
			double[] p = path.pos(s);
			assertEquals(20, Math.hypot(p[0] - 100, p[2] - 100), 0.6, "at " + s);
		}
	}

	@Test
	void bendsTheRightWay()
	{
		// x east, z south: going from angle 0 to 45 degrees (cos, sin) runs clockwise seen from above, which, the way the
		// bus goes, is a turn to its right
		BusPath right = circle(false), left = circle(true);
		for(double s = 0; s < right.length(); s += 3)
		{
			assertEquals(-1.0 / 20, right.curvature(s), 0.01, "turning right at " + s);
			assertEquals(1.0 / 20, left.curvature(s), 0.01, "turning left at " + s);
		}
		// at the start (angle 0, x = 120) the clockwise circle heads south
		double[] h = right.heading(0);
		assertEquals(0, h[0], 0.05);
		assertEquals(1, h[1], 0.05);
	}

	@Test
	void slowsForBends()
	{
		BusPath path = circle(false);
		// a radius of 20 taken at 2.2 blocks/s² sideways: about 6.6 blocks/s
		double limit = path.speedLimit(0, 10, 2.2, 2.5);
		assertEquals(Math.sqrt(2.2 * 20), limit, 0.6);
		assertTrue(path.speedLimit(0, 4, 2.2, 2.5) <= 4, "never over the top speed");
	}

	@Test
	void straightRoadsDontSlowIt()
	{
		// a long thin loop: two long straights joined by tight ends
		List<double[]> pts = new ArrayList<>();
		pts.add(new double[]{0, 64, 0});
		pts.add(new double[]{100, 64, 0});
		pts.add(new double[]{200, 64, 0});
		pts.add(new double[]{200, 64, 20});
		pts.add(new double[]{100, 64, 20});
		pts.add(new double[]{0, 64, 20});
		BusPath path = new BusPath(pts);
		assertEquals(7.0, path.speedLimit(path.nodeS(1) - 20, 7, 2.2, 2.5), 1e-6, "mid-straight, far from either end");
		assertTrue(path.speedLimit(path.nodeS(2) + 5, 7, 2.2, 2.5) < 7, "slower round the end");
	}
}
