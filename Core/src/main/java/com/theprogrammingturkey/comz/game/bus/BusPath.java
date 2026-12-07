package com.theprogrammingturkey.comz.game.bus;

import java.util.ArrayList;
import java.util.List;

/**
 * A bus route as a smooth closed curve through its points (centripetal Catmull-Rom, which never overshoots or loops at
 * sharp corners), sampled every {@link #STEP} blocks along its length. Distances along it ("s") run from 0 at the first
 * point round to {@link #length()}, and wrap.
 */
public final class BusPath
{
	public static final double STEP = 0.25;

	private final double[] xs, ys, zs;
	/** Signed curvature at each sample (1/blocks): positive bending to the left (the way of travel). */
	private final double[] curve;
	private final int n;
	private final double length;
	/** Where along the curve each of the route's points is. */
	private final double[] nodeS;

	/** pts: the route's points in order (x, y, z each); the curve closes from the last back to the first. At least 3. */
	public BusPath(List<double[]> pts)
	{
		if(pts.size() < 3)
			throw new IllegalArgumentException("A bus route needs at least 3 points");
		int m = pts.size();
		List<double[]> dense = new ArrayList<>();
		List<Double> denseS = new ArrayList<>();
		nodeS = new double[m];
		double s = 0;
		double[] last = null;
		for(int i = 0; i < m; i++)
		{
			double[] p0 = pts.get((i - 1 + m) % m), p1 = pts.get(i), p2 = pts.get((i + 1) % m), p3 = pts.get((i + 2) % m);
			double chord = dist(p1, p2);
			int steps = Math.max(8, (int) Math.ceil(chord / 0.05));
			for(int k = 0; k < steps; k++)
			{
				double[] q = catmullRom(p0, p1, p2, p3, k / (double) steps);
				if(last != null)
					s += dist(last, q);
				if(k == 0)
					nodeS[i] = s;
				dense.add(q);
				denseS.add(s);
				last = q;
			}
		}
		// back to the start
		s += dist(last, dense.get(0));
		length = s;
		n = Math.max(4, (int) Math.round(length / STEP));
		double step = length / n;
		xs = new double[n];
		ys = new double[n];
		zs = new double[n];
		int j = 0;
		for(int i = 0; i < n; i++)
		{
			double target = i * step;
			while(j + 1 < dense.size() && denseS.get(j + 1) < target)
				j++;
			double[] a = dense.get(j), b = j + 1 < dense.size() ? dense.get(j + 1) : dense.get(0);
			double sa = denseS.get(j), sb = j + 1 < dense.size() ? denseS.get(j + 1) : length;
			double t = sb > sa ? (target - sa) / (sb - sa) : 0;
			xs[i] = a[0] + (b[0] - a[0]) * t;
			ys[i] = a[1] + (b[1] - a[1]) * t;
			zs[i] = a[2] + (b[2] - a[2]) * t;
		}
		double[] raw = new double[n];
		int span = Math.max(1, (int) Math.round(1.0 / step));
		for(int i = 0; i < n; i++)
		{
			double[] h0 = headingAt(i - span), h1 = headingAt(i + span);
			// turning left (seen from above, x east and z south) is a negative cross product
			double cross = h0[0] * h1[1] - h0[1] * h1[0];
			double dot = h0[0] * h1[0] + h0[1] * h1[1];
			raw[i] = -Math.atan2(cross, dot) / (2 * span * step);
		}
		// The curve bends hardest right at its points (it is smooth, but its bend jumps there): averaged over a few blocks,
		// the bus steers, leans and slows for a bend smoothly rather than in a jolt at each point (over about its wheelbase:
		// it couldn't follow a quicker change anyway)
		curve = new double[n];
		int window = Math.max(1, (int) Math.round(4.0 / step));
		double sum = 0;
		for(int k = -window; k <= window; k++)
			sum += raw[Math.floorMod(k, n)];
		for(int i = 0; i < n; i++)
		{
			curve[i] = sum / (2 * window + 1);
			sum += raw[Math.floorMod(i + window + 1, n)] - raw[Math.floorMod(i - window, n)];
		}
	}

	private double[] headingAt(int i)
	{
		int a = Math.floorMod(i - 1, n), b = Math.floorMod(i + 1, n);
		double dx = xs[b] - xs[a], dz = zs[b] - zs[a];
		double l = Math.sqrt(dx * dx + dz * dz);
		return l < 1e-9 ? new double[]{0, 1} : new double[]{dx / l, dz / l};
	}

	private static double dist(double[] a, double[] b)
	{
		double dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	/** Centripetal Catmull-Rom between p1 and p2 (t 0..1). */
	static double[] catmullRom(double[] p0, double[] p1, double[] p2, double[] p3, double t)
	{
		double t0 = 0;
		double t1 = t0 + Math.max(1e-4, Math.sqrt(dist(p0, p1)));
		double t2 = t1 + Math.max(1e-4, Math.sqrt(dist(p1, p2)));
		double t3 = t2 + Math.max(1e-4, Math.sqrt(dist(p2, p3)));
		double u = t1 + (t2 - t1) * t;
		double[] out = new double[3];
		for(int c = 0; c < 3; c++)
		{
			double a1 = (t1 - u) / (t1 - t0) * p0[c] + (u - t0) / (t1 - t0) * p1[c];
			double a2 = (t2 - u) / (t2 - t1) * p1[c] + (u - t1) / (t2 - t1) * p2[c];
			double a3 = (t3 - u) / (t3 - t2) * p2[c] + (u - t2) / (t3 - t2) * p3[c];
			double b1 = (t2 - u) / (t2 - t0) * a1 + (u - t0) / (t2 - t0) * a2;
			double b2 = (t3 - u) / (t3 - t1) * a2 + (u - t1) / (t3 - t1) * a3;
			out[c] = (t2 - u) / (t2 - t1) * b1 + (u - t1) / (t2 - t1) * b2;
		}
		return out;
	}

	public double length()
	{
		return length;
	}

	/** Where along the curve the route's point i is. */
	public double nodeS(int i)
	{
		return nodeS[i];
	}

	public double wrap(double s)
	{
		double w = s % length;
		return w < 0 ? w + length : w;
	}

	/** The point s along the curve: x, y, z. */
	public double[] pos(double s)
	{
		double f = wrap(s) / length * n;
		int i = (int) Math.floor(f) % n, j = (i + 1) % n;
		double t = f - Math.floor(f);
		return new double[]{xs[i] + (xs[j] - xs[i]) * t, ys[i] + (ys[j] - ys[i]) * t, zs[i] + (zs[j] - zs[i]) * t};
	}

	/** Which way the curve runs at s, flat: x, z (a unit vector). */
	public double[] heading(double s)
	{
		double[] a = pos(s - 0.5), b = pos(s + 0.5);
		double dx = b[0] - a[0], dz = b[2] - a[2];
		double l = Math.sqrt(dx * dx + dz * dz);
		return l < 1e-9 ? new double[]{0, 1} : new double[]{dx / l, dz / l};
	}

	/** The curve's bend at s (1/blocks: 1 over the radius of the turn), positive to the left. */
	public double curvature(double s)
	{
		double f = wrap(s) / length * n;
		int i = (int) Math.floor(f) % n, j = (i + 1) % n;
		double t = f - Math.floor(f);
		return curve[i] + (curve[j] - curve[i]) * t;
	}

	/**
	 * The fastest the bus may go at s (blocks a second) to be able to take every bend ahead (at most `lateral` blocks/s²
	 * sideways), slowing at `braking`: the bends within its braking distance, as close as they are.
	 */
	public double speedLimit(double s, double vmax, double lateral, double braking)
	{
		double allowed = vmax;
		double reach = vmax * vmax / (2 * braking) + 1;
		for(double d = 0; d <= reach; d += STEP)
		{
			double k = Math.abs(curvature(s + d));
			if(k < 1e-6)
				continue;
			double bend = Math.sqrt(lateral / k);
			allowed = Math.min(allowed, Math.sqrt(bend * bend + 2 * braking * d));
		}
		return allowed;
	}
}
