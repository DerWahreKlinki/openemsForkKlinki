package io.openems.edge.controller.heatpump.kvalue;

import io.openems.common.channel.AccessMode;
import io.openems.common.channel.Level;
import io.openems.common.channel.PersistencePriority;
import io.openems.common.channel.Unit;
import io.openems.common.types.OpenemsType;
import io.openems.edge.common.channel.BooleanReadChannel;
import io.openems.edge.common.channel.Doc;
import io.openems.edge.common.channel.DoubleReadChannel;
import io.openems.edge.common.channel.IntegerReadChannel;
import io.openems.edge.common.channel.StateChannel;
import io.openems.edge.common.channel.value.Value;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.common.modbusslave.ModbusSlaveNatureTable;
import io.openems.edge.common.modbusslave.ModbusType;

/**
 * Calculates the K-value that decides between heat pump and gas boiler.
 * Calculates and publishes only; switches nothing.
 */
public interface ControllerHeatPumpKValue extends OpenemsComponent {

	public enum ChannelId implements io.openems.edge.common.channel.ChannelId {
		/**
		 * K-value: 100 x gas price x COP / electricity price, plus the battery bonus.
		 * From 100 on the heat pump is the cheaper heat source.
		 */
		K_VALUE(Doc.of(OpenemsType.INTEGER) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("K-value: 100 x gas price x COP / electricity price; from 100 on the heat pump is cheaper")),
		HEAT_PUMP_FAVOURED(Doc.of(OpenemsType.BOOLEAN) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("K-value is 100 or above: the heat pump is the cheaper heat source")),
		COP(Doc.of(OpenemsType.DOUBLE) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("COP of the heat pump at the current outside temperature, from the configured line")),
		/**
		 * Outside temperature used for the calculation: weather service plus the
		 * configured correction.
		 */
		OUTSIDE_TEMPERATURE(Doc.of(OpenemsType.DOUBLE) //
				.unit(Unit.DEGREE_CELSIUS) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Outside temperature used for the calculation, including the configured correction")),
		ELECTRICITY_PRICE(Doc.of(OpenemsType.DOUBLE) //
				.unit(Unit.MONEY_PER_MEGAWATT_HOUR) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Electricity price used for the calculation")),
		BREAK_EVEN_PRICE(Doc.of(OpenemsType.DOUBLE) //
				.unit(Unit.MONEY_PER_MEGAWATT_HOUR) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Electricity price up to which the heat pump heats cheaper than the gas boiler")),
		NO_OUTSIDE_TEMPERATURE(Doc.of(Level.INFO) //
				.text("No outside temperature available; the K-value cannot be calculated")),
		NO_ELECTRICITY_PRICE(Doc.of(Level.INFO) //
				.text("No electricity price available; the K-value cannot be calculated"));

		private final Doc doc;

		private ChannelId(Doc doc) {
			this.doc = doc;
		}

		@Override
		public Doc doc() {
			return this.doc;
		}
	}

	/**
	 * Used for Modbus/TCP Api Controller. Provides a Modbus table for the Channels
	 * of this Component.
	 *
	 * <p>
	 * All values are single 16 bit registers, so that a PLC can read them without
	 * converting floats: COP x 100, temperature x 10, prices in Currency/MWh (=
	 * 0.1 ct/kWh). A value that is not available reads as 32767 (65535 for the
	 * flag).
	 *
	 * @param accessMode filters the Modbus-Records that should be shown
	 * @return the {@link ModbusSlaveNatureTable}
	 */
	public static ModbusSlaveNatureTable getModbusSlaveNatureTable(AccessMode accessMode) {
		return ModbusSlaveNatureTable.of(ControllerHeatPumpKValue.class, accessMode, 100) //
				.channel(0, ChannelId.K_VALUE, ModbusType.INT16) //
				.channel(1, ChannelId.HEAT_PUMP_FAVOURED, ModbusType.UINT16) //
				.channel(2, ChannelId.COP, ModbusType.INT16, v -> Math.round(v.doubleValue() * 100)) //
				.channel(3, ChannelId.OUTSIDE_TEMPERATURE, ModbusType.INT16, v -> Math.round(v.doubleValue() * 10)) //
				.channel(4, ChannelId.ELECTRICITY_PRICE, ModbusType.INT16) //
				.channel(5, ChannelId.BREAK_EVEN_PRICE, ModbusType.INT16) //
				.build();
	}

	/**
	 * Gets the Channel for {@link ChannelId#K_VALUE}.
	 *
	 * @return the Channel
	 */
	public default IntegerReadChannel getKValueChannel() {
		return this.channel(ChannelId.K_VALUE);
	}

	/**
	 * Gets the K-value. See {@link ChannelId#K_VALUE}.
	 *
	 * @return the Channel {@link Value}
	 */
	public default Value<Integer> getKValue() {
		return this.getKValueChannel().value();
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#K_VALUE} Channel.
	 *
	 * @param value the next value
	 */
	public default void _setKValue(Integer value) {
		this.getKValueChannel().setNextValue(value);
	}

	/**
	 * Gets the Channel for {@link ChannelId#HEAT_PUMP_FAVOURED}.
	 *
	 * @return the Channel
	 */
	public default BooleanReadChannel getHeatPumpFavouredChannel() {
		return this.channel(ChannelId.HEAT_PUMP_FAVOURED);
	}

	/**
	 * Internal method to set the 'nextValue' on
	 * {@link ChannelId#HEAT_PUMP_FAVOURED} Channel.
	 *
	 * @param value the next value
	 */
	public default void _setHeatPumpFavoured(Boolean value) {
		this.getHeatPumpFavouredChannel().setNextValue(value);
	}

	/**
	 * Gets the Channel for {@link ChannelId#COP}.
	 *
	 * @return the Channel
	 */
	public default DoubleReadChannel getCopChannel() {
		return this.channel(ChannelId.COP);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#COP} Channel.
	 *
	 * @param value the next value
	 */
	public default void _setCop(Double value) {
		this.getCopChannel().setNextValue(value);
	}

	/**
	 * Gets the Channel for {@link ChannelId#OUTSIDE_TEMPERATURE}.
	 *
	 * @return the Channel
	 */
	public default DoubleReadChannel getOutsideTemperatureChannel() {
		return this.channel(ChannelId.OUTSIDE_TEMPERATURE);
	}

	/**
	 * Internal method to set the 'nextValue' on
	 * {@link ChannelId#OUTSIDE_TEMPERATURE} Channel.
	 *
	 * @param value the next value
	 */
	public default void _setOutsideTemperature(Double value) {
		this.getOutsideTemperatureChannel().setNextValue(value);
	}

	/**
	 * Gets the Channel for {@link ChannelId#ELECTRICITY_PRICE}.
	 *
	 * @return the Channel
	 */
	public default DoubleReadChannel getElectricityPriceChannel() {
		return this.channel(ChannelId.ELECTRICITY_PRICE);
	}

	/**
	 * Internal method to set the 'nextValue' on
	 * {@link ChannelId#ELECTRICITY_PRICE} Channel.
	 *
	 * @param value the next value
	 */
	public default void _setElectricityPrice(Double value) {
		this.getElectricityPriceChannel().setNextValue(value);
	}

	/**
	 * Gets the Channel for {@link ChannelId#BREAK_EVEN_PRICE}.
	 *
	 * @return the Channel
	 */
	public default DoubleReadChannel getBreakEvenPriceChannel() {
		return this.channel(ChannelId.BREAK_EVEN_PRICE);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#BREAK_EVEN_PRICE}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setBreakEvenPrice(Double value) {
		this.getBreakEvenPriceChannel().setNextValue(value);
	}

	/**
	 * Gets the Channel for {@link ChannelId#NO_OUTSIDE_TEMPERATURE}.
	 *
	 * @return the Channel
	 */
	public default StateChannel getNoOutsideTemperatureChannel() {
		return this.channel(ChannelId.NO_OUTSIDE_TEMPERATURE);
	}

	/**
	 * Internal method to set the 'nextValue' on
	 * {@link ChannelId#NO_OUTSIDE_TEMPERATURE} Channel.
	 *
	 * @param value the next value
	 */
	public default void _setNoOutsideTemperature(boolean value) {
		this.getNoOutsideTemperatureChannel().setNextValue(value);
	}

	/**
	 * Gets the Channel for {@link ChannelId#NO_ELECTRICITY_PRICE}.
	 *
	 * @return the Channel
	 */
	public default StateChannel getNoElectricityPriceChannel() {
		return this.channel(ChannelId.NO_ELECTRICITY_PRICE);
	}

	/**
	 * Internal method to set the 'nextValue' on
	 * {@link ChannelId#NO_ELECTRICITY_PRICE} Channel.
	 *
	 * @param value the next value
	 */
	public default void _setNoElectricityPrice(boolean value) {
		this.getNoElectricityPriceChannel().setNextValue(value);
	}
}
