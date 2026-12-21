package io.openems.edge.controller.heatpump.kvalue;

import static io.openems.edge.common.sum.Sum.ChannelId.ESS_SOC;
import static io.openems.edge.common.sum.Sum.ChannelId.GRID_BUY_PRICE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.COP;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.ELECTRICITY_PRICE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.HEAT_PUMP_FAVOURED;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.K_VALUE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.NO_ELECTRICITY_PRICE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.NO_OUTSIDE_TEMPERATURE;
import static io.openems.edge.controller.heatpump.kvalue.ControllerHeatPumpKValue.ChannelId.OUTSIDE_TEMPERATURE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;

import io.openems.common.channel.AccessMode;
import io.openems.edge.common.modbusslave.ModbusRecord;
import io.openems.edge.common.sum.DummySum;
import io.openems.edge.common.test.AbstractComponentTest.TestCase;
import io.openems.edge.controller.test.ControllerTest;
import io.openems.edge.weather.api.QuarterlyWeatherSnapshot;
import io.openems.edge.weather.test.DummyWeather;

public class ControllerHeatPumpKValueImplTest {

	private static final double DELTA = 1e-9;

	private static DummyWeather weather(double temperature) {
		return new DummyWeather("weather0") //
				.setCurrentWeather(new QuarterlyWeatherSnapshot(ZonedDateTime.now(), 0, 0, 0, 0, temperature, 0, 0));
	}

	@Test
	void calculatesFromPriceTemperatureAndSoc() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		new ControllerTest(sut) //
				.addReference("sum", new DummySum()) //
				.addReference("weather", weather(12)) //
				.activate(MyConfig.create() //
						.setId("ctrlHeatPumpKValue0") //
						.setSocBonusFactor(0.025) //
						.build()) //
				.next(new TestCase() //
						.input(GRID_BUY_PRICE, 413.3) //
						.input(ESS_SOC, 57) //
						.output(K_VALUE, 123) //
						.output(HEAT_PUMP_FAVOURED, true) //
						.output(OUTSIDE_TEMPERATURE, 12.0) //
						.output(ELECTRICITY_PRICE, 413.3) //
						.output(NO_OUTSIDE_TEMPERATURE, false) //
						.output(NO_ELECTRICITY_PRICE, false) //
						.onAfterControllersCallbacks(() -> {
							assertEquals(3.86, sut.getCopChannel().getNextValue().get(), DELTA);
							assertEquals(501.8, sut.getBreakEvenPriceChannel().getNextValue().get(), DELTA);
						})) //
				// expensive electricity: gas is cheaper
				.next(new TestCase() //
						.input(GRID_BUY_PRICE, 550.0) //
						.input(ESS_SOC, 57) //
						// the debug log shows the values of the previous cycle
						.onAfterProcessImage(() -> assertEquals("K:123|COP:3.86|12.0 C|HeatPump up to 50.2 ct",
								sut.debugLog())) //
						.output(K_VALUE, 93) //
						.output(HEAT_PUMP_FAVOURED, false)) //
				.deactivate();
	}

	@Test
	void appliesTheTemperatureCorrection() throws Exception {
		new ControllerTest(new ControllerHeatPumpKValueImpl()) //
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
						})) //
				.deactivate();
	}

	@Test
	void withoutWeatherThereIsNoKValue() throws Exception {
		final var sut = new ControllerHeatPumpKValueImpl();
		new ControllerTest(sut) //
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

	private static void assertRegister(int expected, ModbusRecord record, ControllerHeatPumpKValueImpl sut) {
		assertArrayEquals(new byte[] { (byte) (expected >> 8), (byte) expected }, record.getValue(sut),
				record.toString());
	}
}
