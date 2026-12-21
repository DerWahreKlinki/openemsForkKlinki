package io.openems.edge.controller.heatpump.kvalue.monitor;

import java.util.Locale;

import org.osgi.service.cm.ConfigurationAdmin;
import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ConfigurationPolicy;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicy;
import org.osgi.service.component.annotations.ReferencePolicyOption;
import org.osgi.service.metatype.annotations.Designate;

import io.openems.common.exceptions.OpenemsException;
import io.openems.edge.bridge.modbus.api.AbstractOpenemsModbusComponent;
import io.openems.edge.bridge.modbus.api.BridgeModbus;
import io.openems.edge.bridge.modbus.api.ElementToChannelConverter;
import io.openems.edge.bridge.modbus.api.ModbusComponent;
import io.openems.edge.bridge.modbus.api.ModbusProtocol;
import io.openems.edge.bridge.modbus.api.element.SignedWordElement;
import io.openems.edge.bridge.modbus.api.element.UnsignedWordElement;
import io.openems.edge.bridge.modbus.api.task.FC3ReadRegistersTask;
import io.openems.edge.common.channel.Channel;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.common.taskmanager.Priority;

@Designate(ocd = Config.class, factory = true)
@Component(//
		name = "HeatPump.Monitor", //
		immediate = true, //
		configurationPolicy = ConfigurationPolicy.REQUIRE //
)
public class HeatPumpMonitorImpl extends AbstractOpenemsModbusComponent
		implements HeatPumpMonitor, ModbusComponent, OpenemsComponent {

	private static final ElementToChannelConverter CENTI_TO_UNIT = divideBy(100.0);
	private static final ElementToChannelConverter DECI_TO_UNIT = divideBy(10.0);
	private static final ElementToChannelConverter TO_BOOLEAN = new ElementToChannelConverter(
			value -> value instanceof Number n ? n.intValue() != 0 : null);

	@Reference
	private ConfigurationAdmin cm;

	private int startAddress = 400;
	private int maxAge = 300;
	private int gasBoilerPower = 22500;

	@Override
	@Reference(policy = ReferencePolicy.STATIC, policyOption = ReferencePolicyOption.GREEDY, cardinality = ReferenceCardinality.MANDATORY)
	protected void setModbus(BridgeModbus modbus) {
		super.setModbus(modbus);
	}

	public HeatPumpMonitorImpl() {
		super(//
				OpenemsComponent.ChannelId.values(), //
				ModbusComponent.ChannelId.values(), //
				HeatPumpMonitor.ChannelId.values() //
		);
		// The relaying server keeps delivering the last values if its source fails;
		// only their age shows that.
		Channel<Integer> dataAge = this.channel(HeatPumpMonitor.ChannelId.DATA_AGE);
		dataAge.onSetNextValue(age -> this.channel(HeatPumpMonitor.ChannelId.DATA_OUTDATED)
				.setNextValue(age.isDefined() ? age.get() > this.maxAge : null));

		// The gas boiler reports no heat output, only how far its burner is open.
		Channel<Integer> modulation = this.channel(HeatPumpMonitor.ChannelId.GAS_BURNER_MODULATION);
		modulation.onSetNextValue(percent -> {
			this.channel(HeatPumpMonitor.ChannelId.GAS_HEAT_OUTPUT).setNextValue(percent.isDefined() //
					? (int) Math.round(percent.get() / 100. * this.gasBoilerPower) //
					: null);
			this.updateTotalHeatOutput();
		});
		Channel<Integer> heatOutput = this.channel(HeatPumpMonitor.ChannelId.HEAT_OUTPUT);
		heatOutput.onSetNextValue(value -> this.updateTotalHeatOutput());
	}

	private void updateTotalHeatOutput() {
		Channel<Integer> heatPump = this.channel(HeatPumpMonitor.ChannelId.HEAT_OUTPUT);
		Channel<Integer> gas = this.channel(HeatPumpMonitor.ChannelId.GAS_HEAT_OUTPUT);
		final var heatPumpHeat = heatPump.getNextValue();
		final var gasHeat = gas.getNextValue();
		this.channel(HeatPumpMonitor.ChannelId.TOTAL_HEAT_OUTPUT)
				.setNextValue(heatPumpHeat.isDefined() && gasHeat.isDefined() //
						? heatPumpHeat.get() + gasHeat.get() //
						: null);
	}

	@Activate
	private void activate(ComponentContext context, Config config) throws OpenemsException {
		this.startAddress = config.startAddress();
		this.maxAge = config.maxAge();
		this.gasBoilerPower = config.gasBoilerPower();
		super.activate(context, config.id(), config.alias(), config.enabled(), config.modbusUnitId(), this.cm, "Modbus",
				config.modbus_id());
	}

	@Override
	@Deactivate
	protected void deactivate() {
		super.deactivate();
	}

	/*
	 * One block of 25 holding registers, see readme. The values change within
	 * minutes at most, so low priority is enough.
	 */
	@Override
	protected ModbusProtocol defineModbusProtocol() {
		final var a = this.startAddress;
		return new ModbusProtocol(this, //
				new FC3ReadRegistersTask(a, Priority.LOW, //
						m(HeatPumpMonitor.ChannelId.LOGO_K_VALUE, new UnsignedWordElement(a)), //
						m(HeatPumpMonitor.ChannelId.LOGO_COP, new UnsignedWordElement(a + 1), CENTI_TO_UNIT), //
						m(HeatPumpMonitor.ChannelId.OUTSIDE_TEMPERATURE, new SignedWordElement(a + 2), DECI_TO_UNIT), //
						m(HeatPumpMonitor.ChannelId.FLOW_TEMPERATURE_SETPOINT, new SignedWordElement(a + 3),
								DECI_TO_UNIT), //
						m(HeatPumpMonitor.ChannelId.FLOW_TEMPERATURE, new SignedWordElement(a + 4), DECI_TO_UNIT), //
						m(HeatPumpMonitor.ChannelId.RETURN_TEMPERATURE, new SignedWordElement(a + 5), DECI_TO_UNIT), //
						m(HeatPumpMonitor.ChannelId.STORAGE_TEMPERATURE_TOP, new SignedWordElement(a + 6),
								DECI_TO_UNIT), //
						m(HeatPumpMonitor.ChannelId.STORAGE_TEMPERATURE_BOTTOM, new SignedWordElement(a + 7),
								DECI_TO_UNIT), //
						m(HeatPumpMonitor.ChannelId.HEAT_PUMP_REQUEST_LEVEL, new UnsignedWordElement(a + 8)), //
						m(HeatPumpMonitor.ChannelId.GAS_REQUEST_LEVEL, new UnsignedWordElement(a + 9)), //
						m(HeatPumpMonitor.ChannelId.HEAT_PUMP_REQUESTED, new UnsignedWordElement(a + 10), TO_BOOLEAN), //
						m(HeatPumpMonitor.ChannelId.GAS_REQUESTED, new UnsignedWordElement(a + 11), TO_BOOLEAN), //
						m(HeatPumpMonitor.ChannelId.SG_FORCE, new UnsignedWordElement(a + 12), TO_BOOLEAN), //
						m(HeatPumpMonitor.ChannelId.HEAT_PUMP_ACTIVE, new UnsignedWordElement(a + 13), TO_BOOLEAN), //
						m(HeatPumpMonitor.ChannelId.GAS_ACTIVE, new UnsignedWordElement(a + 14), TO_BOOLEAN), //
						m(HeatPumpMonitor.ChannelId.PV_SURPLUS_CONTROL_ACTIVE, new UnsignedWordElement(a + 15),
								TO_BOOLEAN), //
						m(HeatPumpMonitor.ChannelId.HEAT_PUMP_OVER_TEMPERATURE, new UnsignedWordElement(a + 16),
								TO_BOOLEAN), //
						m(HeatPumpMonitor.ChannelId.PREFER_GAS, new UnsignedWordElement(a + 17), TO_BOOLEAN), //
						m(HeatPumpMonitor.ChannelId.HEATING_DEMAND, new UnsignedWordElement(a + 18), TO_BOOLEAN), //
						m(HeatPumpMonitor.ChannelId.HEAT_OUTPUT, new UnsignedWordElement(a + 19)), //
						m(HeatPumpMonitor.ChannelId.ELECTRIC_POWER, new UnsignedWordElement(a + 20)), //
						m(HeatPumpMonitor.ChannelId.DATA_AGE, new UnsignedWordElement(a + 21)), //
						m(HeatPumpMonitor.ChannelId.GAS_BURNER_MODULATION, new UnsignedWordElement(a + 22)), //
						m(HeatPumpMonitor.ChannelId.GAS_BOILER_TEMPERATURE, new SignedWordElement(a + 23),
								DECI_TO_UNIT), //
						m(HeatPumpMonitor.ChannelId.GAS_RETURN_TEMPERATURE, new SignedWordElement(a + 24),
								DECI_TO_UNIT)));
	}

	@Override
	public String debugLog() {
		return "K:" + this.text(HeatPumpMonitor.ChannelId.LOGO_K_VALUE, "%.0f") //
				+ "|COP:" + this.text(HeatPumpMonitor.ChannelId.LOGO_COP, "%.2f") //
				+ "|Flow setpoint:" + this.text(HeatPumpMonitor.ChannelId.FLOW_TEMPERATURE_SETPOINT, "%.1f") //
				+ "|Storage:" + this.text(HeatPumpMonitor.ChannelId.STORAGE_TEMPERATURE_TOP, "%.1f") //
				+ "/" + this.text(HeatPumpMonitor.ChannelId.STORAGE_TEMPERATURE_BOTTOM, "%.1f") //
				+ "|" + this.runningSource() //
				+ "|Heat:" + this.text(HeatPumpMonitor.ChannelId.HEAT_OUTPUT, "%.0f") + " W";
	}

	private String runningSource() {
		Channel<Boolean> heatPump = this.channel(HeatPumpMonitor.ChannelId.HEAT_PUMP_ACTIVE);
		Channel<Boolean> gas = this.channel(HeatPumpMonitor.ChannelId.GAS_ACTIVE);
		var heatPumpActive = heatPump.value().get();
		var gasActive = gas.value().get();
		if (heatPumpActive == null || gasActive == null) {
			return "?";
		}
		if (heatPumpActive && gasActive) {
			return "HeatPump+Gas";
		}
		if (heatPumpActive) {
			return "HeatPump";
		}
		return gasActive ? "Gas" : "Off";
	}

	private String text(HeatPumpMonitor.ChannelId channelId, String format) {
		Object value = this.channel(channelId).value().get();
		return value instanceof Number n ? String.format(Locale.ENGLISH, format, n.doubleValue()) : "-";
	}

	private static ElementToChannelConverter divideBy(double divisor) {
		return new ElementToChannelConverter(value -> value instanceof Number n ? n.doubleValue() / divisor : null);
	}
}
