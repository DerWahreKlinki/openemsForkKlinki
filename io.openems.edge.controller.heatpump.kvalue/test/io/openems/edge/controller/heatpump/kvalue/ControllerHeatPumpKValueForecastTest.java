package io.openems.edge.controller.heatpump.kvalue;

import static io.openems.edge.common.sum.Sum.ChannelId.ESS_CAPACITY;
import static io.openems.edge.common.sum.Sum.ChannelId.ESS_SOC;
import static io.openems.edge.common.sum.Sum.ChannelId.GRID_BUY_PRICE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.CONSUMED_ENERGY_TODAY;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.FAVOURED_FROM;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.FAVOURED_UNTIL;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.GRID_K_VALUE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.HEAT_DEMAND;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.HEAT_DEMAND_FACTOR;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.K_VALUE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.NO_FORECAST;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.NO_SOC_PLAN;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.PREDICTED_ENERGY_SO_FAR;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.PREDICTED_ENERGY_TODAY;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.PREDICTED_ENERGY_TOMORROW;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.PREDICTED_POWER;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.STORAGE_BONUS;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.USABLE_SOC;
import static java.time.temporal.ChronoUnit.MINUTES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import io.openems.common.exceptions.OpenemsError.OpenemsNamedException;
import io.openems.common.exceptions.OpenemsException;
import io.openems.common.test.TimeLeapClock;
import io.openems.common.timedata.Resolution;
import io.openems.common.types.ChannelAddress;
import io.openems.edge.common.sum.DummySum;
import io.openems.edge.common.test.AbstractComponentTest.TestCase;
import io.openems.edge.common.test.DummyComponentManager;
import io.openems.edge.controller.test.ControllerTest;
import io.openems.edge.energy.api.handler.AbstractEnergyScheduleHandler;
import io.openems.edge.timedata.test.DummyTimedata;
import io.openems.edge.timeofusetariff.test.DummyTariffManager;
import io.openems.edge.timeofusetariff.test.DummyTimeOfUseTariffProvider;
import io.openems.edge.weather.api.QuarterlyWeatherSnapshot;
import io.openems.edge.weather.test.DummyWeather;

/**
 * The forecast of the controller: 6 °C outside (COP 3.02, the heat pump is
 * cheaper up to 39.26 ct), 35 ct until 12 o'clock, 42 ct for the rest of the
 * day, 35 ct tomorrow.
 */
public class ControllerHeatPumpKValueForecastTest {

	private static final double DELTA = 1e-6;

	private static final String CTRL = "ctrlHeatPumpKValue0";
	private static final String METER = "meter9";
	private static final String MONITOR = "heatPumpMonitor0";

	private static final Instant NOW = Instant.parse("2026-12-21T10:07:00Z");
	private static final ZonedDateTime T1000 = ZonedDateTime.of(2026, 12, 21, 10, 0, 0, 0, ZoneOffset.UTC);

	private static final HeatDemandCalculator.Params HEAT_PARAMS = new HeatDemandCalculator.Params(0, 110, 12, 54, 22,
			5, 10);

	// 6 °C now and for the next 50 hours
	private static DummyWeather weather() {
		final List<QuarterlyWeatherSnapshot> forecast = new ArrayList<>();
		for (var i = 0; i < 200; i++) {
			forecast.add(new QuarterlyWeatherSnapshot(T1000.plusMinutes(15L * i), 0, 0, 0, 0, 6, 0, 0));
		}
		return new DummyWeather("weather0") //
				.setCurrentWeather(forecast.get(0)) //
				.withQuarterlyWeatherForecast(forecast);
	}

	// Prices from 10 o'clock to the end of tomorrow
	private static DummyTariffManager tariff(TimeLeapClock clock) {
		final var prices = new Double[8 + 48 + 96];
		Arrays.fill(prices, 350.);
		Arrays.fill(prices, 8, 8 + 48, 420.);
		return new DummyTariffManager() //
				.withTariffGridBuyProvider(DummyTimeOfUseTariffProvider.fromQuarterlyPrices(clock, prices));
	}

	private static TestCase running(String description) {
		return new TestCase(description) //
				.input(GRID_BUY_PRICE, 350.) //
				.input(METER, DummyHeatPumpMeter.ChannelId.ACTIVE_POWER, 2400);
	}

	private static ControllerTest test(ControllerHeatPumpKValueImpl sut, TimeLeapClock clock) throws Exception {
		final var meter = new DummyHeatPumpMeter(METER);
		return new ControllerTest(sut) //
				.addReference("componentManager", new DummyComponentManager(clock).addComponent(meter)) //
				.addReference("sum", new DummySum()) //
				.addReference("weather", weather()) //
				.addComponent(meter);
	}

	@Test
	void forecastsWhatTheHeatPumpTakes() throws Exception {
		final var clock = new TimeLeapClock(NOW, ZoneOffset.UTC);
		final var sut = new ControllerHeatPumpKValueImpl();
		final var test = test(sut, clock) //
				.addReference("tariffManager", tariff(clock)) //
				.activate(MyConfig.create() //
						.setId(CTRL) //
						.setMeterId(METER) //
						.build());
		test.next(running("10:07") //
				.output(K_VALUE, 112) //
				.output(GRID_K_VALUE, 112) //
				.output(NO_FORECAST, false) //
				// 82 kWh of heat a day, a day hour
				.output(HEAT_DEMAND, 4341) //
				.output(PREDICTED_POWER, 1437) //
				.output(CONSUMED_ENERGY_TODAY, 0) //
				.output(PREDICTED_ENERGY_SO_FAR, 0) //
				// the heat pump heats until 12 o'clock: 113 minutes
				.output(PREDICTED_ENERGY_TODAY, 2706) //
				// tomorrow all day: 7 night hours at 388 W, 17 hours at 1437 W
				.output(PREDICTED_ENERGY_TOMORROW, 27145) //
				.output(FAVOURED_FROM, T1000.toEpochSecond()) //
				.output(FAVOURED_UNTIL, T1000.plusHours(2).toEpochSecond()) //
				.onAfterControllersCallbacks(() -> {
					assertNull(sut.channel(HEAT_DEMAND_FACTOR).getNextValue().get());
				}));
		for (var i = 0; i < 3; i++) {
			test.next(running("5 minutes later").timeleap(clock, 5, MINUTES));
		}
		test.next(running("10:27").timeleap(clock, 5, MINUTES) //
				.output(PREDICTED_POWER, 1437) //
				// 20 minutes at 2400 W measured, at 1437 W expected
				.output(CONSUMED_ENERGY_TODAY, 800) //
				.output(PREDICTED_ENERGY_SO_FAR, 479) //
				// what was expected so far plus the rest of the day
				.output(PREDICTED_ENERGY_TODAY, 2706) //
				.onAfterProcessImage(() -> assertTrue(sut.debugLog().endsWith("|Expected 1437 W"), sut.debugLog())));

		// built in, but switched off
		assertNotNull(sut.getEnergyScheduleHandler());
		assertFalse(sut.isEnergySchedulingEnabled());
		final var plan = sut.energySchedulerConfig();
		assertEquals(T1000.plusMinutes(15).toEpochSecond(), plan.start());
		// to the end of tomorrow
		assertEquals(7 + 48 + 96, plan.wh().size());
		assertEquals(359, plan.wh().get(0));
		assertEquals(359, plan.wh().get(6));
		// from 12 o'clock on gas heats
		assertEquals(0, plan.wh().get(7));

		test.deactivate();
	}

	@Test
	void withoutPricesThereIsNoForecast() throws Exception {
		final var clock = new TimeLeapClock(NOW, ZoneOffset.UTC);
		final var sut = new ControllerHeatPumpKValueImpl();
		test(sut, clock) //
				.activate(MyConfig.create() //
						.setId(CTRL) //
						.build()) //
				.next(running("no tariff") //
						.output(K_VALUE, 112) //
						.output(NO_FORECAST, true) //
						// the heat demand needs the temperature only
						.output(HEAT_DEMAND, 4341) //
						.onAfterControllersCallbacks(() -> {
							assertNull(sut.channel(PREDICTED_POWER).getNextValue().get());
							assertNull(sut.channel(PREDICTED_ENERGY_SO_FAR).getNextValue().get());
							assertNull(sut.channel(PREDICTED_ENERGY_TODAY).getNextValue().get());
							assertNull(sut.channel(PREDICTED_ENERGY_TOMORROW).getNextValue().get());
							assertNull(sut.channel(FAVOURED_FROM).getNextValue().get());
							assertNull(sut.channel(FAVOURED_UNTIL).getNextValue().get());
							// no meter configured
							assertNull(sut.channel(CONSUMED_ENERGY_TODAY).getNextValue().get());
							assertNull(sut.energySchedulerConfig());
						})) //
				.deactivate();
	}

	@Test
	void tomorrowIsUnknownUntilItsPricesAreThere() throws Exception {
		final var clock = new TimeLeapClock(NOW, ZoneOffset.UTC);
		final var sut = new ControllerHeatPumpKValueImpl();
		// prices for today only
		final var prices = new Double[8 + 48];
		Arrays.fill(prices, 350.);
		test(sut, clock) //
				.addReference("tariffManager", new DummyTariffManager().withTariffGridBuyProvider(
						DummyTimeOfUseTariffProvider.fromQuarterlyPrices(clock, prices))) //
				.activate(MyConfig.create() //
						.setId(CTRL) //
						.build()) //
				.next(running("prices of today") //
						.output(NO_FORECAST, false) //
						.output(PREDICTED_POWER, 1437) //
						// until midnight
						.output(FAVOURED_UNTIL, T1000.plusHours(14).toEpochSecond()) //
						.onAfterControllersCallbacks(() -> {
							assertNotNull(sut.channel(PREDICTED_ENERGY_TODAY).getNextValue().get());
							assertNull(sut.channel(PREDICTED_ENERGY_TOMORROW).getNextValue().get());
						})) //
				.deactivate();
	}

	@Test
	void reportsToTheOptimizerIfConfigured() throws Exception {
		final var clock = new TimeLeapClock(NOW, ZoneOffset.UTC);
		final var sut = new ControllerHeatPumpKValueImpl();
		test(sut, clock) //
				.activate(MyConfig.create() //
						.setId(CTRL) //
						.setReportToOptimizer(true) //
						.build()) //
				.next(new TestCase() //
						.onAfterControllersCallbacks(() -> assertTrue(sut.isEnergySchedulingEnabled()))) //
				.deactivate();
	}

	// 42 ct all the time: 93 at the grid price, gas heats unless the batteries help
	private static DummyTariffManager expensiveTariff(TimeLeapClock clock) {
		final var prices = new Double[8 + 48 + 96];
		Arrays.fill(prices, 420.);
		return new DummyTariffManager() //
				.withTariffGridBuyProvider(DummyTimeOfUseTariffProvider.fromQuarterlyPrices(clock, prices));
	}

	private static TestCase expensive(String description) {
		return new TestCase(description) //
				.input(GRID_BUY_PRICE, 420.) //
				.input(METER, DummyHeatPumpMeter.ChannelId.ACTIVE_POWER, 2400);
	}

	@Test
	void theForecastKeepsTheReserveOfTheBatteries() throws Exception {
		final var clock = new TimeLeapClock(NOW, ZoneOffset.UTC);
		final var scheduler = new DummyEnergyScheduler();
		final var sut = new ControllerHeatPumpKValueImpl(Runnable::run);
		final var test = test(sut, clock) //
				.addReference("tariffManager", expensiveTariff(clock)) //
				.addReference("energyScheduler", scheduler) //
				.activate(MyConfig.create() //
						.setId(CTRL) //
						.setMeterId(METER) //
						.setStorageReserve(40) //
						.build());
		final var t1000 = T1000.toInstant();
		scheduler.withPlannedSoc(t1000.minusSeconds(900), Map.of(//
				t1000, 70, //
				t1000.plusSeconds(900), 50, //
				t1000.plusSeconds(1800), 40));
		test.next(expensive("10:07") //
				.input(ESS_SOC, 60) //
				.output(GRID_K_VALUE, 93) //
				.output(USABLE_SOC, 60) //
				// the 20 % above the reserve add 10 points
				.output(STORAGE_BONUS, 10) //
				.output(K_VALUE, 103) //
				.output(PREDICTED_POWER, 1437) //
				// 93 + 5 at 10:15 is not enough any more
				.output(FAVOURED_FROM, T1000.toEpochSecond()) //
				.output(FAVOURED_UNTIL, T1000.plusMinutes(15).toEpochSecond()) //
				.output(PREDICTED_ENERGY_TODAY, (int) Math.round(1437 * 8 / 60.)) //
				.output(PREDICTED_ENERGY_TOMORROW, 0));
	}

	@Test
	void theForecastFollowsTheSocTheOptimizerPlans() throws Exception {
		final var clock = new TimeLeapClock(NOW, ZoneOffset.UTC);
		final var scheduler = new DummyEnergyScheduler();
		final var sut = new ControllerHeatPumpKValueImpl(Runnable::run);
		final var test = test(sut, clock) //
				.addReference("tariffManager", expensiveTariff(clock)) //
				.addReference("energyScheduler", scheduler) //
				.activate(MyConfig.create() //
						.setId(CTRL) //
						.setMeterId(METER) //
						.build());
		final var t1000 = T1000.toInstant();
		// the batteries are discharged by 10 % a quarter-hour; the plan ends at 11:15
		scheduler.withPlannedSoc(t1000.minusSeconds(900), Map.of(//
				t1000, 70, //
				t1000.plusSeconds(900), 50, //
				t1000.plusSeconds(1800), 40, //
				t1000.plusSeconds(2700), 30, //
				t1000.plusSeconds(3600), 20, //
				t1000.plusSeconds(4500), 10));
		test.next(expensive("10:07") //
				.input(ESS_SOC, 60) //
				.output(GRID_K_VALUE, 93) //
				.output(USABLE_SOC, 60) //
				.output(STORAGE_BONUS, 30) //
				.output(K_VALUE, 123) //
				.output(NO_SOC_PLAN, false) //
				.output(NO_FORECAST, false) //
				// the running quarter-hour counts with the measured SoC
				.output(PREDICTED_POWER, 1437) //
				// 93 + 10 at 11:00 is enough, 93 + 5 at 11:15 is not
				.output(FAVOURED_FROM, T1000.toEpochSecond()) //
				.output(FAVOURED_UNTIL, T1000.plusMinutes(75).toEpochSecond()) //
				// beyond the plan its last SoC stays in force: gas for the rest of the day
				.output(PREDICTED_ENERGY_TODAY, (int) Math.round(1437 * 68 / 60.)) //
				.output(PREDICTED_ENERGY_TOMORROW, 0));
		assertEquals(1, scheduler.subscribers());

		// the optimizer plans again: the batteries are empty from the next quarter-hour on
		scheduler.withPlannedSoc(null, Map.of(t1000.plusSeconds(900), 0));
		test.next(expensive("the new plan counts at once") //
				.output(K_VALUE, 123) //
				.output(FAVOURED_UNTIL, T1000.plusMinutes(15).toEpochSecond()));

		// an update without any plan changes nothing
		scheduler.withPlannedSoc(null, Map.of());
		test.next(expensive("the plan stays in force") //
				.output(NO_SOC_PLAN, false) //
				.output(FAVOURED_UNTIL, T1000.plusMinutes(15).toEpochSecond()));

		// a plan that does not reach the next quarter-hour
		scheduler.withPlannedSoc(null, Map.of(t1000, 5));
		test.next(expensive("no plan: the measured SoC stays in force") //
				.output(NO_SOC_PLAN, true) //
				.output(FAVOURED_UNTIL, T1000.plusHours(38).toEpochSecond()));

		test.deactivate();
		assertEquals(0, scheduler.subscribers());
	}

	@Test
	void thePlannedSocCountsWithinTheWindowOfTheLimiter() throws Exception {
		final var clock = new TimeLeapClock(NOW, ZoneOffset.UTC);
		final var scheduler = new DummyEnergyScheduler();
		final var limiter = new DummyLimiterCluster("limiterCluster0");
		final var meter = new DummyHeatPumpMeter(METER);
		final var sut = new ControllerHeatPumpKValueImpl(Runnable::run);
		final var test = new ControllerTest(sut) //
				.addReference("componentManager",
						new DummyComponentManager(clock).addComponent(meter).addComponent(limiter)) //
				.addReference("sum", new DummySum()) //
				.addReference("weather", weather()) //
				.addReference("tariffManager", expensiveTariff(clock)) //
				.addReference("energyScheduler", scheduler) //
				.addComponent(meter).addComponent(limiter) //
				.activate(MyConfig.create() //
						.setId(CTRL) //
						.setMeterId(METER) //
						.setLimiterId("limiterCluster0") //
						.build());
		final var t1000 = T1000.toInstant();
		// planned as the SoC of the whole battery: 40 %, then 30 %
		scheduler.withPlannedSoc(null, Map.of(//
				t1000.plusSeconds(900), 40, //
				t1000.plusSeconds(1800), 30));
		// 10 kWh, of which the limiter keeps the lower 20 %
		test.next(expensive("10:07") //
				.input(ESS_SOC, 60) //
				.input(ESS_CAPACITY, 10000) //
				.input("limiterCluster0", DummyLimiterCluster.ChannelId.MIN_ENERGY, 2000) //
				.input("limiterCluster0", DummyLimiterCluster.ChannelId.MAX_ENERGY, 10000) //
				.input("limiterCluster0", DummyLimiterCluster.ChannelId.NET_SOC, 50) //
				.output(USABLE_SOC, 50) //
				.output(STORAGE_BONUS, 25) //
				.output(K_VALUE, 118) //
				// 40 % are 25 % of the window: 93 + 13; 30 % are 12.5 %: 93 + 6
				.output(FAVOURED_FROM, T1000.toEpochSecond()) //
				.output(FAVOURED_UNTIL, T1000.plusMinutes(30).toEpochSecond()));
		test.deactivate();
	}

	@Test
	void withoutBonusTheOptimizerIsNotAsked() throws Exception {
		final var clock = new TimeLeapClock(NOW, ZoneOffset.UTC);
		final var scheduler = new DummyEnergyScheduler();
		final var sut = new ControllerHeatPumpKValueImpl(Runnable::run);
		final var test = test(sut, clock) //
				.addReference("tariffManager", expensiveTariff(clock)) //
				.addReference("energyScheduler", scheduler) //
				.activate(MyConfig.create() //
						.setId(CTRL) //
						.setStorageFactor(0) //
						.build());
		test.next(expensive("switched off") //
				.input(ESS_SOC, 60) //
				.output(K_VALUE, 93) //
				.output(NO_SOC_PLAN, false));
		assertEquals(0, scheduler.subscribers());

		// switched on while running
		test.modified(MyConfig.create() //
				.setId(CTRL) //
				.build());
		test.next(expensive("switched on") //
				.output(K_VALUE, 123));
		assertEquals(1, scheduler.subscribers());

		// and off again
		test.modified(MyConfig.create() //
				.setId(CTRL) //
				.setStorageFactor(0) //
				.build());
		test.next(expensive("switched off again") //
				.output(K_VALUE, 93));
		assertEquals(0, scheduler.subscribers());
		test.deactivate();
	}

	@Test
	void switchingTheReportAsksTheOptimizerToPlanAgain() throws Exception {
		final var clock = new TimeLeapClock(NOW, ZoneOffset.UTC);
		final var sut = new ControllerHeatPumpKValueImpl();
		final var reasons = new ArrayList<String>();
		final var test = test(sut, clock) //
				.activate(MyConfig.create() //
						.setId(CTRL) //
						.build());
		((AbstractEnergyScheduleHandler<?, ?>) sut.getEnergyScheduleHandler())
				.setOnRescheduleCallback((reason, mode) -> reasons.add(reason));
		assertFalse(sut.isEnergySchedulingEnabled());

		// another setting changes: nothing to plan again
		test.modified(MyConfig.create() //
				.setId(CTRL) //
				.setCorrectionDays(3) //
				.build());
		assertEquals(0, reasons.size());

		// switched on
		test.modified(MyConfig.create() //
				.setId(CTRL) //
				.setCorrectionDays(3) //
				.setReportToOptimizer(true) //
				.build());
		assertTrue(sut.isEnergySchedulingEnabled());
		assertEquals(1, reasons.size());

		// and off again
		test.modified(MyConfig.create() //
				.setId(CTRL) //
				.setCorrectionDays(3) //
				.build());
		assertFalse(sut.isEnergySchedulingEnabled());
		assertEquals(2, reasons.size());
		test.deactivate();
	}

	/**
	 * The history: two days in which the house took 20 % more heat than the line
	 * expects, and today's half hour before the start with 1000 W expected and
	 * 2000 W measured.
	 *
	 * @param timedata the {@link DummyTimedata} to fill
	 */
	private static void fillHistory(DummyTimedata timedata) {
		final var heat = new ChannelAddress(MONITOR, "TotalHeatOutput");
		final var temperature = new ChannelAddress(CTRL, "OutsideTemperature");
		for (var t = T1000.minusHours(48); t.isBefore(T1000); t = t.plusHours(1)) {
			timedata.add(t, temperature, new JsonPrimitive(6.));
			timedata.add(t, heat, new JsonPrimitive(1.2 * HeatDemandCalculator.demand(HEAT_PARAMS, 6, t.getHour(), 1)));
		}
		final var predictedPower = new ChannelAddress(CTRL, "PredictedPower");
		final var meterPower = new ChannelAddress(METER, "ActivePower");
		timedata.add(T1000.minusMinutes(30), predictedPower, 1000);
		timedata.add(T1000.minusMinutes(30), meterPower, 2000);
		timedata.add(T1000.minusMinutes(15), predictedPower, 1000);
		timedata.add(T1000.minusMinutes(15), meterPower, 2000);
		// the quarter-hour of the start: seven minutes of it
		timedata.add(T1000, predictedPower, 1200);
		timedata.add(T1000, meterPower, 2400);
	}

	@Test
	void afterAStartTheDayAndTheFactorComeFromTheHistory() throws Exception {
		final var clock = new TimeLeapClock(NOW, ZoneOffset.UTC);
		final var timedata = new DummyTimedata("timedata0");
		fillHistory(timedata);
		final var sut = new ControllerHeatPumpKValueImpl(Runnable::run);
		test(sut, clock) //
				.addReference("tariffManager", tariff(clock)) //
				.addReference("timedata", timedata) //
				.activate(MyConfig.create() //
						.setId(CTRL) //
						.setMeterId(METER) //
						.setMonitorId(MONITOR) //
						.build()) //
				.next(running("10:07") //
						// 20 % above the line
						.output(HEAT_DEMAND, 5209) //
						.output(PREDICTED_POWER, 1725) //
						// 2 x 15 minutes and 7 minutes before the start
						.output(CONSUMED_ENERGY_TODAY, 1280) //
						.output(PREDICTED_ENERGY_SO_FAR, 640) //
						.output(PREDICTED_ENERGY_TODAY, 3889) //
						.onAfterControllersCallbacks(() -> {
							assertEquals(1.2, (Double) sut.channel(HEAT_DEMAND_FACTOR).getNextValue().get(), DELTA);
						})) //
				// counted on from here; the history is not added a second time
				.next(running("10:08").timeleap(clock, 1, MINUTES) //
						.output(CONSUMED_ENERGY_TODAY, 1320) //
						.output(PREDICTED_ENERGY_SO_FAR, 669)) //
				.deactivate();
	}

	@Test
	void theLineIsUsedAsItIsIfConfigured() throws Exception {
		final var clock = new TimeLeapClock(NOW, ZoneOffset.UTC);
		final var timedata = new DummyTimedata("timedata0");
		fillHistory(timedata);
		final var sut = new ControllerHeatPumpKValueImpl(Runnable::run);
		test(sut, clock) //
				.addReference("tariffManager", tariff(clock)) //
				.addReference("timedata", timedata) //
				.activate(MyConfig.create() //
						.setId(CTRL) //
						.setMeterId(METER) //
						.setMonitorId(MONITOR) //
						.setCorrectionDays(0) //
						.build()) //
				.next(running("10:07") //
						.output(HEAT_DEMAND, 4341) //
						.output(PREDICTED_POWER, 1437) //
						// the day is read all the same
						.output(CONSUMED_ENERGY_TODAY, 1280) //
						.onAfterControllersCallbacks(() -> {
							assertNull(sut.channel(HEAT_DEMAND_FACTOR).getNextValue().get());
						})) //
				.deactivate();
	}

	/** A Timedata that is not ready for its first query. */
	private static class StartingTimedata extends DummyTimedata {

		private boolean ready = false;

		public StartingTimedata(String id) {
			super(id);
		}

		@Override
		public SortedMap<ZonedDateTime, SortedMap<ChannelAddress, JsonElement>> queryHistoricData(String edgeId,
				ZonedDateTime fromDate, ZonedDateTime toDate, Set<ChannelAddress> channels, Resolution resolution)
				throws OpenemsNamedException {
			if (!this.ready) {
				this.ready = true;
				throw new OpenemsException("not ready");
			}
			return super.queryHistoricData(edgeId, fromDate, toDate, channels, resolution);
		}
	}

	@Test
	void aFailedHistoryIsReadAgainLater() throws Exception {
		final var clock = new TimeLeapClock(NOW, ZoneOffset.UTC);
		final var timedata = new StartingTimedata("timedata0");
		fillHistory(timedata);
		final var sut = new ControllerHeatPumpKValueImpl(Runnable::run);
		test(sut, clock) //
				.addReference("tariffManager", tariff(clock)) //
				.addReference("timedata", timedata) //
				.activate(MyConfig.create() //
						.setId(CTRL) //
						.setMeterId(METER) //
						.setMonitorId(MONITOR) //
						.build()) //
				.next(running("10:07: the query fails") //
						.output(HEAT_DEMAND, 4341) //
						.output(CONSUMED_ENERGY_TODAY, 0)) //
				.next(running("10:08: not yet again").timeleap(clock, 1, MINUTES) //
						.output(HEAT_DEMAND, 4341) //
						.output(CONSUMED_ENERGY_TODAY, 40)) //
				.next(running("10:12: read again").timeleap(clock, 4, MINUTES) //
						.output(HEAT_DEMAND, 5209) //
						// 5 minutes counted, and the day before the start at 10:07
						.output(CONSUMED_ENERGY_TODAY, 200 + 1280)) //
				.deactivate();
	}

	@Test
	void aNewDayStartsAtZero() throws Exception {
		final var clock = new TimeLeapClock(Instant.parse("2026-12-21T23:58:00Z"), ZoneOffset.UTC);
		final var sut = new ControllerHeatPumpKValueImpl();
		test(sut, clock) //
				.activate(MyConfig.create() //
						.setId(CTRL) //
						.setMeterId(METER) //
						.build()) //
				.next(running("23:58") //
						.output(CONSUMED_ENERGY_TODAY, 0)) //
				.next(running("23:59").timeleap(clock, 1, MINUTES) //
						.output(CONSUMED_ENERGY_TODAY, 40)) //
				.next(running("00:01").timeleap(clock, 2, MINUTES) //
						.output(CONSUMED_ENERGY_TODAY, 80)) //
				.deactivate();
	}
}
