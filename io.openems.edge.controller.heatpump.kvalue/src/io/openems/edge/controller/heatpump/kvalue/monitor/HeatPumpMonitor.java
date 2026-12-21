package io.openems.edge.controller.heatpump.kvalue.monitor;

import io.openems.common.channel.Level;
import io.openems.common.channel.PersistencePriority;
import io.openems.common.channel.Unit;
import io.openems.common.types.OpenemsType;
import io.openems.edge.common.channel.Doc;
import io.openems.edge.common.component.OpenemsComponent;

/**
 * Measured state of the heating system: what the heating control (a Siemens
 * LOGO!) decides and what heat pump and gas boiler deliver. Read only; used to
 * compare reality with what OpenEMS calculates.
 */
public interface HeatPumpMonitor extends OpenemsComponent {

	public enum ChannelId implements io.openems.edge.common.channel.ChannelId {
		LOGO_K_VALUE(Doc.of(OpenemsType.INTEGER) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("K-value calculated by the heating control")),
		LOGO_COP(Doc.of(OpenemsType.DOUBLE) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("COP calculated by the heating control from its outside temperature sensor")),
		OUTSIDE_TEMPERATURE(Doc.of(OpenemsType.DOUBLE) //
				.unit(Unit.DEGREE_CELSIUS) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Outside temperature sensor of the heating control")),
		FLOW_TEMPERATURE_SETPOINT(Doc.of(OpenemsType.DOUBLE) //
				.unit(Unit.DEGREE_CELSIUS) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Setpoint of the flow temperature")),
		FLOW_TEMPERATURE(Doc.of(OpenemsType.DOUBLE) //
				.unit(Unit.DEGREE_CELSIUS) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Flow temperature")),
		RETURN_TEMPERATURE(Doc.of(OpenemsType.DOUBLE) //
				.unit(Unit.DEGREE_CELSIUS) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Return temperature")),
		STORAGE_TEMPERATURE_TOP(Doc.of(OpenemsType.DOUBLE) //
				.unit(Unit.DEGREE_CELSIUS) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Temperature at the top of the buffer storage")),
		STORAGE_TEMPERATURE_BOTTOM(Doc.of(OpenemsType.DOUBLE) //
				.unit(Unit.DEGREE_CELSIUS) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Temperature at the bottom of the buffer storage")),
		HEAT_PUMP_REQUEST_LEVEL(Doc.of(OpenemsType.INTEGER) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Analog request to the heat pump, raw value of the heating control")),
		GAS_REQUEST_LEVEL(Doc.of(OpenemsType.INTEGER) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Analog request to the gas boiler, raw value of the heating control")),
		HEAT_PUMP_REQUESTED(Doc.of(OpenemsType.BOOLEAN) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("The heating control requests heat from the heat pump")),
		GAS_REQUESTED(Doc.of(OpenemsType.BOOLEAN) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("The heating control requests heat from the gas boiler")),
		SG_FORCE(Doc.of(OpenemsType.BOOLEAN) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("SG-Ready force-on is active")),
		HEAT_PUMP_ACTIVE(Doc.of(OpenemsType.BOOLEAN) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("The heat pump is running")),
		GAS_ACTIVE(Doc.of(OpenemsType.BOOLEAN) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("The gas boiler is running")),
		PV_SURPLUS_CONTROL_ACTIVE(Doc.of(OpenemsType.BOOLEAN) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("The PV surplus control of the heating control is active")),
		HEAT_PUMP_OVER_TEMPERATURE(Doc.of(OpenemsType.BOOLEAN) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("The requested temperature is above the range of the heat pump")),
		PREFER_GAS(Doc.of(OpenemsType.BOOLEAN) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("The heating control prefers the gas boiler")),
		HEATING_DEMAND(Doc.of(OpenemsType.BOOLEAN) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("The heating control has a heating demand")),
		HEAT_OUTPUT(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.WATT) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Heat output as reported by the heat pump")),
		ELECTRIC_POWER(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.WATT) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Electric power consumption as reported by the heat pump")),
		GAS_BURNER_MODULATION(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.PERCENT) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Modulation of the burner of the gas boiler")),
		GAS_BOILER_TEMPERATURE(Doc.of(OpenemsType.DOUBLE) //
				.unit(Unit.DEGREE_CELSIUS) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Boiler temperature of the gas boiler")),
		GAS_RETURN_TEMPERATURE(Doc.of(OpenemsType.DOUBLE) //
				.unit(Unit.DEGREE_CELSIUS) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Return temperature of the gas boiler")),
		/**
		 * Burner modulation x the configured heat output at full modulation.
		 */
		GAS_HEAT_OUTPUT(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.WATT) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Heat output of the gas boiler, from its burner modulation")),
		/**
		 * Heat pump and gas boiler together: what the house takes, whoever heats.
		 */
		TOTAL_HEAT_OUTPUT(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.WATT) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Heat output of heat pump and gas boiler together")),
		DATA_AGE(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.SECONDS) //
				.text("Age of the values of the heating control at the relaying Modbus server")),
		DATA_OUTDATED(Doc.of(Level.INFO) //
				.text("The values of the heating control are older than the configured maximum age"));

		private final Doc doc;

		private ChannelId(Doc doc) {
			this.doc = doc;
		}

		@Override
		public Doc doc() {
			return this.doc;
		}
	}
}
