package io.openems.edge.controller.heatpump.kvalue;

import org.osgi.service.metatype.annotations.AttributeDefinition;
import org.osgi.service.metatype.annotations.ObjectClassDefinition;

@ObjectClassDefinition(//
		name = "Controller Heat Pump K-Value", //
		description = "Calculates the K-value that decides between heat pump and gas boiler from the grid price, outside temperature, gas price and the charge of the batteries, and forecasts what the heat pump will take. Calculates and publishes only; switches nothing.")
@interface Config {

	@AttributeDefinition(name = "Component-ID", description = "Unique ID of this Component")
	String id() default "ctrlHeatPumpKValue0";

	@AttributeDefinition(name = "Alias", description = "Human-readable name of this Component; defaults to Component-ID")
	String alias() default "";

	@AttributeDefinition(name = "Is enabled?", description = "Is this Component enabled?")
	boolean enabled() default true;

	@AttributeDefinition(name = "Debug Mode", description = "Activates the debug mode")
	boolean debugMode() default false;

	@AttributeDefinition(name = "Gas price [ct/kWh]", description = "Cost of one kWh of heat from the gas boiler.")
	double gasPrice() default 13.0;

	@AttributeDefinition(name = "COP point 1: outside temperature [°C]", description = "Outside temperature of the first point of the COP line.")
	double copTemperature1() default -7.0;

	@AttributeDefinition(name = "COP point 1: COP", description = "COP of the heat pump at the first outside temperature.")
	double cop1() default 2.15;

	@AttributeDefinition(name = "COP point 2: outside temperature [°C]", description = "Outside temperature of the second point of the COP line.")
	double copTemperature2() default 10.0;

	@AttributeDefinition(name = "COP point 2: COP", description = "COP of the heat pump at the second outside temperature.")
	double cop2() default 3.6;

	@AttributeDefinition(name = "Temperature correction [K]", description = "Added to the outside temperature of the weather service, e.g. to match a local sensor.")
	double temperatureOffset() default 0.0;

	@AttributeDefinition(name = "Battery bonus [K-value points per % SoC]", description = "A charged battery may feed the heat pump: the K-value at the grid price rises by this many points per percent of usable SoC above the reserve. 0.5: a full battery without reserve adds 50 points. 0: no bonus.")
	double storageFactor() default 0.5;

	@AttributeDefinition(name = "Battery reserve [% SoC]", description = "This much SoC stays for the house: only the SoC above it adds to the K-value, at and below it the K-value at the grid price decides alone. 40 with a bonus of 0.5: a battery at 60 % adds 10 points. 0: no reserve.")
	double storageReserve() default 0.0;

	@AttributeDefinition(name = "Limiter-ID", description = "ID of the \"Controller Ess Charge/Discharge Limiter Cluster\" whose SoC window is the usable part of the batteries: 0 % at its lower end, 100 % at its upper end. Optional; without it the whole SoC counts.", required = false)
	String limiter_id() default "";

	@AttributeDefinition(name = "Battery price-IDs", description = "For the comparison value \"K-value by source\": IDs of the \"Ess Energy Price\" components that value the electricity of the batteries. Optional; without them all electricity that PV does not deliver counts at the grid price.")
	String[] energyPrice_ids() default {};

	@AttributeDefinition(name = "Feed-in tariff [ct/kWh]", description = "For the comparison value \"K-value by source\": value of PV electricity the rest of the house leaves over, whether it would be fed into the grid or stored. Use the tariff of the \"Ess Energy Price\" components.")
	double feedInTariff() default 7.0;

	@AttributeDefinition(name = "Heat pump power [W]", description = "For the comparison value \"K-value by source\": typical electric power of the heat pump. While it is off, the calculation asks what this power would cost right now.")
	int heatPumpPower() default 2000;

	@AttributeDefinition(name = "Heat pump meter-ID", description = "ID of the meter that measures the heat pump. Optional; its power is shown in the UI widget, and with it the calculation knows whether the heat pump runs and how much it draws.", required = false)
	String meter_id() default "";

	@AttributeDefinition(name = "Heat pump monitor-ID", description = "ID of a \"Heat Pump Monitor\". Optional; its measured values are shown in the UI widget next to the calculated ones, and its measured heat corrects the heat demand line.", required = false)
	String monitor_id() default "";

	@AttributeDefinition(name = "Heat demand point 1: outside temperature [°C]", description = "Outside temperature (mean of a day) of the first point of the heat demand line.")
	double heatTemperature1() default 0.0;

	@AttributeDefinition(name = "Heat demand point 1: heat [kWh/day]", description = "Heat the house takes in a day at the first outside temperature, heat pump and gas boiler together.")
	double heatDemand1() default 135.0;

	@AttributeDefinition(name = "Heat demand point 2: outside temperature [°C]", description = "Outside temperature (mean of a day) of the second point of the heat demand line.")
	double heatTemperature2() default 12.0;

	@AttributeDefinition(name = "Heat demand point 2: heat [kWh/day]", description = "Heat the house takes in a day at the second outside temperature, heat pump and gas boiler together.")
	double heatDemand2() default 58.0;

	@AttributeDefinition(name = "Night: from [h]", description = "First hour of the night setback of the heating control (0..23).")
	int nightStartHour() default 22;

	@AttributeDefinition(name = "Night: until [h]", description = "First hour after the night setback (0..23). Same as the start: no night setback.")
	int nightEndHour() default 5;

	@AttributeDefinition(name = "Night: share of the heat of a day [%]", description = "Share of the heat of a day that the house takes during the night hours.")
	int nightShare() default 10;

	@AttributeDefinition(name = "Follow the measured heat [days]", description = "The heat demand line is corrected by what the house really took during this many days, measured by the \"Heat Pump Monitor\". Needs Timedata. 0: the line is used as it is.")
	int correctionDays() default 7;

	@AttributeDefinition(name = "Report to the energy optimizer", description = "Reports the expected consumption of the heat pump to the energy optimizer, as consumption it cannot move. Switch on only if the meter of the heat pump has the type MANAGED_CONSUMPTION_METERED and this controller is listed in the scheduler before the Time-of-Use controller; otherwise the optimizer counts the heat pump twice.")
	boolean reportToOptimizer() default false;

	String webconsole_configurationFactory_nameHint() default "Controller Heat Pump K-Value [{id}]";

}
