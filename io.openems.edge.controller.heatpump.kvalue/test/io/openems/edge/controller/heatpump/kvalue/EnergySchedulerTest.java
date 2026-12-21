package io.openems.edge.controller.heatpump.kvalue;

import static io.openems.edge.controller.heatpump.kvalue.EnergyScheduler.buildEnergyScheduleHandler;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.openems.edge.controller.heatpump.kvalue.EnergyScheduler.Config;
import io.openems.edge.controller.test.DummyController;
import io.openems.edge.energy.api.test.EnergyScheduleTester;

public class EnergySchedulerTest {

	@Test
	void withoutForecastTheHeatPumpTakesNothing() {
		var esh = buildEnergyScheduleHandler(new DummyController("ctrl0"), () -> null);
		var t = EnergyScheduleTester.from(esh);
		assertEquals(0, t.simulatePeriodIndex(0).ef().getManagedConsumption());
	}

	@Test
	void theForecastIsConsumptionOfTheOptimizer() {
		var esh = buildEnergyScheduleHandler(new DummyController("ctrl0"), () -> null);
		final var start = EnergyScheduleTester.from(esh).simulatePeriodIndex(0).period().time().toEpochSecond();
		// the heat pump runs for two quarter-hours, then gas heats
		var forecast = buildEnergyScheduleHandler(new DummyController("ctrl0"),
				() -> new Config(start, List.of(359, 359, 0, 0)));
		var t = EnergyScheduleTester.from(forecast);
		assertEquals(359, t.simulatePeriodIndex(0).ef().getManagedConsumption("ctrl0"));
		assertEquals(359, t.simulatePeriodIndex(1).ef().getManagedConsumption("ctrl0"));
		assertEquals(0, t.simulatePeriodIndex(2).ef().getManagedConsumption());
		// after the end of the forecast
		assertEquals(0, t.simulatePeriodIndex(24).ef().getManagedConsumption());
	}

	@Test
	void sumsUpTheQuarterHoursOfAPeriod() {
		final var start = ZonedDateTime.of(2026, 12, 21, 12, 0, 0, 0, ZoneId.of("UTC"));
		final var config = new Config(start.toEpochSecond(), List.of(100, 200, 300, 400, 500));
		assertEquals(100, config.energyBetween(start, start.plusMinutes(15)));
		assertEquals(1000, config.energyBetween(start, start.plusHours(1)));
		// partly outside of the forecast
		assertEquals(500, config.energyBetween(start.plusHours(1), start.plusHours(2)));
		assertEquals(0, config.energyBetween(start.minusHours(1), start));
		assertEquals(0, new Config(start.toEpochSecond(), List.of()).energyBetween(start, start.plusHours(1)));
	}

	@Test
	void serializes() {
		final var config = new Config(1798200000L, List.of(359, 0, 120));
		final var json = Config.serializer().serialize(config);
		assertEquals(config, Config.serializer().deserialize(json));
	}
}
