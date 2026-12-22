package io.openems.edge.controller.heatpump.kvalue;

import static io.openems.edge.common.sum.Sum.ChannelId.CONSUMPTION_ACTIVE_POWER;
import static io.openems.edge.common.sum.Sum.ChannelId.ESS_CAPACITY;
import static io.openems.edge.common.sum.Sum.ChannelId.ESS_SOC;
import static io.openems.edge.common.sum.Sum.ChannelId.GRID_ACTIVE_POWER;
import static io.openems.edge.common.sum.Sum.ChannelId.GRID_BUY_PRICE;
import static io.openems.edge.common.sum.Sum.ChannelId.PRODUCTION_ACTIVE_POWER;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.COP;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.ELECTRICITY_PRICE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.GRID_K_VALUE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.GRID_SHARE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.HEAT_PUMP_FAVOURED;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.K_VALUE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.NO_ELECTRICITY_PRICE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.NO_OUTSIDE_TEMPERATURE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.NO_SOC_PLAN;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.NO_SOC_WINDOW;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.NO_STORAGE_PRICE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.OUTSIDE_TEMPERATURE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.SOURCE_K_VALUE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.STORAGE_BONUS;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.STORAGE_DISCHARGE_BLOCKED;
import static io.openems.edge.ess.api.ManagedSymmetricEss.ChannelId.ALLOWED_DISCHARGE_POWER;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.STORAGE_SHARE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.SURPLUS_SHARE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.USABLE_SOC;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;

import io.openems.common.channel.AccessMode;
import io.openems.edge.common.modbusslave.ModbusRecord;
import io.openems.edge.common.sum.DummySum;
import io.openems.edge.common.test.AbstractComponentTest.TestCase;
import io.openems.edge.common.test.DummyComponentManager;
import io.openems.edge.controller.test.ControllerTest;
import io.openems.edge.ess.api.HybridEss;
import io.openems.edge.ess.api.SymmetricEss;
import io.openems.edge.ess.test.DummyHybridEss;
import io.openems.edge.ess.test.DummyManagedSymmetricEss;
import io.openems.edge.weather.api.QuarterlyWeatherSnapshot;
import io.openems.edge.weather.test.DummyWeather;

public class ControllerHeatPumpKValueImplTest {

	private static final double DELTA = 1e-9;

	private static DummyWeather weather(double temperature) {
		return new DummyWeather("weather0") //
				.setCurrentWeather(new QuarterlyWeatherSnapshot(ZonedDateTime.now(), 0, 0, 0, 0, temperature, 0, 0));
	}

	@Test
	void calculatesFromPriceAndTemperature() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		new ControllerTest(sut) //
				.addReference("componentManager", new DummyComponentManager()) //
				.addReference("sum", new DummySum()) //
				.addReference("weather", weather(12)) //
				.activate(MyConfig.create() //
						.setId("ctrlHeatPumpKValue0") //
						.build()) //
				.next(new TestCase() //
						.input(GRID_BUY_PRICE, 413.3) //
						.output(K_VALUE, 121) //
						.output(GRID_K_VALUE, 121) //
						.output(SOURCE_K_VALUE, 121) //
						.output(HEAT_PUMP_FAVOURED, true) //
						.output(OUTSIDE_TEMPERATURE, 12.0) //
						// no batteries: nothing is added
						.output(USABLE_SOC, null) //
						.output(STORAGE_BONUS, null) //
						.output(NO_SOC_PLAN, false) //
						.output(NO_SOC_WINDOW, false) //
						// neither batteries nor PV: all electricity comes from the grid
						.output(ELECTRICITY_PRICE, 413.3) //
						.output(SURPLUS_SHARE, 0) //
						.output(STORAGE_SHARE, 0) //
						.output(GRID_SHARE, 100) //
						.output(NO_OUTSIDE_TEMPERATURE, false) //
						.output(NO_ELECTRICITY_PRICE, false) //
						.output(NO_STORAGE_PRICE, false) //
						.onAfterControllersCallbacks(() -> {
							assertEquals(3.86, sut.getCopChannel().getNextValue().get(), DELTA);
							assertEquals(501.8, sut.getBreakEvenPriceChannel().getNextValue().get(), DELTA);
						})) //
				// expensive electricity: gas is cheaper
				.next(new TestCase() //
						.input(GRID_BUY_PRICE, 550.0) //
						// the debug log shows the values of the previous cycle
						.onAfterProcessImage(() -> assertEquals(
								"K:121|Grid K:121|COP:3.86|12.0 C|Grid up to 50.2 ct", sut.debugLog())) //
						.output(K_VALUE, 91) //
						.output(HEAT_PUMP_FAVOURED, false)) //
				.deactivate();
	}

	@Test
	void appliesTheTemperatureCorrection() throws Exception {
		new ControllerTest(new ControllerHeatPumpKValueImpl()) //
				.addReference("componentManager", new DummyComponentManager()) //
				.addReference("sum", new DummySum()) //
				.addReference("weather", weather(8)) //
				.activate(MyConfig.create() //
						.setId("ctrlHeatPumpKValue0") //
						.setTemperatureOffset(4) //
						.build()) //
				.next(new TestCase() //
						.input(GRID_BUY_PRICE, 413.3) //
						.output(OUTSIDE_TEMPERATURE, 12.0) //
						.output(K_VALUE, 121)) //
				.deactivate();
	}

	@Test
	void withoutPriceThereIsNoKValue() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		new ControllerTest(sut) //
				.addReference("componentManager", new DummyComponentManager()) //
				.addReference("sum", new DummySum()) //
				.addReference("weather", weather(0)) //
				.activate(MyConfig.create() //
						.setId("ctrlHeatPumpKValue0") //
						.build()) //
				.next(new TestCase() //
						.input(GRID_BUY_PRICE, null) //
						.output(K_VALUE, null) //
						.output(HEAT_PUMP_FAVOURED, null) //
						.output(NO_ELECTRICITY_PRICE, true) //
						.output(NO_OUTSIDE_TEMPERATURE, false) //
						.onAfterControllersCallbacks(() -> {
							// COP and break-even price need the temperature only
							assertEquals(2.18, sut.getCopChannel().getNextValue().get(), DELTA);
							assertEquals(283.4, sut.getBreakEvenPriceChannel().getNextValue().get(), DELTA);
						}) //
						.output(ELECTRICITY_PRICE, null) //
						.output(GRID_SHARE, null)) //
				.deactivate();
	}

	@Test
	void withoutWeatherThereIsNoKValue() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		new ControllerTest(sut) //
				.addReference("componentManager", new DummyComponentManager()) //
				.addReference("sum", new DummySum()) //
				.activate(MyConfig.create() //
						.setId("ctrlHeatPumpKValue0") //
						.build()) //
				.next(new TestCase() //
						.input(GRID_BUY_PRICE, 413.3) //
						.output(K_VALUE, null) //
						.output(COP, null) //
						.output(OUTSIDE_TEMPERATURE, null) //
						.output(NO_OUTSIDE_TEMPERATURE, true) //
						.output(NO_ELECTRICITY_PRICE, false)) //
				.next(new TestCase() //
						.onAfterProcessImage(() -> assertEquals("K:-", sut.debugLog()))) //
				.deactivate();
	}

	@Test
	void weatherWithoutCurrentValueGivesNoKValue() throws Exception {
		new ControllerTest(new ControllerHeatPumpKValueImpl()) //
				.addReference("componentManager", new DummyComponentManager()) //
				.addReference("sum", new DummySum()) //
				.addReference("weather", new DummyWeather("weather0")) //
				.activate(MyConfig.create() //
						.setId("ctrlHeatPumpKValue0") //
						.build()) //
				.next(new TestCase() //
						.input(GRID_BUY_PRICE, 413.3) //
						.output(K_VALUE, null) //
						.output(NO_OUTSIDE_TEMPERATURE, true)) //
				.deactivate();
	}

	@Test
	void modbusRegistersAreScaledIntegers() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		final var records = ControllerHeatPumpKValue.getModbusSlaveNatureTable(AccessMode.READ_ONLY)
				.getModbusRecords();
		new ControllerTest(sut) //
				.addReference("componentManager", new DummyComponentManager()) //
				.addReference("sum", new DummySum()) //
				.addReference("weather", weather(-3.5)) //
				.activate(MyConfig.create() //
						.setId("ctrlHeatPumpKValue0") //
						.build()) //
				.next(new TestCase() //
						.input(GRID_BUY_PRICE, 300.4)) //
				// the registers show the process image, i.e. the previous cycle
				.next(new TestCase() //
						.onAfterProcessImage(() -> {
							// COP at -3.5 °C is 1.69, break-even 21.97 ct/kWh
							assertRegister(73, records[0], sut); // K-value
							assertRegister(0, records[1], sut); // heat pump favoured
							assertRegister(169, records[2], sut); // COP x 100
							assertRegister(-35, records[3], sut); // temperature x 10
							assertRegister(300, records[4], sut); // price [0.1 ct/kWh]
							assertRegister(220, records[5], sut); // break-even price [0.1 ct/kWh]
						})) //
				.deactivate();
	}

	@Test
	void modbusRegistersWithoutValueReadAsUndefined() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		final var records = ControllerHeatPumpKValue.getModbusSlaveNatureTable(AccessMode.READ_ONLY)
				.getModbusRecords();
		new ControllerTest(sut) //
				.addReference("componentManager", new DummyComponentManager()) //
				.addReference("sum", new DummySum()) //
				.activate(MyConfig.create() //
						.setId("ctrlHeatPumpKValue0") //
						.build()) //
				.next(new TestCase()) //
				.next(new TestCase() //
						.onAfterProcessImage(() -> {
							assertRegister(32767, records[0], sut); // K-value
							assertRegister(65535, records[1], sut); // heat pump favoured
							assertRegister(32767, records[2], sut); // COP
						})) //
				.deactivate();
	}

	private static final String PRICE_SMALL = "essEnergyPrice0";
	private static final String PRICE_LARGE = "essEnergyPrice1";
	private static final String ESS_SMALL = "ess0";
	private static final String ESS_LARGE = "ess1";
	private static final String METER = "meter9";

	/**
	 * A house like the one this controller was written for: a small hybrid ESS
	 * with PV electricity at 23.5 ct, a large ESS charged from the grid at 42.3
	 * ct, the grid at 46 ct, 5 °C outside (COP 2.88, the heat pump is cheaper up
	 * to 37.44 ct).
	 *
	 * @param sut    the controller
	 * @param config the configuration
	 * @return the test, activated
	 * @throws Exception on error
	 */
	private static ControllerTest house(ControllerHeatPumpKValueImpl sut, MyConfig.Builder config) throws Exception {
		final var essSmall = new DummyHybridEss(ESS_SMALL);
		final var essLarge = new DummyManagedSymmetricEss(ESS_LARGE);
		final var priceSmall = new DummyEssEnergyPrice(PRICE_SMALL, ESS_SMALL);
		final var priceLarge = new DummyEssEnergyPrice(PRICE_LARGE, ESS_LARGE);
		final var meter = new DummyHeatPumpMeter(METER);
		final var test = new ControllerTest(sut) //
				.addReference("componentManager", new DummyComponentManager() //
						.addComponent(essSmall).addComponent(essLarge) //
						.addComponent(priceSmall).addComponent(priceLarge) //
						.addComponent(meter)) //
				.addReference("sum", new DummySum()) //
				.addReference("weather", weather(5)) //
				.addComponent(essSmall).addComponent(essLarge) //
				.addComponent(priceSmall).addComponent(priceLarge) //
				.addComponent(meter);
		test.activate(config //
				.setId("ctrlHeatPumpKValue0") //
				.setMeterId(METER) //
				.build());
		return test;
	}

	private static TestCase houseCase(String description) {
		return new TestCase(description) //
				.input(GRID_BUY_PRICE, 460.) //
				.input(PRODUCTION_ACTIVE_POWER, 0) //
				.input(PRICE_SMALL, DummyEssEnergyPrice.ChannelId.PRICE, 235.) //
				.input(PRICE_SMALL, DummyEssEnergyPrice.ChannelId.STORED_ENERGY, 3300) //
				.input(PRICE_LARGE, DummyEssEnergyPrice.ChannelId.PRICE, 423.) //
				.input(PRICE_LARGE, DummyEssEnergyPrice.ChannelId.STORED_ENERGY, 25000);
	}

	@Test
	void valuesTheElectricityByItsSource() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		house(sut, MyConfig.create().setEnergyPriceIds(PRICE_SMALL, PRICE_LARGE)) //
				.next(houseCase("running on the large battery") //
						.input(METER, DummyHeatPumpMeter.ChannelId.ACTIVE_POWER, 3000) //
						.input(CONSUMPTION_ACTIVE_POWER, 3500) //
						.input(GRID_ACTIVE_POWER, 16) //
						.input(ESS_LARGE, SymmetricEss.ChannelId.ACTIVE_POWER, 3500) //
						.input(ESS_SMALL, HybridEss.ChannelId.DC_DISCHARGE_POWER, 0) //
						.output(ELECTRICITY_PRICE, 423.) //
						.output(SURPLUS_SHARE, 0) //
						.output(STORAGE_SHARE, 100) //
						.output(GRID_SHARE, 0) //
						.output(NO_STORAGE_PRICE, false) //
						// 100 x 37.44 / 42.3
						.output(SOURCE_K_VALUE, 89) //
						// what decides is the grid price: 100 x 37.44 / 46
						.output(K_VALUE, 81) //
						.output(HEAT_PUMP_FAVOURED, false)) //
				.next(houseCase("running on the grid, the batteries are kept back") //
						.input(CONSUMPTION_ACTIVE_POWER, 3500) //
						.input(GRID_ACTIVE_POWER, 3500) //
						.input(ESS_LARGE, SymmetricEss.ChannelId.ACTIVE_POWER, 0) //
						.output(ELECTRICITY_PRICE, 460.) //
						.output(STORAGE_SHARE, 0) //
						.output(GRID_SHARE, 100) //
						// 100 x 37.44 / 46
						.output(SOURCE_K_VALUE, 81) //
						.output(K_VALUE, 81)) //
				.next(houseCase("the AC power of a hybrid ESS is PV, only its battery power counts") //
						.input(PRODUCTION_ACTIVE_POWER, 1500) //
						.input(CONSUMPTION_ACTIVE_POWER, 3500) //
						.input(GRID_ACTIVE_POWER, 0) //
						.input(ESS_SMALL, SymmetricEss.ChannelId.ACTIVE_POWER, 1500) //
						.input(ESS_SMALL, HybridEss.ChannelId.DC_DISCHARGE_POWER, 0) //
						.input(ESS_LARGE, SymmetricEss.ChannelId.ACTIVE_POWER, 2000) //
						// 1 kW of the 1.5 kW PV is left over for the heat pump: 1/3 at 7 ct, 2/3
						// at 42.3 ct
						.output(SURPLUS_SHARE, 33) //
						.output(STORAGE_SHARE, 67) //
						.output(GRID_SHARE, 0) //
						.onAfterControllersCallbacks(() -> assertEquals((70 + 2 * 423) / 3.,
								sut.getElectricityPriceChannel().getNextValue().get(), DELTA))) //
				.next(houseCase("off, with PV surplus for the typical power") //
						.input(METER, DummyHeatPumpMeter.ChannelId.ACTIVE_POWER, 0) //
						.input(PRODUCTION_ACTIVE_POWER, 3000) //
						.input(CONSUMPTION_ACTIVE_POWER, 500) //
						.input(GRID_ACTIVE_POWER, -2500) //
						.input(ESS_SMALL, SymmetricEss.ChannelId.ACTIVE_POWER, 3000) //
						.input(ESS_LARGE, SymmetricEss.ChannelId.ACTIVE_POWER, 0) //
						.output(ELECTRICITY_PRICE, 70.) //
						.output(SURPLUS_SHARE, 100) //
						// 100 x 37.44 / 7
						.output(SOURCE_K_VALUE, 535) //
						// the comparison value does not decide
						.output(K_VALUE, 81) //
						.output(HEAT_PUMP_FAVOURED, false)) //
				.deactivate();
	}

	@Test
	void withoutBatteryPricesTheBatteryCountsAsGrid() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		house(sut, MyConfig.create()) //
				.next(houseCase("running on the large battery") //
						.input(METER, DummyHeatPumpMeter.ChannelId.ACTIVE_POWER, 3000) //
						.input(CONSUMPTION_ACTIVE_POWER, 3500) //
						.input(GRID_ACTIVE_POWER, 16) //
						.input(ESS_LARGE, SymmetricEss.ChannelId.ACTIVE_POWER, 3500) //
						.output(ELECTRICITY_PRICE, 460.) //
						.output(STORAGE_SHARE, 0) //
						.output(GRID_SHARE, 100) //
						.output(NO_STORAGE_PRICE, false) //
						.output(SOURCE_K_VALUE, 81) //
						.output(K_VALUE, 81)) //
				.deactivate();
	}

	@Test
	void aMissingBatteryPriceIsReported() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		house(sut, MyConfig.create().setEnergyPriceIds(PRICE_LARGE, "essEnergyPrice9")) //
				.next(houseCase("the price of the battery is not known yet") //
						.input(PRICE_LARGE, DummyEssEnergyPrice.ChannelId.PRICE, null) //
						.input(METER, DummyHeatPumpMeter.ChannelId.ACTIVE_POWER, 3000) //
						.input(CONSUMPTION_ACTIVE_POWER, 3500) //
						.input(GRID_ACTIVE_POWER, 16) //
						.input(ESS_LARGE, SymmetricEss.ChannelId.ACTIVE_POWER, 3500) //
						// the battery feeds the heat pump, valued at the grid price
						.output(ELECTRICITY_PRICE, 460.) //
						.output(STORAGE_SHARE, 100) //
						.output(NO_STORAGE_PRICE, true)) //
				.deactivate();
	}

	@Test
	void aBatteryPriceComponentThatDoesNotExistIsReported() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		house(sut, MyConfig.create().setEnergyPriceIds("essEnergyPrice9")) //
				.next(houseCase("the configured component does not exist") //
						.input(CONSUMPTION_ACTIVE_POWER, 500) //
						.input(GRID_ACTIVE_POWER, 500) //
						.output(ELECTRICITY_PRICE, 460.) //
						.output(GRID_SHARE, 100) //
						.output(NO_STORAGE_PRICE, true)) //
				.deactivate();
	}

	private static final String LIMITER = "limiterCluster0";

	// 46 ct from the grid, 5 °C outside: 81 at the grid price
	private static TestCase gridCase(String description) {
		return new TestCase(description) //
				.input(GRID_BUY_PRICE, 460.);
	}

	@Test
	void aChargedBatteryAddsToTheKValue() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		house(sut, MyConfig.create()) //
				.next(houseCase("62 % SoC, no limiter: half a point per percent") //
						.input(ESS_SOC, 62) //
						.output(GRID_K_VALUE, 81) //
						.output(USABLE_SOC, 62) //
						.output(STORAGE_BONUS, 31) //
						.output(K_VALUE, 112) //
						.output(HEAT_PUMP_FAVOURED, true) //
						// nobody delivers a planned SoC
						.output(NO_SOC_PLAN, true) //
						.output(NO_SOC_WINDOW, false)) //
				.next(houseCase("30 % SoC: not enough") //
						.input(ESS_SOC, 30) //
						.onAfterProcessImage(() -> assertEquals(
								"K:112|Grid K:81|Storage +31|COP:2.88|5.0 C|Grid up to 37.4 ct", sut.debugLog())) //
						.output(STORAGE_BONUS, 15) //
						.output(K_VALUE, 96) //
						.output(HEAT_PUMP_FAVOURED, false)) //
				.next(houseCase("empty") //
						.input(ESS_SOC, 0) //
						.output(USABLE_SOC, 0) //
						.output(STORAGE_BONUS, 0) //
						.output(K_VALUE, 81)) //
				.deactivate();
	}

	@Test
	void theReserveOfTheBatteriesStaysForTheHouse() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		house(sut, MyConfig.create().setStorageReserve(40)) //
				.next(houseCase("62 % SoC: only the 22 % above the reserve count") //
						.input(ESS_SOC, 62) //
						.output(GRID_K_VALUE, 81) //
						.output(USABLE_SOC, 62) //
						.output(STORAGE_BONUS, 11) //
						.output(K_VALUE, 92) //
						.output(HEAT_PUMP_FAVOURED, false)) //
				.next(houseCase("90 % SoC") //
						.input(ESS_SOC, 90) //
						.output(STORAGE_BONUS, 25) //
						.output(K_VALUE, 106) //
						.output(HEAT_PUMP_FAVOURED, true)) //
				.next(houseCase("at the reserve the grid price decides alone") //
						.input(ESS_SOC, 40) //
						.output(STORAGE_BONUS, 0) //
						.output(K_VALUE, 81)) //
				.next(houseCase("below the reserve as well") //
						.input(ESS_SOC, 25) //
						.output(USABLE_SOC, 25) //
						.output(STORAGE_BONUS, 0) //
						.output(K_VALUE, 81)) //
				.deactivate();
	}

	@Test
	void theFactorOfTheBatteriesIsConfigurable() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		house(sut, MyConfig.create().setStorageFactor(0.25)) //
				.next(houseCase("a quarter of a point per percent") //
						.input(ESS_SOC, 62) //
						.output(STORAGE_BONUS, 16) //
						.output(K_VALUE, 97)) //
				.deactivate();

		final var off = new ControllerHeatPumpKValueImpl();
		house(off, MyConfig.create().setStorageFactor(0)) //
				.next(houseCase("switched off") //
						.input(ESS_SOC, 62) //
						.output(USABLE_SOC, 62) //
						.output(STORAGE_BONUS, 0) //
						.output(K_VALUE, 81) //
						// no bonus, no plan needed
						.output(NO_SOC_PLAN, false)) //
				.deactivate();
	}

	@Test
	void onlyTheSocWithinTheWindowOfTheLimiterCounts() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		final var limiter = new DummyLimiterCluster(LIMITER);
		final var meter = new DummyHeatPumpMeter(METER);
		new ControllerTest(sut) //
				.addReference("componentManager", new DummyComponentManager().addComponent(limiter).addComponent(meter)) //
				.addReference("sum", new DummySum()) //
				.addReference("weather", weather(5)) //
				.addComponent(limiter).addComponent(meter) //
				.activate(MyConfig.create() //
						.setId("ctrlHeatPumpKValue0") //
						.setLimiterId(LIMITER) //
						.build()) //
				// 47.4 kWh, of which the limiters keep the lower 20 %
				.next(gridCase("the limiter says what is usable: 53 % of its window") //
						.input(ESS_SOC, 62) //
						.input(ESS_CAPACITY, 47443) //
						.input(LIMITER, DummyLimiterCluster.ChannelId.MIN_ENERGY, 9489) //
						.input(LIMITER, DummyLimiterCluster.ChannelId.MAX_ENERGY, 47443) //
						.input(LIMITER, DummyLimiterCluster.ChannelId.NET_SOC, 53) //
						.output(USABLE_SOC, 53) //
						.output(STORAGE_BONUS, 27) //
						.output(K_VALUE, 108) //
						.output(NO_SOC_WINDOW, false)) //
				.next(gridCase("without its figure the SoC is converted with the window") //
						.input(ESS_SOC, 70) //
						.input(ESS_CAPACITY, 47443) //
						.input(LIMITER, DummyLimiterCluster.ChannelId.MIN_ENERGY, 9489) //
						.input(LIMITER, DummyLimiterCluster.ChannelId.MAX_ENERGY, 47443) //
						.input(LIMITER, DummyLimiterCluster.ChannelId.NET_SOC, null) //
						// (70 - 20) / 80
						.output(USABLE_SOC, 62) //
						.output(STORAGE_BONUS, 31) //
						.output(K_VALUE, 112) //
						.output(NO_SOC_WINDOW, false)) //
				.next(gridCase("at the lower end of the window nothing is usable") //
						.input(ESS_SOC, 20) //
						.input(ESS_CAPACITY, 47443) //
						.input(LIMITER, DummyLimiterCluster.ChannelId.MIN_ENERGY, 9489) //
						.input(LIMITER, DummyLimiterCluster.ChannelId.MAX_ENERGY, 47443) //
						.output(USABLE_SOC, 0) //
						.output(STORAGE_BONUS, 0) //
						.output(K_VALUE, 81)) //
				.next(gridCase("the limiter delivers nothing: the whole SoC counts") //
						.input(ESS_SOC, 62) //
						.input(ESS_CAPACITY, 47443) //
						.input(LIMITER, DummyLimiterCluster.ChannelId.MIN_ENERGY, null) //
						.input(LIMITER, DummyLimiterCluster.ChannelId.MAX_ENERGY, null) //
						.output(USABLE_SOC, 62) //
						.output(STORAGE_BONUS, 31) //
						.output(NO_SOC_WINDOW, true)) //
				.deactivate();
	}

	@Test
	void batteriesThatMayNotDischargeAddNothing() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		house(sut, MyConfig.create()) //
				.next(houseCase("no limiter: both batteries allow discharging") //
						.input(ESS_SOC, 62) //
						.input(ESS_SMALL, ALLOWED_DISCHARGE_POWER, 5000) //
						.input(ESS_LARGE, ALLOWED_DISCHARGE_POWER, 0) //
						.output(STORAGE_BONUS, 31) //
						.output(K_VALUE, 112) //
						.output(STORAGE_DISCHARGE_BLOCKED, false)) //
				.next(houseCase("no limiter: no battery may discharge") //
						.input(ESS_SOC, 62) //
						.input(ESS_SMALL, ALLOWED_DISCHARGE_POWER, 0) //
						.input(ESS_LARGE, ALLOWED_DISCHARGE_POWER, 0) //
						.output(USABLE_SOC, 62) //
						.output(STORAGE_BONUS, 0) //
						.output(K_VALUE, 81) //
						.output(HEAT_PUMP_FAVOURED, false) //
						.output(STORAGE_DISCHARGE_BLOCKED, true)) //
				.deactivate();
	}

	@Test
	void theLimiterSaysWhetherTheBatteriesMayDischarge() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		final var limiter = new DummyLimiterCluster(LIMITER);
		final var meter = new DummyHeatPumpMeter(METER);
		new ControllerTest(sut) //
				.addReference("componentManager", new DummyComponentManager().addComponent(limiter).addComponent(meter)) //
				.addReference("sum", new DummySum()) //
				.addReference("weather", weather(5)) //
				.addComponent(limiter).addComponent(meter) //
				.activate(MyConfig.create() //
						.setId("ctrlHeatPumpKValue0") //
						.setLimiterId(LIMITER) //
						.build()) //
				.next(gridCase("the limiter allows discharging") //
						.input(ESS_SOC, 85) //
						.input(ESS_CAPACITY, 47443) //
						.input(LIMITER, DummyLimiterCluster.ChannelId.MIN_ENERGY, 9489) //
						.input(LIMITER, DummyLimiterCluster.ChannelId.MAX_ENERGY, 47443) //
						.input(LIMITER, DummyLimiterCluster.ChannelId.NET_SOC, 81) //
						.input(LIMITER, DummyLimiterCluster.ChannelId.DISCHARGE_POWER_ALLOWED, 10000) //
						.output(STORAGE_BONUS, 41) //
						.output(K_VALUE, 122) //
						.output(STORAGE_DISCHARGE_BLOCKED, false)) //
				.next(gridCase("calibration: the limiter allows no discharging") //
						.input(LIMITER, DummyLimiterCluster.ChannelId.DISCHARGE_POWER_ALLOWED, 0) //
						.output(USABLE_SOC, 81) //
						.output(STORAGE_BONUS, 0) //
						.output(K_VALUE, 81) //
						.output(STORAGE_DISCHARGE_BLOCKED, true)) //
				.next(gridCase("the limiter tells nothing: the SoC counts") //
						.input(LIMITER, DummyLimiterCluster.ChannelId.DISCHARGE_POWER_ALLOWED, null) //
						.output(STORAGE_BONUS, 41) //
						.output(STORAGE_DISCHARGE_BLOCKED, false)) //
				.deactivate();
	}

	@Test
	void aLimiterThatDoesNotExistIsReported() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		house(sut, MyConfig.create().setLimiterId("limiterCluster9")) //
				.next(houseCase("the configured limiter does not exist") //
						.input(ESS_SOC, 62) //
						.input(ESS_CAPACITY, 47443) //
						.output(USABLE_SOC, 62) //
						.output(NO_SOC_WINDOW, true)) //
				.deactivate();
	}

	private static void assertRegister(int expected, ModbusRecord record, ControllerHeatPumpKValueImpl sut) {
		assertArrayEquals(new byte[] { (byte) (expected >> 8), (byte) expected }, record.getValue(sut),
				record.toString());
	}
}
