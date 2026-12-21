package io.openems.edge.controller.heatpump.kvalue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

public class HeatPumpForecastTest {

	private static final double DELTA = 1e-6;

	private static final KValueCalculator.Params K_PARAMS = new KValueCalculator.Params(13, -7, 1.2, 10, 3.58);
	private static final HeatDemandCalculator.Params HEAT_PARAMS = new HeatDemandCalculator.Params(0, 110, 12, 54, 22,
			5, 10);

	private static final Instant NOW = Instant.parse("2026-12-21T10:07:00Z");
	private static final Instant T1000 = Instant.parse("2026-12-21T10:00:00Z");
	private static final Instant T1100 = Instant.parse("2026-12-21T11:00:00Z");
	private static final Instant T1200 = Instant.parse("2026-12-21T12:00:00Z");

	/** 6 °C until 12 o'clock, no forecast afterwards. */
	private static final Function<Instant, Double> TEMPERATURE = time -> time.isBefore(T1200) ? 6. : null;
	/** 35 ct until 11 o'clock, 42 ct afterwards. */
	private static final Function<Instant, Double> CHEAP_FIRST = time -> time.isBefore(T1100) ? 350. : 420.;
	private static final Function<Instant, Double> CHEAP_LATER = time -> time.isBefore(T1100) ? 420. : 350.;
	private static final Function<Instant, Double> NO_SOC = time -> null;

	private static HeatPumpForecast forecast(double factor, Function<Instant, Double> price) {
		return HeatPumpForecast.calculate(K_PARAMS, HEAT_PARAMS, factor, ZoneOffset.UTC, NOW, 200, TEMPERATURE, price,
				NO_SOC, 0, 0.5);
	}

	private static HeatPumpForecast forecast(Function<Instant, Double> price, Function<Instant, Double> usableSoc,
			double socFactor) {
		return HeatPumpForecast.calculate(K_PARAMS, HEAT_PARAMS, 1, ZoneOffset.UTC, NOW, 200, TEMPERATURE, price,
				usableSoc, 0, socFactor);
	}

	@Test
	void theHeatPumpTakesTheHeatDemandWhileTheKValueIsAtLeast100() {
		final var sut = forecast(1, CHEAP_FIRST);

		// 10:00 to 12:00
		assertEquals(8, sut.quarters().size());
		assertEquals(T1000, sut.getStart());
		assertEquals(T1200, sut.getEnd());

		// 6 °C: COP 3.02, the heat pump is cheaper up to 39.26 ct
		final var cheap = sut.quarters().get(0);
		assertEquals(T1000, cheap.time());
		assertEquals(3.02, cheap.cop(), DELTA);
		assertEquals(112, cheap.kValue());
		assertEquals(112, cheap.gridKValue());
		assertEquals(0, cheap.bonus());
		assertTrue(cheap.isFavoured());
		assertEquals(4341, cheap.heatDemand());
		assertEquals(1437, cheap.power());

		// 42 ct: gas heats, the heat pump takes nothing
		final var expensive = sut.quarters().get(4);
		assertEquals(T1100, expensive.time());
		assertEquals(93, expensive.kValue());
		assertFalse(expensive.isFavoured());
		assertEquals(4341, expensive.heatDemand());
		assertEquals(0, expensive.power());
	}

	@Test
	void theFactorFollowsTheMeasuredHeat() {
		final var quarter = forecast(1.5, CHEAP_FIRST).quarters().get(0);
		assertEquals(6512, quarter.heatDemand());
		assertEquals(2156, quarter.power());
		// the K-value does not depend on the heat demand
		assertEquals(112, quarter.kValue());
	}

	@Test
	void sumsUpTheEnergy() {
		final var sut = forecast(1, CHEAP_FIRST);
		assertEquals(1437, sut.energyBetween(T1000, T1100), DELTA);
		// the running quarter-hour counts by what is left of it
		assertEquals(1437 * 53 / 60., sut.energyBetween(NOW, T1100), DELTA);
		assertEquals(0, sut.energyBetween(T1100, T1200), DELTA);
		assertEquals(1437, sut.energyBetween(T1000.minusSeconds(3600), T1200.plusSeconds(3600)), DELTA);
		assertEquals(List.of(359, 359, 359, 359, 0, 0, 0, 0), sut.energyPerQuarter());
	}

	@Test
	void knowsWhatItCovers() {
		final var sut = forecast(1, CHEAP_FIRST);
		assertTrue(sut.covers(NOW, T1200));
		assertFalse(sut.covers(NOW, T1200.plusSeconds(1)));
		assertFalse(sut.covers(T1000.minusSeconds(1), T1100));

		assertEquals(T1000, sut.getAt(NOW).time());
		assertEquals(T1100, sut.getAt(T1100).time());
		assertNull(sut.getAt(T1200));
		assertNull(sut.getAt(T1000.minusSeconds(1)));
	}

	@Test
	void findsTheNextTimeForTheHeatPump() {
		// it has begun already
		var window = forecast(1, CHEAP_FIRST).favouredWindow(NOW);
		assertEquals(T1000, window.from());
		assertEquals(T1100, window.until());

		// it is over
		assertNull(forecast(1, CHEAP_FIRST).favouredWindow(T1100.plusSeconds(60)));

		// it comes later and lasts to the end of the forecast
		window = forecast(1, CHEAP_LATER).favouredWindow(NOW);
		assertEquals(T1100, window.from());
		assertEquals(T1200, window.until());

		// gas all the time
		assertNull(forecast(1, time -> 420.).favouredWindow(NOW));
	}

	@Test
	void endsWhereTemperatureOrPriceEnd() {
		final var sut = forecast(1, time -> time.isBefore(T1100) ? 350. : null);
		assertEquals(4, sut.quarters().size());
		assertEquals(T1100, sut.getEnd());
	}

	@Test
	void withoutTemperatureOrPriceThereIsNoForecast() {
		final var sut = HeatPumpForecast.calculate(K_PARAMS, HEAT_PARAMS, 1, ZoneOffset.UTC, NOW, 200, time -> null,
				CHEAP_FIRST, NO_SOC, 0, 0.5);
		assertTrue(sut.isEmpty());
		assertNull(sut.getStart());
		assertNull(sut.getEnd());
		assertNull(sut.getAt(NOW));
		assertFalse(sut.covers(NOW, T1100));
		assertEquals(0, sut.energyBetween(T1000, T1200), DELTA);
		assertNull(sut.favouredWindow(NOW));
		assertTrue(forecast(1, time -> null).isEmpty());
		assertTrue(HeatPumpForecast.EMPTY.isEmpty());
	}

	@Test
	void theNightUsesTheNightShare() {
		final var night = Instant.parse("2026-12-21T23:05:00Z");
		final var sut = HeatPumpForecast.calculate(K_PARAMS, HEAT_PARAMS, 1, ZoneOffset.UTC, night, 1, time -> 6.,
				time -> 350., NO_SOC, 0, 0.5);
		assertEquals(1171, sut.quarters().get(0).heatDemand());
		assertEquals(388, sut.quarters().get(0).power());
	}

	@Test
	void aChargedBatteryLetsTheHeatPumpHeatAtAHigherPrice() {
		// 42 ct all the time: 93 at the grid price; 60 % usable SoC add 30
		final var sut = forecast(time -> 420., time -> 60., 0.5);
		final var quarter = sut.quarters().get(0);
		assertEquals(93, quarter.gridKValue());
		assertEquals(30, quarter.bonus());
		assertEquals(123, quarter.kValue());
		assertTrue(quarter.isFavoured());
		assertEquals(1437, quarter.power());

		// 10 % add 5: not enough
		final var low = forecast(time -> 420., time -> 10., 0.5).quarters().get(0);
		assertEquals(98, low.kValue());
		assertFalse(low.isFavoured());
		assertEquals(0, low.power());

		// switched off
		final var off = forecast(time -> 420., time -> 60., 0).quarters().get(0);
		assertEquals(0, off.bonus());
		assertEquals(93, off.kValue());
	}

	@Test
	void onlyTheSocAboveTheReserveLiftsTheKValue() {
		// 42 ct: a K-value of 93 at the grid price; 40 % of the batteries stay for the house
		final Function<Instant, Double> soc = time -> time.isBefore(T1100) ? 60. : 50.;
		final var sut = HeatPumpForecast.calculate(K_PARAMS, HEAT_PARAMS, 1, ZoneOffset.UTC, NOW, 200, TEMPERATURE,
				time -> 420., soc, 40, 0.5);

		// 60 %: the 20 % above the reserve add 10 points
		final var first = sut.quarters().get(0);
		assertEquals(93, first.gridKValue());
		assertEquals(10, first.bonus());
		assertEquals(103, first.kValue());
		assertTrue(first.isFavoured());

		// 50 %: 5 points are not enough
		final var later = sut.quarters().get(4);
		assertEquals(5, later.bonus());
		assertEquals(98, later.kValue());
		assertFalse(later.isFavoured());
	}

	@Test
	void theBonusFollowsThePlannedSoc() {
		// 40 % until 11 o'clock, 10 % from then on
		final var sut = forecast(time -> 420., time -> time.isBefore(T1100) ? 40. : 10., 0.5);
		assertEquals(113, sut.quarters().get(3).kValue());
		assertEquals(98, sut.quarters().get(4).kValue());
		final var window = sut.favouredWindow(NOW);
		assertEquals(T1000, window.from());
		assertEquals(T1100, window.until());
	}

	@Test
	void theLastKnownSocStaysInForce() {
		// known for the running quarter-hour and for 11 o'clock only
		final var sut = forecast(time -> 420., time -> time.equals(T1000) ? Double.valueOf(40) //
				: time.equals(T1100) ? Double.valueOf(10) : null, 0.5);
		assertEquals(20, sut.quarters().get(0).bonus());
		assertEquals(20, sut.quarters().get(1).bonus());
		assertEquals(20, sut.quarters().get(3).bonus());
		assertEquals(5, sut.quarters().get(4).bonus());
		assertEquals(5, sut.quarters().get(7).bonus());

		// not known at the start: no bonus until it is
		final var late = forecast(time -> 420., time -> time.isBefore(T1100) ? null : Double.valueOf(40), 0.5);
		assertEquals(0, late.quarters().get(3).bonus());
		assertEquals(20, late.quarters().get(4).bonus());
	}
}
