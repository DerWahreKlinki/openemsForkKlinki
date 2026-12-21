package io.openems.edge.controller.heatpump.kvalue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import io.openems.edge.controller.heatpump.kvalue.StorageBonus.Window;

public class StorageBonusTest {

	private static final double DELTA = 1e-9;

	@Test
	void theBonusRisesWithTheUsableSoc() {
		assertEquals(0, StorageBonus.points(0., 0.5));
		assertEquals(27, StorageBonus.points(53., 0.5));
		assertEquals(50, StorageBonus.points(100., 0.5));
		assertEquals(100, StorageBonus.points(100., 1));
	}

	@Test
	void onlyTheSocAboveTheReserveCounts() {
		assertEquals(30, StorageBonus.points(100., 40, 0.5));
		assertEquals(11, StorageBonus.points(62., 40, 0.5));
		assertEquals(3, StorageBonus.points(45., 40, 0.5));
		assertEquals(0, StorageBonus.points(40., 40, 0.5));
		assertEquals(0, StorageBonus.points(39., 40, 0.5));
		assertEquals(0, StorageBonus.points(null, 40, 0.5));
		// no reserve, a negative one counts as none
		assertEquals(31, StorageBonus.points(62., 0, 0.5));
		assertEquals(31, StorageBonus.points(62., -5, 0.5));
		// a reserve beyond the whole battery leaves nothing
		assertEquals(0, StorageBonus.points(100., 120, 0.5));
	}

	@Test
	void withoutSocOrFactorThereIsNoBonus() {
		assertEquals(0, StorageBonus.points(null, 0.5));
		assertEquals(0, StorageBonus.points(80., 0));
		assertEquals(0, StorageBonus.points(80., -1));
		// a SoC beyond its limits counts as the limit
		assertEquals(0, StorageBonus.points(-5., 0.5));
		assertEquals(50, StorageBonus.points(120., 0.5));
	}

	@Test
	void theBonusIsAddedToTheKValue() {
		assertEquals(116, StorageBonus.apply(90, 26));
		assertEquals(90, StorageBonus.apply(90, 0));
		assertEquals(KValueCalculator.MAX_K_VALUE, StorageBonus.apply(990, 50));
	}

	@Test
	void usableIsTheSocWithinTheWindowOfTheLimiter() {
		// like the house this was written for: 47.4 kWh, the limiters keep 20 %
		final var window = Window.of(47443, 9489, 47443);
		assertEquals(20, window.lower(), 0.01);
		assertEquals(100, window.upper(), DELTA);
		assertEquals(52.5, window.usable(62), 0.01);
		assertEquals(0, window.usable(20), 0.01);
		assertEquals(0, window.usable(5), DELTA);
		assertEquals(100, window.usable(100), DELTA);
		assertNull(window.usable(null));

		// an upper end below 100 %
		final var narrow = Window.of(10000, 2000, 9000);
		assertEquals(50, narrow.usable(55), DELTA);
		assertEquals(100, narrow.usable(95), DELTA);
	}

	@Test
	void withoutLimiterTheWholeSocIsUsable() {
		assertEquals(62, Window.FULL.usable(62), DELTA);
		assertEquals(Window.FULL, Window.of(null, 2000, 9000));
		assertEquals(Window.FULL, Window.of(10000, null, 9000));
		assertEquals(Window.FULL, Window.of(10000, 2000, null));
		assertEquals(Window.FULL, Window.of(0, 0, 0));
		// an empty window
		assertEquals(Window.FULL, Window.of(10000, 5000, 5000));
	}
}
