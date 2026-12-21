package io.openems.edge.controller.heatpump.kvalue;

import org.osgi.service.metatype.annotations.AttributeDefinition;
import org.osgi.service.metatype.annotations.ObjectClassDefinition;

@ObjectClassDefinition(//
		name = "Controller Heat Pump K-Value", //
		description = "Calculates the K-value that decides between heat pump and gas boiler from electricity price, outside temperature and gas price. Calculates and publishes only; switches nothing.")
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
	double cop1() default 1.2;

	@AttributeDefinition(name = "COP point 2: outside temperature [°C]", description = "Outside temperature of the second point of the COP line.")
	double copTemperature2() default 10.0;

	@AttributeDefinition(name = "COP point 2: COP", description = "COP of the heat pump at the second outside temperature.")
	double cop2() default 3.58;

	@AttributeDefinition(name = "Temperature correction [K]", description = "Added to the outside temperature of the weather service, e.g. to match a local sensor.")
	double temperatureOffset() default 0.0;

	@AttributeDefinition(name = "Battery bonus [K-points per % SoC]", description = "Added to the K-value per percent of battery state of charge. 0 switches the bonus off.")
	double socBonusFactor() default 0.025;

	@AttributeDefinition(name = "Heat pump meter-ID", description = "ID of the meter that measures the heat pump. Optional; its power is shown in the UI widget.", required = false)
	String meter_id() default "";

	@AttributeDefinition(name = "Heat pump monitor-ID", description = "ID of a \"Heat Pump Monitor\". Optional; its measured values are shown in the UI widget next to the calculated ones.", required = false)
	String monitor_id() default "";

	String webconsole_configurationFactory_nameHint() default "Controller Heat Pump K-Value [{id}]";

}
