package io.openems.edge.controller.heatpump.kvalue.monitor;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import io.openems.common.test.DummyConfigurationAdmin;
import io.openems.edge.bridge.modbus.test.DummyModbusBridge;
import io.openems.edge.common.test.AbstractComponentTest.TestCase;
import io.openems.edge.common.test.ComponentTest;

public class HeatPumpMonitorImplTest {

	/** The block is read once per cycle; the second cycle shows it as value. */
	private static final int CYCLES = 2;

	// Registers as the relaying server delivers them: K-value, COP x 100, six
	// temperatures x 10, two request levels, nine flags, heat output and electric
	// power in W, age in s, burner modulation of the gas boiler in %, its boiler
	// and return temperature x 10.
	private static int[] block(int outsideTemperature, int heatPumpActive, int gasActive, int age) {
		return block(outsideTemperature, heatPumpActive, gasActive, age, 0);
	}

	private static int[] block(int outsideTemperature, int heatPumpActive, int gasActive, int age,
			int gasModulation) {
		return new int[] { 134, 386, outsideTemperature, 384, 402, 262, 438, 355, //
				7, 0, //
				1, 0, 0, heatPumpActive, gasActive, 1, 0, 0, 1, //
				5400, 1500, age, //
				gasModulation, 237, 270 };
	}

	@Test
	public void testReadsTheValues() throws Exception {
		var sut = new HeatPumpMonitorImpl();
		new ComponentTest(sut) //
				.addReference("cm", new DummyConfigurationAdmin()) //
				.addReference("setModbus", new DummyModbusBridge("modbus0") //
						.withRegisters(400, block(124, 1, 0, 75))) //
				.activate(MyConfig.create() //
						.setId("heatPumpMonitor0") //
						.setModbusId("modbus0") //
						.build()) //
				.next(new TestCase(), CYCLES) //
				.next(new TestCase() //
						.output(HeatPumpMonitor.ChannelId.LOGO_K_VALUE, 134) //
						.output(HeatPumpMonitor.ChannelId.LOGO_COP, 3.86) //
						.output(HeatPumpMonitor.ChannelId.OUTSIDE_TEMPERATURE, 12.4) //
						.output(HeatPumpMonitor.ChannelId.FLOW_TEMPERATURE_SETPOINT, 38.4) //
						.output(HeatPumpMonitor.ChannelId.FLOW_TEMPERATURE, 40.2) //
						.output(HeatPumpMonitor.ChannelId.RETURN_TEMPERATURE, 26.2) //
						.output(HeatPumpMonitor.ChannelId.STORAGE_TEMPERATURE_TOP, 43.8) //
						.output(HeatPumpMonitor.ChannelId.STORAGE_TEMPERATURE_BOTTOM, 35.5) //
						.output(HeatPumpMonitor.ChannelId.HEAT_PUMP_REQUEST_LEVEL, 7) //
						.output(HeatPumpMonitor.ChannelId.GAS_REQUEST_LEVEL, 0) //
						.output(HeatPumpMonitor.ChannelId.HEAT_PUMP_REQUESTED, true) //
						.output(HeatPumpMonitor.ChannelId.GAS_REQUESTED, false) //
						.output(HeatPumpMonitor.ChannelId.SG_FORCE, false) //
						.output(HeatPumpMonitor.ChannelId.HEAT_PUMP_ACTIVE, true) //
						.output(HeatPumpMonitor.ChannelId.GAS_ACTIVE, false) //
						.output(HeatPumpMonitor.ChannelId.PV_SURPLUS_CONTROL_ACTIVE, true) //
						.output(HeatPumpMonitor.ChannelId.HEAT_PUMP_OVER_TEMPERATURE, false) //
						.output(HeatPumpMonitor.ChannelId.PREFER_GAS, false) //
						.output(HeatPumpMonitor.ChannelId.HEATING_DEMAND, true) //
						.output(HeatPumpMonitor.ChannelId.HEAT_OUTPUT, 5400) //
						.output(HeatPumpMonitor.ChannelId.ELECTRIC_POWER, 1500) //
						.output(HeatPumpMonitor.ChannelId.DATA_AGE, 75) //
						.output(HeatPumpMonitor.ChannelId.DATA_OUTDATED, false) //
						.output(HeatPumpMonitor.ChannelId.GAS_BURNER_MODULATION, 0) //
						.output(HeatPumpMonitor.ChannelId.GAS_BOILER_TEMPERATURE, 23.7) //
						.output(HeatPumpMonitor.ChannelId.GAS_RETURN_TEMPERATURE, 27.0) //
						.output(HeatPumpMonitor.ChannelId.GAS_HEAT_OUTPUT, 0) //
						.output(HeatPumpMonitor.ChannelId.TOTAL_HEAT_OUTPUT, 5400) //
						.onAfterProcessImage(() -> assertEquals(
								"K:134|COP:3.86|Flow setpoint:38.4|Storage:43.8/35.5|HeatPump|Heat:5400 W",
								sut.debugLog()))) //
				.deactivate();
	}

	@Test
	public void testReadsFrostAsNegativeTemperature() throws Exception {
		// -2.5 °C arrives as two's complement
		new ComponentTest(new HeatPumpMonitorImpl()) //
				.addReference("cm", new DummyConfigurationAdmin()) //
				.addReference("setModbus", new DummyModbusBridge("modbus0") //
						.withRegisters(400, block(0x10000 - 25, 0, 1, 75))) //
				.activate(MyConfig.create() //
						.setId("heatPumpMonitor0") //
						.setModbusId("modbus0") //
						.build()) //
				.next(new TestCase(), CYCLES) //
				.next(new TestCase() //
						.output(HeatPumpMonitor.ChannelId.OUTSIDE_TEMPERATURE, -2.5) //
						.output(HeatPumpMonitor.ChannelId.HEAT_PUMP_ACTIVE, false) //
						.output(HeatPumpMonitor.ChannelId.GAS_ACTIVE, true)) //
				.deactivate();
	}

	@Test
	public void testCalculatesTheHeatOfTheGasBoiler() throws Exception {
		// burner at 50 % of 19.8 kW, next to 5.4 kW of the heat pump
		new ComponentTest(new HeatPumpMonitorImpl()) //
				.addReference("cm", new DummyConfigurationAdmin()) //
				.addReference("setModbus", new DummyModbusBridge("modbus0") //
						.withRegisters(400, block(124, 1, 1, 75, 50))) //
				.activate(MyConfig.create() //
						.setId("heatPumpMonitor0") //
						.setModbusId("modbus0") //
						.build()) //
				.next(new TestCase(), CYCLES) //
				.next(new TestCase() //
						.output(HeatPumpMonitor.ChannelId.GAS_BURNER_MODULATION, 50) //
						.output(HeatPumpMonitor.ChannelId.GAS_HEAT_OUTPUT, 9900) //
						.output(HeatPumpMonitor.ChannelId.HEAT_OUTPUT, 5400) //
						.output(HeatPumpMonitor.ChannelId.TOTAL_HEAT_OUTPUT, 15300)) //
				.deactivate();
	}

	@Test
	public void testUsesTheConfiguredHeatOutputOfTheGasBoiler() throws Exception {
		new ComponentTest(new HeatPumpMonitorImpl()) //
				.addReference("cm", new DummyConfigurationAdmin()) //
				.addReference("setModbus", new DummyModbusBridge("modbus0") //
						.withRegisters(400, block(124, 0, 1, 75, 25))) //
				.activate(MyConfig.create() //
						.setId("heatPumpMonitor0") //
						.setModbusId("modbus0") //
						.setGasBoilerPower(18900) //
						.build()) //
				.next(new TestCase(), CYCLES) //
				.next(new TestCase() //
						.output(HeatPumpMonitor.ChannelId.GAS_HEAT_OUTPUT, 4725)) //
				.deactivate();
	}

	@Test
	public void testFlagsOldValues() throws Exception {
		new ComponentTest(new HeatPumpMonitorImpl()) //
				.addReference("cm", new DummyConfigurationAdmin()) //
				.addReference("setModbus", new DummyModbusBridge("modbus0") //
						.withRegisters(400, block(124, 1, 0, 301))) //
				.activate(MyConfig.create() //
						.setId("heatPumpMonitor0") //
						.setModbusId("modbus0") //
						.setMaxAge(300) //
						.build()) //
				.next(new TestCase(), CYCLES) //
				.next(new TestCase() //
						.output(HeatPumpMonitor.ChannelId.DATA_AGE, 301) //
						.output(HeatPumpMonitor.ChannelId.DATA_OUTDATED, true) //
						// the values themselves stay readable
						.output(HeatPumpMonitor.ChannelId.LOGO_K_VALUE, 134)) //
				.deactivate();
	}

	@Test
	public void testReadsFromTheConfiguredAddress() throws Exception {
		new ComponentTest(new HeatPumpMonitorImpl()) //
				.addReference("cm", new DummyConfigurationAdmin()) //
				.addReference("setModbus", new DummyModbusBridge("modbus0") //
						.withRegisters(1000, block(124, 1, 0, 75))) //
				.activate(MyConfig.create() //
						.setId("heatPumpMonitor0") //
						.setModbusId("modbus0") //
						.setStartAddress(1000) //
						.build()) //
				.next(new TestCase(), CYCLES) //
				.next(new TestCase() //
						.output(HeatPumpMonitor.ChannelId.LOGO_K_VALUE, 134) //
						.output(HeatPumpMonitor.ChannelId.DATA_AGE, 75)) //
				.deactivate();
	}

	@Test
	public void testWithoutAnswerThereAreNoValues() throws Exception {
		var sut = new HeatPumpMonitorImpl();
		new ComponentTest(sut) //
				.addReference("cm", new DummyConfigurationAdmin()) //
				.addReference("setModbus", new DummyModbusBridge("modbus0")) //
				.activate(MyConfig.create() //
						.setId("heatPumpMonitor0") //
						.setModbusId("modbus0") //
						.build()) //
				.next(new TestCase(), CYCLES) //
				.next(new TestCase() //
						.output(HeatPumpMonitor.ChannelId.LOGO_K_VALUE, null) //
						.output(HeatPumpMonitor.ChannelId.HEAT_OUTPUT, null) //
						.output(HeatPumpMonitor.ChannelId.HEAT_PUMP_ACTIVE, null) //
						.onAfterProcessImage(() -> assertEquals(
								"K:-|COP:-|Flow setpoint:-|Storage:-/-|?|Heat:- W", sut.debugLog()))) //
				.deactivate();
	}
}
