package io.openems.edge.controller.heatpump.kvalue;

import static org.osgi.service.component.annotations.ReferenceCardinality.OPTIONAL;
import static org.osgi.service.component.annotations.ReferencePolicy.DYNAMIC;
import static org.osgi.service.component.annotations.ReferencePolicyOption.GREEDY;

import java.util.Locale;

import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ConfigurationPolicy;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Modified;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.metatype.annotations.Designate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.openems.common.channel.AccessMode;
import io.openems.common.exceptions.OpenemsError.OpenemsNamedException;
import io.openems.common.exceptions.OpenemsException;
import io.openems.edge.common.component.AbstractOpenemsComponent;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.common.modbusslave.ModbusSlave;
import io.openems.edge.common.modbusslave.ModbusSlaveTable;
import io.openems.edge.common.sum.Sum;
import io.openems.edge.controller.api.Controller;
import io.openems.edge.controller.heatpump.kvalue.KValueCalculator.Params;
import io.openems.edge.weather.api.Weather;

@Designate(ocd = Config.class, factory = true)
@Component(//
		name = "Controller.HeatPump.KValue", //
		immediate = true, //
		configurationPolicy = ConfigurationPolicy.REQUIRE //
)
public class ControllerHeatPumpKValueImpl extends AbstractOpenemsComponent
		implements ControllerHeatPumpKValue, Controller, OpenemsComponent, ModbusSlave {

	private final Logger log = LoggerFactory.getLogger(ControllerHeatPumpKValueImpl.class);

	@Reference
	private Sum sum;

	// Without a weather service the component stays up and reports the missing
	// temperature.
	@Reference(policy = DYNAMIC, policyOption = GREEDY, cardinality = OPTIONAL)
	private volatile Weather weather;

	private Config config;
	private Params params;

	public ControllerHeatPumpKValueImpl() {
		super(//
				OpenemsComponent.ChannelId.values(), //
				Controller.ChannelId.values(), //
				ControllerHeatPumpKValue.ChannelId.values() //
		);
	}

	@Activate
	private void activate(ComponentContext context, Config config) {
		super.activate(context, config.id(), config.alias(), config.enabled());
		this.applyConfig(config);
	}

	@Modified
	private void modified(ComponentContext context, Config config) {
		super.modified(context, config.id(), config.alias(), config.enabled());
		this.applyConfig(config);
	}

	private void applyConfig(Config config) {
		this.config = config;
		this.params = new Params(config.gasPrice(), config.copTemperature1(), config.cop1(), config.copTemperature2(),
				config.cop2(), config.socBonusFactor());
	}

	@Override
	@Deactivate
	protected void deactivate() {
		super.deactivate();
	}

	@Override
	public void run() throws OpenemsNamedException {
		final var temperature = this.getOutsideTemperature();
		final var price = this.sum.getGridBuyPrice().get();
		final var soc = this.sum.getEssSoc().get();

		final var cop = temperature == null //
				? null //
				: KValueCalculator.cop(this.params, temperature);
		final var breakEvenPrice = cop == null //
				? null //
				: KValueCalculator.breakEvenPrice(this.params, cop);
		final var kValue = cop == null || price == null //
				? null //
				: KValueCalculator.kValue(this.params, cop, price, soc);

		this._setNoOutsideTemperature(temperature == null);
		this._setNoElectricityPrice(price == null);
		this._setOutsideTemperature(temperature);
		this._setElectricityPrice(price);
		this._setCop(cop);
		this._setBreakEvenPrice(breakEvenPrice);
		this._setKValue(kValue);
		this._setHeatPumpFavoured(kValue == null ? null : kValue >= KValueCalculator.THRESHOLD);
	}

	/**
	 * Gets the outside temperature of the weather service, including the
	 * configured correction.
	 *
	 * @return the temperature [°C]; null if not available
	 */
	private Double getOutsideTemperature() {
		final var weather = this.weather;
		if (weather == null) {
			return null;
		}
		try {
			var current = weather.getCurrentWeather();
			if (current == null) {
				return null;
			}
			return current.temperature() + this.config.temperatureOffset();
		} catch (OpenemsException e) {
			this.logDebug(this.log, "No outside temperature: " + e.getMessage());
			return null;
		}
	}

	@Override
	protected void logDebug(Logger log, String message) {
		if (this.config.debugMode()) {
			this.logInfo(this.log, message);
		}
	}

	@Override
	public String debugLog() {
		var kValue = this.getKValue();
		if (!kValue.isDefined()) {
			return "K:-";
		}
		var sb = new StringBuilder("K:").append(kValue.get());
		this.getCopChannel().value().asOptional() //
				.ifPresent(v -> sb.append(String.format(Locale.ROOT, "|COP:%.2f", v)));
		this.getOutsideTemperatureChannel().value().asOptional() //
				.ifPresent(v -> sb.append(String.format(Locale.ROOT, "|%.1f C", v)));
		this.getBreakEvenPriceChannel().value().asOptional() //
				.ifPresent(v -> sb.append(String.format(Locale.ROOT, "|HeatPump up to %.1f ct", v / 10)));
		return sb.toString();
	}

	@Override
	public ModbusSlaveTable getModbusSlaveTable(AccessMode accessMode) {
		return new ModbusSlaveTable(//
				OpenemsComponent.getModbusSlaveNatureTable(accessMode), //
				ControllerHeatPumpKValue.getModbusSlaveNatureTable(accessMode));
	}
}
