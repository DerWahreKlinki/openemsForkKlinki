package io.openems.edge.controller.heatpump.kvalue;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.openems.edge.controller.heatpump.kvalue.ElectricityPriceCalculator.Input;
import io.openems.edge.controller.heatpump.kvalue.ElectricityPriceCalculator.Result;
import io.openems.edge.controller.heatpump.kvalue.ElectricityPriceCalculator.Storage;

public class ElectricityPriceCalculatorTest {

	private static final double DELTA = 1e-6;

	// prices in Currency/MWh: 46 ct grid, 7 ct feed-in, a small battery with PV
	// electricity and a large one charged from the grid
	private static final double GRID = 460;
	private static final double FEED_IN = 70;
	private static final double SMALL = 235;
	private static final double LARGE = 423;
	private static final int SMALL_CONTENT = 3300;
	private static final int LARGE_CONTENT = 25000;
	/** Price of both batteries together, shared by their content. */
	private static final double BY_CONTENT = (SMALL * SMALL_CONTENT + LARGE * LARGE_CONTENT)
			/ (SMALL_CONTENT + LARGE_CONTENT);

	private static final int TYPICAL_POWER = 2000;
	private static final List<Storage> NO_STORAGES = List.of();

	private static List<Storage> storages(Integer smallPower, Integer largePower) {
		return List.of(new Storage(smallPower, SMALL, SMALL_CONTENT), new Storage(largePower, LARGE, LARGE_CONTENT));
	}

	private static Result calculate(Integer measuredPower, Integer production, Integer consumption, Integer gridPower,
			List<Storage> storages) {
		return ElectricityPriceCalculator
				.calculate(new Input(GRID, FEED_IN, TYPICAL_POWER, measuredPower, production, consumption, gridPower, //
						storages));
	}

	private static void assertResult(Result result, double price, int surplus, int storage, int grid) {
		assertEquals(price, result.price(), DELTA);
		assertEquals(surplus, result.surplusShare(), "surplus share");
		assertEquals(storage, result.storageShare(), "storage share");
		assertEquals(grid, result.gridShare(), "grid share");
	}

	@Test
	void withoutBatteriesAndPvItIsTheGridPrice() {
		assertResult(calculate(null, 0, 500, 500, NO_STORAGES), GRID, 0, 0, 100);
		assertResult(calculate(3000, 0, 3500, 3500, NO_STORAGES), GRID, 0, 0, 100);
	}

	@Test
	void withoutMeasuredValuesItIsTheGridPrice() {
		assertResult(calculate(null, null, null, null, NO_STORAGES), GRID, 0, 0, 100);
		// batteries whose state is unknown do not count either
		assertResult(calculate(null, null, null, null, List.of(new Storage(null, LARGE, null))), GRID, 0, 0, 100);
	}

	@Test
	void surplusCountsAtTheFeedInTariff() {
		// off: 2.5 kW surplus cover the typical 2 kW
		assertResult(calculate(0, 3000, 500, -2500, NO_STORAGES), FEED_IN, 100, 0, 0);
		// off: 500 W surplus cover a quarter, the rest comes from the grid
		assertResult(calculate(0, 1000, 500, -500, NO_STORAGES), (500 * FEED_IN + 1500 * GRID) / 2000, 25, 0, 75);
	}

	@Test
	void theHeatPumpGetsOnlyThePvPowerTheHouseLeavesOver() {
		// running with 3 kW; the rest of the house takes 1 kW of the 2 kW PV
		assertResult(calculate(3000, 2000, 4000, 16, storages(0, 2000)), (1000 * FEED_IN + 2000 * LARGE) / 3000, 33,
				67, 0);
	}

	@Test
	void runningOnTheBatteryCountsAtItsPrice() {
		// the morning of 2026-12-21: the large battery feeds house and heat pump
		assertResult(calculate(3000, 0, 3500, 16, storages(0, 3500)), LARGE, 0, 100, 0);
	}

	@Test
	void runningOnTheGridCountsAtTheGridPrice() {
		// the batteries are kept back
		assertResult(calculate(3000, 0, 4100, 4100, storages(0, 0)), GRID, 0, 0, 100);
	}

	@Test
	void runningOnBatteryAndGridIsSharedByPower() {
		// the battery is at its power limit, the grid adds the rest
		assertResult(calculate(4400, 0, 5400, 600, storages(0, 4800)), (600 * GRID + 4800 * LARGE) / 5400, 0, 89, 11);
	}

	@Test
	void runningOnTwoBatteriesIsSharedByTheirPower() {
		assertResult(calculate(3000, 0, 3500, 0, storages(500, 3000)), (500 * SMALL + 3000 * LARGE) / 3500, 0, 100, 0);
	}

	@Test
	void whileOffTheBatteriesShareByContent() {
		// the small battery feeds the house alone; a heat pump would need the large
		// one as well
		assertResult(calculate(11, 0, 500, 16, storages(500, 0)), BY_CONTENT, 0, 100, 0);
	}

	@Test
	void whileOffAndFedFromTheGridItIsTheGridPrice() {
		// the batteries are kept back or empty
		assertResult(calculate(11, 0, 500, 500, storages(0, 0)), GRID, 0, 0, 100);
	}

	@Test
	void whileOffAndFedByPvTheBatteriesTakeTheRest() {
		// 300 W surplus, neither grid nor battery feeds the house
		assertResult(calculate(0, 800, 500, 10, storages(-300, 0)), (300 * FEED_IN + 1700 * BY_CONTENT) / 2000, 15, 85,
				0);
		// ... unless they are empty
		final var empty = List.of(new Storage(-300, SMALL, 0), new Storage(0, LARGE, null));
		assertResult(calculate(0, 800, 500, 10, empty), (300 * FEED_IN + 1700 * GRID) / 2000, 15, 0, 85);
	}

	@Test
	void aBatteryWithoutPriceCountsAtTheGridPrice() {
		final var noPrice = List.of(new Storage(3500, null, LARGE_CONTENT));
		assertResult(calculate(3000, 0, 3500, 16, noPrice), GRID, 0, 100, 0);
	}

	@Test
	void standbyPowerCountsAsOff() {
		// 250 W: the typical power is valued, not the 250 W
		assertResult(calculate(250, 1000, 750, -250, NO_STORAGES), (500 * FEED_IN + 1500 * GRID) / 2000, 25, 0, 75);
	}

	@Test
	void theSharesAddUpTo100() {
		final var result = calculate(3000, 1000, 3000, 1000, storages(0, 1000));
		assertEquals(33, result.surplusShare());
		assertEquals(33, result.storageShare());
		assertEquals(34, result.gridShare());
		assertEquals((1000 * FEED_IN + 1000 * LARGE + 1000 * GRID) / 3000, result.price(), DELTA);
	}

	@Test
	void aTypicalPowerOfZeroDoesNotBreakTheCalculation() {
		final var result = ElectricityPriceCalculator
				.calculate(new Input(GRID, FEED_IN, 0, null, 0, 500, 500, NO_STORAGES));
		assertResult(result, GRID, 0, 0, 100);
	}
}
