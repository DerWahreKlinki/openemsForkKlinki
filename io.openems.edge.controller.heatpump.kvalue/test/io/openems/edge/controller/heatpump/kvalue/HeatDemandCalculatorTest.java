package io.openems.edge.controller.heatpump.kvalue;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import io.openems.edge.controller.heatpump.kvalue.HeatDemandCalculator.Params;

public class HeatDemandCalculatorTest {

	private static final double DELTA = 1e-6;

	/** 110 kWh a day at 0 °C, 54 kWh at 12 °C; 10 % of it from 22 to 5 o'clock. */
	private static final Params PARAMS = new Params(0, 110, 12, 54, 22, 5, 10);

	@Test
	void theHeatOfADayIsALineOverTheTemperature() {
		assertEquals(110, HeatDemandCalculator.dailyDemand(PARAMS, 0), DELTA);
		assertEquals(54, HeatDemandCalculator.dailyDemand(PARAMS, 12), DELTA);
		assertEquals(82, HeatDemandCalculator.dailyDemand(PARAMS, 6), DELTA);
		// colder than the first point: the line goes on
		assertEquals(138, HeatDemandCalculator.dailyDemand(PARAMS, -6), DELTA);
	}

	@Test
	void aWarmDayNeedsNoHeat() {
		// the line reaches zero at 23.6 °C
		assertEquals(0, HeatDemandCalculator.dailyDemand(PARAMS, 25), DELTA);
		assertEquals(0, HeatDemandCalculator.demand(PARAMS, 25, 12, 1), DELTA);
	}

	@Test
	void twoPointsAtTheSameTemperatureGiveAConstantDemand() {
		final var params = new Params(5, 80, 5, 60, 22, 5, 10);
		assertEquals(80, HeatDemandCalculator.dailyDemand(params, -10), DELTA);
		assertEquals(80, HeatDemandCalculator.dailyDemand(params, 20), DELTA);
	}

	@Test
	void theNightTakesItsShareOfTheDay() {
		// 7 night hours share 10 % of the day, 17 hours the rest
		assertEquals(0.1 * 24 / 7, HeatDemandCalculator.profile(PARAMS, 22), DELTA);
		assertEquals(0.1 * 24 / 7, HeatDemandCalculator.profile(PARAMS, 0), DELTA);
		assertEquals(0.1 * 24 / 7, HeatDemandCalculator.profile(PARAMS, 4), DELTA);
		assertEquals(0.9 * 24 / 17, HeatDemandCalculator.profile(PARAMS, 5), DELTA);
		assertEquals(0.9 * 24 / 17, HeatDemandCalculator.profile(PARAMS, 21), DELTA);

		var sum = 0.;
		for (var hour = 0; hour < 24; hour++) {
			sum += HeatDemandCalculator.profile(PARAMS, hour);
		}
		assertEquals(24, sum, DELTA);
	}

	@Test
	void aNightWithinOneDay() {
		final var params = new Params(0, 110, 12, 54, 1, 5, 20);
		assertEquals(0.2 * 24 / 4, HeatDemandCalculator.profile(params, 1), DELTA);
		assertEquals(0.2 * 24 / 4, HeatDemandCalculator.profile(params, 4), DELTA);
		assertEquals(0.8 * 24 / 20, HeatDemandCalculator.profile(params, 5), DELTA);
		assertEquals(0.8 * 24 / 20, HeatDemandCalculator.profile(params, 0), DELTA);
	}

	@Test
	void withoutNightAllHoursAreEqual() {
		final var params = new Params(0, 110, 12, 54, 22, 22, 10);
		assertEquals(1, HeatDemandCalculator.profile(params, 3), DELTA);
		assertEquals(1, HeatDemandCalculator.profile(params, 15), DELTA);
	}

	@Test
	void theDemandOfAnHour() {
		// 82 kWh a day are 3417 W on average
		assertEquals(4341.176471, HeatDemandCalculator.demand(PARAMS, 6, 12, 1), DELTA);
		assertEquals(1171.428571, HeatDemandCalculator.demand(PARAMS, 6, 23, 1), DELTA);
		// the house took 20 % more than the line during the last days
		assertEquals(5209.411765, HeatDemandCalculator.demand(PARAMS, 6, 12, 1.2), DELTA);
	}

	@Test
	void theFactorHasLimits() {
		assertEquals(0.5, HeatDemandCalculator.limitFactor(0.1), DELTA);
		assertEquals(1.3, HeatDemandCalculator.limitFactor(1.3), DELTA);
		assertEquals(2.0, HeatDemandCalculator.limitFactor(7), DELTA);
	}
}
