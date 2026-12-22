package io.openems.edge.controller.heatpump.kvalue;

import static org.osgi.service.component.annotations.ReferenceCardinality.OPTIONAL;
import static org.osgi.service.component.annotations.ReferencePolicy.DYNAMIC;
import static org.osgi.service.component.annotations.ReferencePolicyOption.GREEDY;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.function.Consumer;
import java.util.function.Function;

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
import io.openems.common.jsonrpc.type.ScheduleUpdate;
import io.openems.common.timedata.Resolution;
import io.openems.common.types.ChannelAddress;
import io.openems.common.types.OpenemsType;
import io.openems.edge.common.channel.Channel;
import io.openems.edge.common.component.AbstractOpenemsComponent;
import io.openems.edge.common.component.ComponentManager;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.common.modbusslave.ModbusSlave;
import io.openems.edge.common.modbusslave.ModbusSlaveTable;
import io.openems.edge.common.sum.Sum;
import io.openems.edge.common.type.TypeUtils;
import io.openems.edge.controller.api.Controller;
import io.openems.edge.controller.heatpump.kvalue.ElectricityPriceCalculator.Input;
import io.openems.edge.controller.heatpump.kvalue.ElectricityPriceCalculator.Result;
import io.openems.edge.controller.heatpump.kvalue.ElectricityPriceCalculator.Storage;
import io.openems.edge.controller.heatpump.kvalue.KValueCalculator.Params;
import io.openems.edge.energy.api.EnergySchedulable;
import io.openems.edge.energy.api.handler.EnergyScheduleHandler;
import io.openems.edge.energy.api.handler.RescheduleMode;
import io.openems.edge.ess.api.HybridEss;
import io.openems.edge.ess.api.ManagedSymmetricEss;
import io.openems.edge.ess.api.MetaEss;
import io.openems.edge.ess.api.SymmetricEss;
import io.openems.edge.timedata.api.Timedata;
import io.openems.edge.timeofusetariff.api.TariffManager;
import io.openems.edge.weather.api.QuarterlyWeatherSnapshot;
import io.openems.edge.weather.api.Weather;

@Designate(ocd = Config.class, factory = true)
@Component(//
		name = "Controller.HeatPump.KValue", //
		immediate = true, //
		configurationPolicy = ConfigurationPolicy.REQUIRE //
)
public class ControllerHeatPumpKValueImpl extends AbstractOpenemsComponent
		implements ControllerHeatPumpKValue, Controller, OpenemsComponent, ModbusSlave, EnergySchedulable {

	/** 1 ct/kWh = 10 Currency/MWh. */
	private static final double CENT_PER_KWH_TO_CURRENCY_PER_MWH = 10;

	/*
	 * The battery price components, the meter and the monitor are read by channel
	 * name and not by their Java interface, so that this bundle also runs where
	 * they do not exist.
	 */
	private static final String PRICE_CHANNEL = "Price";
	private static final String STORED_ENERGY_CHANNEL = "StoredEnergy";
	private static final String ESS_ID_PROPERTY = "ess.id";
	private static final String ACTIVE_POWER_CHANNEL = "ActivePower";
	private static final String TOTAL_HEAT_OUTPUT_CHANNEL = "TotalHeatOutput";
	private static final String MIN_ENERGY_CHANNEL = "MinEnergy";
	private static final String MAX_ENERGY_CHANNEL = "MaxEnergy";
	private static final String NET_SOC_CHANNEL = "NetSoc";
	private static final String DISCHARGE_POWER_ALLOWED_CHANNEL = "DischargePowerAllowed";

	/** How long the ESS of a battery price component is remembered. */
	private static final Duration ESS_ID_MAX_AGE = Duration.ofMinutes(5);

	/** The forecast reaches to the end of tomorrow at most. */
	private static final int FORECAST_QUARTERS = 200;
	private static final Duration FORECAST_INTERVAL = Duration.ofMinutes(1);
	/** A longer gap between two cycles does not count for the energy of the day. */
	private static final Duration MAX_CYCLE = Duration.ofMinutes(5);
	private static final Duration HISTORY_RETRY = Duration.ofMinutes(5);
	private static final Duration TODAY_RESOLUTION = Duration.ofMinutes(15);
	private static final double MILLIS_PER_HOUR = 3_600_000;

	/**
	 * What the history says.
	 *
	 * @param day         the day of the query
	 * @param failed      the query failed
	 * @param factor      measured heat over the heat demand line; null if unknown
	 * @param restored    the energies of today before the start were read
	 * @param consumedWh  energy of the meter today before the start [Wh]
	 * @param predictedWh energy the forecast expected today before the start [Wh]
	 */
	private record History(LocalDate day, boolean failed, Double factor, boolean restored, double consumedWh,
			double predictedWh) {
	}

	private final Logger log = LoggerFactory.getLogger(ControllerHeatPumpKValueImpl.class);
	// The Timedata queries run off the cycle thread
	private final Executor executor;

	@Reference
	private ComponentManager componentManager;

	@Reference
	private Sum sum;

	// Without a weather service the component stays up and reports the missing
	// temperature.
	@Reference(policy = DYNAMIC, policyOption = GREEDY, cardinality = OPTIONAL)
	private volatile Weather weather;

	// The prices of the coming quarter-hours; the same source as the grid buy price
	// of the Sum.
	@Reference(policy = DYNAMIC, policyOption = GREEDY, cardinality = OPTIONAL)
	private volatile TariffManager tariffManager;

	@Reference(policy = DYNAMIC, policyOption = GREEDY, cardinality = OPTIONAL)
	private volatile Timedata timedata;

	// The schedule of the energy optimizer holds the SoC it plans for every
	// quarter-hour. (Named in full: this bundle has an EnergyScheduler of its own.)
	@Reference(policy = DYNAMIC, policyOption = GREEDY, cardinality = OPTIONAL)
	private volatile io.openems.edge.energy.api.EnergyScheduler energyScheduler;

	private final Consumer<ScheduleUpdate> onSchedule = this::onScheduleUpdate;
	// touched by the cycle and on deactivation
	private volatile io.openems.edge.energy.api.EnergyScheduler subscribedTo = null;
	// The planned SoC [%] by start of the quarter-hour; set by the energy
	// optimizer, from its threads
	private volatile Map<Instant, Integer> plannedSoc = Map.of();
	private volatile boolean planChanged = false;
	private volatile boolean active = false;

	private Config config;
	private Params params;
	private HeatDemandCalculator.Params heatParams;
	// read by the energy optimizer, from another thread
	private volatile boolean reportToOptimizer = false;
	// a new configuration arrives from another thread
	private volatile boolean configChanged = false;

	/** ESS-ID by ID of the battery price component; empty if it names none. */
	private final Map<String, String> essIds = new HashMap<>();
	// set to null by a new configuration, from another thread
	private volatile Instant essIdsReadAt = null;

	// read by the energy optimizer, from another thread
	private volatile HeatPumpForecast forecast = HeatPumpForecast.EMPTY;
	private Instant forecastAt = null;
	private EnergyScheduleHandler energyScheduleHandler = null;

	// The energies of today: counted from the first cycle on, the part before
	// that comes from the history
	private LocalDate day = null;
	private Instant countingSince = null;
	private Instant lastCycle = null;
	private double consumedWh = 0;
	private double predictedWh = 0;
	private boolean restoreDone = false;

	// The factor between measured heat and heat demand line is read once a day
	private Double factor = null;
	private LocalDate factorDay = null;
	private boolean historyRunning = false;
	private Instant historyRetryAt = null;
	private volatile History historyResult = null;

	public ControllerHeatPumpKValueImpl() {
		this(ForkJoinPool.commonPool());
	}

	protected ControllerHeatPumpKValueImpl(Executor executor) {
		super(//
				OpenemsComponent.ChannelId.values(), //
				Controller.ChannelId.values(), //
				ControllerHeatPumpKValue.ChannelId.values() //
		);
		this.executor = executor;
	}

	@Activate
	private void activate(ComponentContext context, Config config) {
		super.activate(context, config.id(), config.alias(), config.enabled());
		this.applyConfig(config);
		this.energyScheduleHandler = EnergyScheduler.buildEnergyScheduleHandler(this, this::energySchedulerConfig);
		this.active = true;
	}

	@Modified
	private void modified(ComponentContext context, Config config) {
		super.modified(context, config.id(), config.alias(), config.enabled());
		final var reported = this.reportToOptimizer;
		this.applyConfig(config);
		final var handler = this.energyScheduleHandler;
		if (reported != this.reportToOptimizer && handler != null) {
			// the optimizer takes the heat pump in or out at once, not only with the next
			// quarter
			handler.triggerReschedule("ControllerHeatPumpKValueImpl::modified()",
					RescheduleMode.DO_NOT_UPDATE_CURRENT_PERIOD);
		}
	}

	private void applyConfig(Config config) {
		this.config = config;
		this.params = new Params(config.gasPrice(), config.copTemperature1(), config.cop1(), config.copTemperature2(),
				config.cop2());
		this.heatParams = new HeatDemandCalculator.Params(config.heatTemperature1(), config.heatDemand1(),
				config.heatTemperature2(), config.heatDemand2(), config.nightStartHour(), config.nightEndHour(),
				config.nightShare());
		this.reportToOptimizer = config.reportToOptimizer();
		this.essIdsReadAt = null;
		this.configChanged = true;
	}

	@Override
	@Deactivate
	protected void deactivate() {
		this.active = false;
		final var scheduler = this.subscribedTo;
		this.subscribedTo = null;
		if (scheduler != null) {
			scheduler.unsubscribeSchedule(this.onSchedule);
		}
		super.deactivate();
	}

	@Override
	public void run() throws OpenemsNamedException {
		final var clock = this.componentManager.getClock();
		final var now = Instant.now(clock);
		final var zone = clock.getZone();
		if (this.configChanged) {
			// forecast and factor depend on the settings
			this.configChanged = false;
			this.forecastAt = null;
			this.factorDay = null;
			this.historyRetryAt = null;
		}
		this.updateSubscription();
		if (this.planChanged) {
			// the forecast depends on the planned SoC
			this.planChanged = false;
			this.forecastAt = null;
		}

		final var temperature = this.getOutsideTemperature();
		final var gridPrice = this.sum.getGridBuyPrice().get();
		final var meterPower = toInteger(this.readChannel(this.config.meter_id(), ACTIVE_POWER_CHANNEL));

		final var cop = temperature == null //
				? null //
				: KValueCalculator.cop(this.params, temperature);
		final var breakEvenPrice = cop == null //
				? null //
				: KValueCalculator.breakEvenPrice(this.params, cop);
		final var electricity = gridPrice == null //
				? null //
				: this.getElectricityPrice(gridPrice, meterPower);
		// for comparison: the K-value at the price of the electricity by its source
		final var sourceKValue = cop == null || electricity == null //
				? null //
				: KValueCalculator.kValue(this.params, cop, electricity.price());
		final var gridKValue = cop == null || gridPrice == null //
				? null //
				: KValueCalculator.kValue(this.params, cop, gridPrice);
		// a charged battery may feed the heat pump as well
		final var window = this.getSocWindow();
		final var usableSoc = this.getUsableSoc(window);
		// batteries that may not discharge right now (calibration, minimum reached)
		// do not feed the heat pump: then only the grid price counts
		final var mayDischarge = this.mayDischarge();
		final var bonus = mayDischarge //
				? StorageBonus.points(usableSoc, this.config.storageReserve(), this.config.storageFactor()) //
				: 0;
		final var kValue = gridKValue == null //
				? null //
				: Integer.valueOf(StorageBonus.apply(gridKValue, bonus));

		this._setNoOutsideTemperature(temperature == null);
		this._setNoElectricityPrice(gridPrice == null);
		if (electricity == null) {
			this._setNoStoragePrice(false);
		}
		this._setOutsideTemperature(temperature);
		this._setElectricityPrice(electricity == null ? null : electricity.price());
		this._setSurplusShare(electricity == null ? null : electricity.surplusShare());
		this._setStorageShare(electricity == null ? null : electricity.storageShare());
		this._setGridShare(electricity == null ? null : electricity.gridShare());
		this._setCop(cop);
		this._setBreakEvenPrice(breakEvenPrice);
		this._setKValue(kValue);
		this._setHeatPumpFavoured(kValue == null ? null : kValue >= KValueCalculator.THRESHOLD);
		this._setGridKValue(gridKValue);
		this._setUsableSoc(toInteger(usableSoc));
		this._setStorageBonus(usableSoc == null ? null : bonus);
		this._setSourceKValue(sourceKValue);

		this.countEnergyOfToday(now, zone, meterPower);
		this.startHistory(now, zone);
		this.applyHistory(now);
		// the running quarter-hour starts without the batteries as long as they may not
		// discharge
		this.updateForecast(now, zone, window, mayDischarge || usableSoc == null ? usableSoc : Double.valueOf(0));
		this.publishForecast(now, zone, temperature);
		// without a planned SoC for the next quarter-hour the current SoC stays in force
		this._setNoSocPlan(usableSoc != null && this.config.storageFactor() > 0
				&& this.plannedSoc.get(HeatPumpForecast.quarterOf(now).plus(HeatPumpForecast.QUARTER)) == null);
	}

	/*
	 * Batteries: the usable SoC now, and the SoC the energy optimizer plans
	 */

	/**
	 * Gets the part of the batteries that normal operation may use: the SoC window
	 * of the configured limiter.
	 *
	 * @return the window; the whole battery without limiter
	 */
	private StorageBonus.Window getSocWindow() {
		final var limiterId = trim(this.config.limiter_id());
		if (limiterId.isEmpty()) {
			this._setNoSocWindow(false);
			return StorageBonus.Window.FULL;
		}
		final var minEnergy = toInteger(this.readChannel(limiterId, MIN_ENERGY_CHANNEL));
		final var maxEnergy = toInteger(this.readChannel(limiterId, MAX_ENERGY_CHANNEL));
		final var capacity = this.sum.getEssCapacity().get();
		this._setNoSocWindow(minEnergy == null || maxEnergy == null || capacity == null);
		return StorageBonus.Window.of(capacity, minEnergy, maxEnergy);
	}

	/**
	 * Gets the usable SoC of the batteries right now.
	 *
	 * @param window the part of the batteries that normal operation may use
	 * @return the usable SoC [%], 0..100; null if unknown
	 */
	private Double getUsableSoc(StorageBonus.Window window) {
		final var limiterId = trim(this.config.limiter_id());
		if (!limiterId.isEmpty()) {
			// the limiter adds up its batteries one by one, so take its own figure
			final var netSoc = this.readChannel(limiterId, NET_SOC_CHANNEL);
			if (netSoc != null) {
				return Math.max(0, Math.min(100, netSoc));
			}
		}
		return window.usable(this.sum.getEssSoc().get());
	}

	/**
	 * Gets whether the batteries may discharge right now. With a limiter its
	 * allowed discharge power counts (a single limiter and a cluster limiter both
	 * provide it), without one the sum of the allowed discharge power of all
	 * batteries.
	 *
	 * @return false if discharging is blocked; true if allowed or unknown
	 */
	private boolean mayDischarge() {
		final var limiterId = trim(this.config.limiter_id());
		final var allowed = limiterId.isEmpty() //
				? this.getAllowedDischargePowerOfAllBatteries() //
				: this.readChannel(limiterId, DISCHARGE_POWER_ALLOWED_CHANNEL);
		this._setStorageDischargeBlocked(allowed != null && allowed <= 0);
		return allowed == null || allowed > 0;
	}

	/**
	 * Gets the sum of the allowed discharge power of all batteries; a cluster does
	 * not count twice.
	 *
	 * @return the sum [W]; null if no battery reports it
	 */
	private Double getAllowedDischargePowerOfAllBatteries() {
		Double sum = null;
		for (var ess : this.componentManager.getEnabledComponentsOfType(ManagedSymmetricEss.class)) {
			if (ess instanceof MetaEss) {
				continue;
			}
			final var allowed = ess.getAllowedDischargePower().get();
			if (allowed != null) {
				sum = (sum == null ? 0 : sum) + allowed;
			}
		}
		return sum;
	}

	/**
	 * Follows the schedule of the energy optimizer as long as the batteries add to
	 * the K-value.
	 */
	private void updateSubscription() {
		final var scheduler = this.config.storageFactor() > 0 ? this.energyScheduler : null;
		final var previous = this.subscribedTo;
		if (scheduler == previous) {
			return;
		}
		this.subscribedTo = scheduler;
		this.plannedSoc = Map.of();
		this.planChanged = true;
		// subscribing makes the optimizer build its schedule, which reads the history:
		// not within the cycle
		this.executor.execute(() -> {
			try {
				if (previous != null) {
					previous.unsubscribeSchedule(this.onSchedule);
				}
				if (scheduler != null) {
					scheduler.subscribeSchedule(this.onSchedule);
					if (!this.active) {
						// deactivated in the meantime
						scheduler.unsubscribeSchedule(this.onSchedule);
					}
				}
			} catch (RuntimeException e) {
				this.logWarn(this.log, "Following the schedule of the energy optimizer failed: " + e.getMessage());
			}
		});
	}

	/**
	 * Takes the planned SoC of the coming quarter-hours from a schedule of the
	 * energy optimizer. Called from its threads.
	 *
	 * @param update the {@link ScheduleUpdate}
	 */
	private void onScheduleUpdate(ScheduleUpdate update) {
		final Map<Instant, Integer> soc = new HashMap<>();
		if (update != null && update.periods() != null) {
			for (var period : update.periods()) {
				if (period.type() != ScheduleUpdate.PeriodType.PREDICTION || period.sumData() == null) {
					continue;
				}
				final var value = period.sumData().essSoc();
				if (value != null) {
					soc.put(period.timestamp(), value);
				}
			}
		}
		if (soc.isEmpty()) {
			// nothing planned (yet): an earlier plan stays in force until its time is over
			return;
		}
		this.plannedSoc = Map.copyOf(soc);
		this.planChanged = true;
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

	/**
	 * Values the electricity of the heat pump by where it comes from.
	 *
	 * @param gridPrice  the grid buy price [Currency/MWh]
	 * @param meterPower the power of the heat pump [W]; null if not measured
	 * @return the price and the shares of its sources
	 */
	private Result getElectricityPrice(double gridPrice, Integer meterPower) {
		final List<Storage> storages = new ArrayList<>();
		var priceMissing = false;
		for (var id : this.config.energyPrice_ids()) {
			if (id == null || id.isBlank()) {
				continue;
			}
			final var storage = this.readStorage(id.trim());
			priceMissing |= storage.price() == null;
			storages.add(storage);
		}
		this._setNoStoragePrice(priceMissing);

		return ElectricityPriceCalculator.calculate(new Input(//
				gridPrice, //
				this.config.feedInTariff() * CENT_PER_KWH_TO_CURRENCY_PER_MWH, //
				this.config.heatPumpPower(), //
				meterPower, //
				this.sum.getProductionActivePower().get(), //
				this.sum.getConsumptionActivePower().get(), //
				this.sum.getGridActivePower().get(), //
				storages));
	}

	private Storage readStorage(String priceId) {
		return new Storage(//
				this.getBatteryPower(this.getEssId(priceId)), //
				this.readChannel(priceId, PRICE_CHANNEL), //
				toInteger(this.readChannel(priceId, STORED_ENERGY_CHANNEL)));
	}

	/**
	 * Gets the ID of the ESS that a battery price component values. Reading the
	 * configuration of another component is slow, so the answer is kept for a
	 * while.
	 *
	 * @param priceId the ID of the battery price component
	 * @return the ESS-ID; empty if the component does not exist or names no ESS
	 */
	private String getEssId(String priceId) {
		final var now = Instant.now(this.componentManager.getClock());
		final var readAt = this.essIdsReadAt;
		if (readAt == null || Duration.between(readAt, now).abs().compareTo(ESS_ID_MAX_AGE) > 0) {
			this.essIds.clear();
			this.essIdsReadAt = now;
		}
		return this.essIds.computeIfAbsent(priceId, id -> {
			final var essId = this.componentManager.getComponentProperties(id).get(ESS_ID_PROPERTY);
			return essId instanceof String s ? s.trim() : "";
		});
	}

	/**
	 * Gets the battery power of an ESS: the DC battery power of a hybrid ESS (its
	 * AC power contains the DC-coupled PV), otherwise the AC power.
	 *
	 * @param essId the ESS-ID
	 * @return the power [W], positive = discharging; null if unknown
	 */
	private Integer getBatteryPower(String essId) {
		if (essId.isEmpty()) {
			return null;
		}
		try {
			final OpenemsComponent ess = this.componentManager.getComponent(essId);
			if (ess instanceof HybridEss hybrid) {
				return hybrid.getDcDischargePower().get();
			}
			if (ess instanceof SymmetricEss symmetric) {
				return symmetric.getActivePower().get();
			}
			return null;
		} catch (OpenemsNamedException e) {
			return null;
		}
	}

	/*
	 * Forecast: what the heat pump is expected to take
	 */

	private void updateForecast(Instant now, ZoneId zone, StorageBonus.Window window, Double usableSoc) {
		if (this.forecastAt != null
				&& Duration.between(this.forecastAt, now).abs().compareTo(FORECAST_INTERVAL) < 0) {
			return;
		}
		this.forecastAt = now;
		this.forecast = this.calculateForecast(now, zone, window, usableSoc);
	}

	private HeatPumpForecast calculateForecast(Instant now, ZoneId zone, StorageBonus.Window window,
			Double usableSoc) {
		final var weather = this.weather;
		final var tariffManager = this.tariffManager;
		if (weather == null || tariffManager == null) {
			return HeatPumpForecast.EMPTY;
		}
		final List<QuarterlyWeatherSnapshot> snapshots;
		try {
			snapshots = weather.getQuarterlyWeatherForecast(FORECAST_QUARTERS);
		} catch (OpenemsException e) {
			this.logDebug(this.log, "No weather forecast: " + e.getMessage());
			return HeatPumpForecast.EMPTY;
		}
		if (snapshots == null || snapshots.isEmpty()) {
			return HeatPumpForecast.EMPTY;
		}
		final Map<Instant, Double> temperatures = new HashMap<>();
		for (var snapshot : snapshots) {
			temperatures.put(snapshot.datetime().toInstant(), snapshot.temperature() + this.config.temperatureOffset());
		}
		final var prices = tariffManager.getGridBuyDayAheadPrices();
		// the running quarter-hour starts from the measured SoC, the coming ones from
		// the SoC the energy optimizer plans
		final var plan = this.plannedSoc;
		final var runningQuarter = HeatPumpForecast.quarterOf(now);
		final Function<Instant, Double> soc = time -> usableSoc != null && time.equals(runningQuarter) //
				? usableSoc //
				: window.usable(plan.get(time));
		return HeatPumpForecast.calculate(this.params, this.heatParams, this.factor == null ? 1 : this.factor, zone,
				now, FORECAST_QUARTERS, temperatures::get, prices::getAt, soc, this.config.storageReserve(),
				this.config.storageFactor());
	}

	private void publishForecast(Instant now, ZoneId zone, Double temperature) {
		final var forecast = this.forecast;
		final var quarter = forecast.getAt(now);
		final var zonedNow = ZonedDateTime.ofInstant(now, zone);
		final var endOfToday = zonedNow.toLocalDate().plusDays(1).atStartOfDay(zone);
		final var endOfTomorrow = endOfToday.plusDays(1);
		final var window = forecast.favouredWindow(now);
		final var hasMeter = this.config.meter_id() != null && !this.config.meter_id().isBlank();

		this._setNoForecast(quarter == null);
		this._setHeatDemand(temperature == null //
				? null //
				: toInteger(HeatDemandCalculator.demand(this.heatParams, temperature, zonedNow.getHour(),
						this.factor == null ? 1 : this.factor)));
		this._setHeatDemandFactor(this.factor);
		this._setPredictedPower(quarter == null ? null : quarter.power());
		this._setConsumedEnergyToday(hasMeter ? toInteger(this.consumedWh) : null);
		// without any forecast today there is nothing that was expected
		this._setPredictedEnergySoFar(quarter == null && this.predictedWh == 0 ? null : toInteger(this.predictedWh));
		this._setPredictedEnergyToday(forecast.covers(now, endOfToday.toInstant()) //
				? toInteger(this.predictedWh + forecast.energyBetween(now, endOfToday.toInstant())) //
				: null);
		this._setPredictedEnergyTomorrow(forecast.covers(endOfToday.toInstant(), endOfTomorrow.toInstant()) //
				? toInteger(forecast.energyBetween(endOfToday.toInstant(), endOfTomorrow.toInstant())) //
				: null);
		this._setFavouredFrom(window == null ? null : window.from().getEpochSecond());
		this._setFavouredUntil(window == null ? null : window.until().getEpochSecond());
	}

	/**
	 * Counts the energy of today: what the meter of the heat pump measures and
	 * what the forecast expects for the same time.
	 *
	 * @param now        the current time
	 * @param zone       the time zone
	 * @param meterPower the power of the heat pump [W]; null if not measured
	 */
	private void countEnergyOfToday(Instant now, ZoneId zone, Integer meterPower) {
		final var today = LocalDate.ofInstant(now, zone);
		if (!today.equals(this.day)) {
			if (this.day != null) {
				// a new day starts at zero; nothing of it lies before the start
				this.restoreDone = true;
			}
			this.day = today;
			this.consumedWh = 0;
			this.predictedWh = 0;
		}
		if (this.countingSince == null) {
			this.countingSince = now;
		}
		final var lastCycle = this.lastCycle;
		this.lastCycle = now;
		if (lastCycle == null) {
			return;
		}
		final var gap = Duration.between(lastCycle, now);
		if (gap.isNegative() || gap.compareTo(MAX_CYCLE) > 0) {
			return;
		}
		final var hours = gap.toMillis() / MILLIS_PER_HOUR;
		if (meterPower != null && meterPower > 0) {
			this.consumedWh += meterPower * hours;
		}
		final var quarter = this.forecast.getAt(now);
		if (quarter != null) {
			this.predictedWh += quarter.power() * hours;
		}
	}

	/*
	 * Timedata: the factor between measured heat and heat demand line once a day,
	 * and the energies of today before the start
	 */

	private void startHistory(Instant now, ZoneId zone) {
		final var timedata = this.timedata;
		if (timedata == null || this.historyRunning) {
			return;
		}
		final var today = LocalDate.ofInstant(now, zone);
		if (today.equals(this.factorDay) && this.restoreDone) {
			return;
		}
		if (this.historyRetryAt != null && now.isBefore(this.historyRetryAt)) {
			return;
		}
		this.historyRunning = true;
		final var zonedNow = ZonedDateTime.ofInstant(now, zone);
		final var restoreUntil = this.restoreDone || this.countingSince == null //
				? null //
				: ZonedDateTime.ofInstant(this.countingSince, zone);
		final var heatParams = this.heatParams;
		final var days = this.config.correctionDays();
		final var monitorId = trim(this.config.monitor_id());
		final var meterId = trim(this.config.meter_id());
		CompletableFuture.runAsync(() -> {
			try {
				this.historyResult = this.readHistory(timedata, zonedNow, heatParams, days, monitorId, meterId,
						restoreUntil);
			} catch (Exception e) {
				this.logWarn(this.log, "Reading the history failed: " + e.getMessage());
				this.historyResult = new History(today, true, null, false, 0, 0);
			}
		}, this.executor);
	}

	private void applyHistory(Instant now) {
		final var result = this.historyResult;
		if (result == null) {
			return;
		}
		this.historyResult = null;
		this.historyRunning = false;
		if (result.failed()) {
			this.historyRetryAt = now.plus(HISTORY_RETRY);
			return;
		}
		this.historyRetryAt = null;
		this.factorDay = result.day();
		if (!Objects.equals(this.factor, result.factor())) {
			this.factor = result.factor();
			this.forecastAt = null;
		}
		if (result.restored() && !this.restoreDone) {
			this.restoreDone = true;
			this.consumedWh += result.consumedWh();
			this.predictedWh += result.predictedWh();
		}
	}

	private History readHistory(Timedata timedata, ZonedDateTime now, HeatDemandCalculator.Params heatParams, int days,
			String monitorId, String meterId, ZonedDateTime restoreUntil) throws OpenemsNamedException {
		Double factor = null;
		if (days > 0 && !monitorId.isEmpty()) {
			final var to = now.truncatedTo(ChronoUnit.HOURS);
			final var heat = new ChannelAddress(monitorId, TOTAL_HEAT_OUTPUT_CHANNEL);
			final var temperature = new ChannelAddress(this.id(),
					ControllerHeatPumpKValue.ChannelId.OUTSIDE_TEMPERATURE.id());
			final var data = timedata.queryHistoricData(null, to.minusDays(days), to, Set.of(heat, temperature),
					new Resolution(1, ChronoUnit.HOURS));
			if (data != null) {
				factor = HeatDemandHistory.factor(heatParams, now.getZone(), data, heat, temperature);
			}
		}

		var consumedWh = 0.;
		var predictedWh = 0.;
		if (restoreUntil != null) {
			final var from = restoreUntil.truncatedTo(ChronoUnit.DAYS);
			final var predictedPower = new ChannelAddress(this.id(),
					ControllerHeatPumpKValue.ChannelId.PREDICTED_POWER.id());
			final var meterPower = meterId.isEmpty() ? null : new ChannelAddress(meterId, ACTIVE_POWER_CHANNEL);
			final Set<ChannelAddress> channels = new HashSet<>();
			channels.add(predictedPower);
			if (meterPower != null) {
				channels.add(meterPower);
			}
			final var data = from.isBefore(restoreUntil) //
					? timedata.queryHistoricData(null, from, restoreUntil, channels,
							new Resolution(TODAY_RESOLUTION.toMinutes(), ChronoUnit.MINUTES)) //
					: null;
			if (data != null) {
				predictedWh = HeatDemandHistory.energy(data, predictedPower, TODAY_RESOLUTION, restoreUntil);
				consumedWh = meterPower == null //
						? 0 //
						: HeatDemandHistory.energy(data, meterPower, TODAY_RESOLUTION, restoreUntil);
			}
		}
		return new History(now.toLocalDate(), false, factor, restoreUntil != null, consumedWh, predictedWh);
	}

	/*
	 * Energy optimizer
	 */

	@Override
	public boolean isEnergySchedulingEnabled() {
		return this.reportToOptimizer;
	}

	@Override
	public EnergyScheduleHandler getEnergyScheduleHandler() {
		return this.energyScheduleHandler;
	}

	/**
	 * The forecast for the energy optimizer: the expected energy of the heat pump
	 * per quarter-hour.
	 *
	 * @return the config; null without forecast
	 */
	protected EnergyScheduler.Config energySchedulerConfig() {
		final var forecast = this.forecast;
		return forecast.isEmpty() //
				? null //
				: new EnergyScheduler.Config(forecast.getStart().getEpochSecond(), forecast.energyPerQuarter());
	}

	/**
	 * Reads a channel of another component by its name.
	 *
	 * @param componentId the Component-ID; may be empty
	 * @param channelId   the Channel-ID
	 * @return the value; null if it is not available
	 */
	private Double readChannel(String componentId, String channelId) {
		if (componentId == null || componentId.isBlank()) {
			return null;
		}
		try {
			final Channel<?> channel = this.componentManager
					.getChannel(new ChannelAddress(componentId.trim(), channelId));
			final var value = channel.value().get();
			return value == null ? null : TypeUtils.getAsType(OpenemsType.DOUBLE, value);
		} catch (OpenemsNamedException | IllegalArgumentException e) {
			return null;
		}
	}

	private static Integer toInteger(Double value) {
		return value == null ? null : (int) Math.round(value);
	}

	private static String trim(String value) {
		return value == null ? "" : value.trim();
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
		this.channel(ControllerHeatPumpKValue.ChannelId.GRID_K_VALUE).value().asOptional() //
				.ifPresent(v -> sb.append("|Grid K:").append(v));
		this.channel(ControllerHeatPumpKValue.ChannelId.STORAGE_BONUS).value().asOptional() //
				.ifPresent(v -> sb.append("|Storage +").append(v));
		this.getCopChannel().value().asOptional() //
				.ifPresent(v -> sb.append(String.format(Locale.ROOT, "|COP:%.2f", v)));
		this.getOutsideTemperatureChannel().value().asOptional() //
				.ifPresent(v -> sb.append(String.format(Locale.ROOT, "|%.1f C", v)));
		this.getBreakEvenPriceChannel().value().asOptional() //
				.ifPresent(v -> sb.append(String.format(Locale.ROOT, "|Grid up to %.1f ct", v / 10)));
		this.channel(ControllerHeatPumpKValue.ChannelId.PREDICTED_POWER).value().asOptional() //
				.ifPresent(v -> sb.append("|Expected ").append(v).append(" W"));
		return sb.toString();
	}

	@Override
	public ModbusSlaveTable getModbusSlaveTable(AccessMode accessMode) {
		return new ModbusSlaveTable(//
				OpenemsComponent.getModbusSlaveNatureTable(accessMode), //
				ControllerHeatPumpKValue.getModbusSlaveNatureTable(accessMode));
	}
}
