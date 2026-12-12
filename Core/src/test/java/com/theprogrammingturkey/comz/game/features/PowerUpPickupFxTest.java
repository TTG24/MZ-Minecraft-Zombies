package com.theprogrammingturkey.comz.game.features;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PowerUpPickupFxTest
{
	@Test
	void solidThenFadesToJustVisible()
	{
		assertEquals(255, PowerUpPickupFx.opacity(0));
		assertEquals(255, PowerUpPickupFx.opacity(14));
		assertEquals(26, PowerUpPickupFx.opacity(38));
		for(int a = 15; a <= 38; a++)
			assertTrue(PowerUpPickupFx.opacity(a) < PowerUpPickupFx.opacity(a - 1));
	}

	@Test
	void popsUpThenKeepsGrowingAndRising()
	{
		float lastScale = 0, lastRise = -1;
		for(int a = 0; a <= 38; a++)
		{
			var t = PowerUpPickupFx.transform(a);
			float scale = t.getScale().y;
			float rise = t.getTranslation().y + 0.125f * scale;
			assertTrue(scale > lastScale, "scale at " + a);
			assertTrue(rise > lastRise, "rise at " + a);
			lastScale = scale;
			lastRise = rise;
		}
		assertEquals(1.35f, PowerUpPickupFx.transform(5).getScale().x, 1e-5);
	}
}
