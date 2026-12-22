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
 * Calculates the K-value that decides between heat pump and gas boiler, and
 * forecasts what the heat pump will take. Calculates and publishes only;
 * switches nothing.
 */
public interface ControllerHeatPumpKValue extends OpenemsComponent {

	public enum ChannelId implements io.openems.edge.common.channel.ChannelId {
		/**
		 * K-value: 100 x gas price x COP / grid price, plus the bonus of the batteries.
		 * From 100 on the heat pump is the heat source to use.
		 */
		K_VALUE(Doc.of(OpenemsType.INTEGER) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("K-value: 100 x gas price x COP / grid price, plus the bonus of the batteries; from 100 on the heat pump is to use")),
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
		/**
		 * For comparison: price of the electricity of the heat pump by where it comes
		 * from. PV electricity the rest of the house leaves over at the feed-in tariff,
		 * electricity from a battery at the price of that battery, the rest at the
		 * grid price.
		 */
		ELECTRICITY_PRICE(Doc.of(OpenemsType.DOUBLE) //
				.unit(Unit.MONEY_PER_MEGAWATT_HOUR) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Price of the electricity of the heat pump, valued by where it comes from")),
		SURPLUS_SHARE(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.PERCENT) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Share of PV electricity the rest of the house leaves over in the electricity of the heat pump")),
		STORAGE_SHARE(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.PERCENT) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Share of the batteries in the electricity of the heat pump")),
		GRID_SHARE(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.PERCENT) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Share of the grid in the electricity of the heat pump")),
		BREAK_EVEN_PRICE(Doc.of(OpenemsType.DOUBLE) //
				.unit(Unit.MONEY_PER_MEGAWATT_HOUR) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Electricity price up to which the heat pump heats cheaper than the gas boiler")),
		/**
		 * K-value if all electricity came from the grid: the K-value without the bonus
		 * of the batteries.
		 */
		GRID_K_VALUE(Doc.of(OpenemsType.INTEGER) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("K-value at the price of grid electricity, without the bonus of the batteries")),
		/**
		 * Usable SoC of the batteries: the SoC within the window that the
		 * charge/discharge limiter leaves to normal operation. Without a limiter the
		 * SoC itself.
		 */
		USABLE_SOC(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.PERCENT) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Usable SoC of the batteries, within the window of the charge/discharge limiter")),
		STORAGE_BONUS(Doc.of(OpenemsType.INTEGER) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("What the batteries add to the K-value: usable SoC x configured factor")),
		/**
		 * For comparison: the K-value at the price of the electricity by where it comes
		 * from, see {@link #ELECTRICITY_PRICE}.
		 */
		SOURCE_K_VALUE(Doc.of(OpenemsType.INTEGER) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("For comparison: K-value at the price of the electricity valued by where it comes from")),
		/**
		 * Heat demand of the house right now, whoever heats: the heat demand line at
		 * the outside temperature x daily profile x factor.
		 */
		HEAT_DEMAND(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.WATT) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Expected heat demand of the house, heat pump and gas boiler together")),
		HEAT_DEMAND_FACTOR(Doc.of(OpenemsType.DOUBLE) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Heat the house took during the last days over the heat the heat demand line expects")),
		PREDICTED_POWER(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.WATT) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Expected electric power of the heat pump in this quarter-hour; 0 while the K-value is below 100")),
		CONSUMED_ENERGY_TODAY(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.WATT_HOURS) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Electric energy the heat pump took today, from its meter")),
		PREDICTED_ENERGY_SO_FAR(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.WATT_HOURS) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Electric energy the forecast expected for today up to now")),
		PREDICTED_ENERGY_TODAY(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.WATT_HOURS) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Electric energy the forecast expects for the whole day")),
		PREDICTED_ENERGY_TOMORROW(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.WATT_HOURS) //
				.persistencePriority(PersistencePriority.HIGH) //
				.text("Electric energy the forecast expects for tomorrow; available once the prices of tomorrow are known")),
		/**
		 * The next time during which the K-value is expected to be 100 or above, as
		 * epoch seconds. The start lies in the past if that time has begun already.
		 */
		FAVOURED_FROM(Doc.of(OpenemsType.LONG) //
				.text("Start of the next time with an expected K-value of 100 or above [epoch seconds]")),
		FAVOURED_UNTIL(Doc.of(OpenemsType.LONG) //
				.text("End of the next time with an expected K-value of 100 or above [epoch seconds]")),
		NO_SOC_PLAN(Doc.of(Level.INFO) //
				.text("The energy optimizer delivers no planned SoC; the forecast keeps the current SoC for all quarter-hours")),
		NO_SOC_WINDOW(Doc.of(Level.INFO) //
				.text("The configured limiter delivers no SoC window; the whole SoC of the batteries counts as usable")),
		STORAGE_DISCHARGE_BLOCKED(Doc.of(Level.INFO) //
				.text("The batteries may not discharge right now; the battery bonus is 0")),
		NO_FORECAST(Doc.of(Level.INFO) //
				.text("No weather forecast or no prices; there is no forecast for the heat pump")),
		NO_OUTSIDE_TEMPERATURE(Doc.of(Level.INFO) //
				.text("No outside temperature available; the K-value cannot be calculated")),
		NO_ELECTRICITY_PRICE(Doc.of(Level.INFO) //
				.text("No electricity price available; the K-value cannot be calculated")),
		NO_STORAGE_PRICE(Doc.of(Level.INFO) //
				.text("A battery has no price; its electricity counts at the grid price"));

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

	/**
	 * Gets the Channel for {@link ChannelId#SURPLUS_SHARE}.
	 *
	 * @return the Channel
	 */
	public default IntegerReadChannel getSurplusShareChannel() {
		return this.channel(ChannelId.SURPLUS_SHARE);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#SURPLUS_SHARE}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setSurplusShare(Integer value) {
		this.getSurplusShareChannel().setNextValue(value);
	}

	/**
	 * Gets the Channel for {@link ChannelId#STORAGE_SHARE}.
	 *
	 * @return the Channel
	 */
	public default IntegerReadChannel getStorageShareChannel() {
		return this.channel(ChannelId.STORAGE_SHARE);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#STORAGE_SHARE}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setStorageShare(Integer value) {
		this.getStorageShareChannel().setNextValue(value);
	}

	/**
	 * Gets the Channel for {@link ChannelId#GRID_SHARE}.
	 *
	 * @return the Channel
	 */
	public default IntegerReadChannel getGridShareChannel() {
		return this.channel(ChannelId.GRID_SHARE);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#GRID_SHARE}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setGridShare(Integer value) {
		this.getGridShareChannel().setNextValue(value);
	}

	/**
	 * Gets the Channel for {@link ChannelId#NO_STORAGE_PRICE}.
	 *
	 * @return the Channel
	 */
	public default StateChannel getNoStoragePriceChannel() {
		return this.channel(ChannelId.NO_STORAGE_PRICE);
	}

	/**
	 * Internal method to set the 'nextValue' on
	 * {@link ChannelId#NO_STORAGE_PRICE} Channel.
	 *
	 * @param value the next value
	 */
	public default void _setNoStoragePrice(boolean value) {
		this.getNoStoragePriceChannel().setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#GRID_K_VALUE}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setGridKValue(Integer value) {
		this.channel(ChannelId.GRID_K_VALUE).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#USABLE_SOC}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setUsableSoc(Integer value) {
		this.channel(ChannelId.USABLE_SOC).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#STORAGE_BONUS}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setStorageBonus(Integer value) {
		this.channel(ChannelId.STORAGE_BONUS).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#SOURCE_K_VALUE}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setSourceKValue(Integer value) {
		this.channel(ChannelId.SOURCE_K_VALUE).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#NO_SOC_PLAN}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setNoSocPlan(boolean value) {
		this.channel(ChannelId.NO_SOC_PLAN).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#NO_SOC_WINDOW}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setNoSocWindow(boolean value) {
		this.channel(ChannelId.NO_SOC_WINDOW).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on
	 * {@link ChannelId#STORAGE_DISCHARGE_BLOCKED} Channel.
	 *
	 * @param value the next value
	 */
	public default void _setStorageDischargeBlocked(boolean value) {
		this.channel(ChannelId.STORAGE_DISCHARGE_BLOCKED).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#HEAT_DEMAND}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setHeatDemand(Integer value) {
		this.channel(ChannelId.HEAT_DEMAND).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#HEAT_DEMAND_FACTOR}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setHeatDemandFactor(Double value) {
		this.channel(ChannelId.HEAT_DEMAND_FACTOR).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#PREDICTED_POWER}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setPredictedPower(Integer value) {
		this.channel(ChannelId.PREDICTED_POWER).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#CONSUMED_ENERGY_TODAY}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setConsumedEnergyToday(Integer value) {
		this.channel(ChannelId.CONSUMED_ENERGY_TODAY).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#PREDICTED_ENERGY_SO_FAR}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setPredictedEnergySoFar(Integer value) {
		this.channel(ChannelId.PREDICTED_ENERGY_SO_FAR).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#PREDICTED_ENERGY_TODAY}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setPredictedEnergyToday(Integer value) {
		this.channel(ChannelId.PREDICTED_ENERGY_TODAY).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#PREDICTED_ENERGY_TOMORROW}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setPredictedEnergyTomorrow(Integer value) {
		this.channel(ChannelId.PREDICTED_ENERGY_TOMORROW).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#FAVOURED_FROM}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setFavouredFrom(Long value) {
		this.channel(ChannelId.FAVOURED_FROM).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#FAVOURED_UNTIL}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setFavouredUntil(Long value) {
		this.channel(ChannelId.FAVOURED_UNTIL).setNextValue(value);
	}

	/**
	 * Internal method to set the 'nextValue' on {@link ChannelId#NO_FORECAST}
	 * Channel.
	 *
	 * @param value the next value
	 */
	public default void _setNoForecast(boolean value) {
		this.channel(ChannelId.NO_FORECAST).setNextValue(value);
	}
}
