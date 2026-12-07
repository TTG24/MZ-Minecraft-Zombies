package com.theprogrammingturkey.comz.game.bus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

/** A route's timer and linked doors are saved with it and come back as they were (none: nothing saved). */
class BusRouteTest
{
	@Test
	void timerAndLinkedDoorsKept()
	{
		BusRoute route = new BusRoute();
		route.nodes.add(new BusRoute.Node(1, 2, 3, true, "Depot"));
		route.timer = 300;
		route.links.add("door3");
		route.links.add("door7");
		BusRoute back = BusRoute.load(route.save());
		assertEquals(300, back.timer);
		assertEquals(List.of("door3", "door7"), back.links);
		assertEquals("Depot", back.stopName(0));

		BusRoute plain = BusRoute.load(new BusRoute().save());
		assertEquals(0, plain.timer);
		assertEquals(List.of(), plain.links);
	}
}
