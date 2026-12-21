package io.openems.edge.solaredge.hybrid.ess;

import static io.openems.edge.common.channel.ChannelUtils.setValue;

import java.util.Map;
import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ConfigurationPolicy;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicy;
import org.osgi.service.component.annotations.ReferencePolicyOption;
import org.osgi.service.event.Event;
import org.osgi.service.event.EventHandler;
import org.osgi.service.event.propertytypes.EventTopics;
import io.openems.edge.common.event.EdgeEventConstants;
import org.osgi.service.metatype.annotations.Designate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.collect.ImmutableMap;
import io.openems.common.channel.AccessMode;
import io.openems.common.exceptions.OpenemsException;
import io.openems.common.exceptions.OpenemsError.OpenemsNamedException;
import io.openems.edge.bridge.modbus.api.BridgeModbus;
import io.openems.edge.bridge.modbus.api.ElementToChannelConverters;
import io.openems.edge.bridge.modbus.api.ModbusComponent;
import io.openems.edge.bridge.modbus.api.ModbusProtocol;
import io.openems.edge.bridge.modbus.api.element.DummyRegisterElement;
import io.openems.edge.bridge.modbus.api.element.FloatDoublewordElement;
import io.openems.edge.bridge.modbus.api.element.SignedWordElement;
import io.openems.edge.bridge.modbus.api.element.UnsignedDoublewordElement;
import io.openems.edge.bridge.modbus.api.element.UnsignedQuadruplewordElement;
import io.openems.edge.bridge.modbus.api.element.UnsignedWordElement;
import io.openems.edge.bridge.modbus.api.element.WordOrder;
import io.openems.edge.bridge.modbus.api.task.FC16WriteRegistersTask;
import io.openems.edge.bridge.modbus.api.task.FC3ReadRegistersTask;
import io.openems.edge.bridge.modbus.sunspec.DefaultSunSpecModel;
import io.openems.edge.bridge.modbus.sunspec.SunSpecModel;

import io.openems.edge.common.channel.EnumReadChannel;

import io.openems.edge.common.component.ComponentManager;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.common.modbusslave.ModbusSlave;
import io.openems.edge.common.modbusslave.ModbusSlaveTable;
import io.openems.edge.common.sum.GridMode;
import io.openems.edge.common.taskmanager.Priority;
import io.openems.edge.common.type.TypeUtils;
import io.openems.edge.ess.api.HybridEss;
import io.openems.edge.ess.api.ManagedSymmetricEss;
import io.openems.edge.ess.api.SymmetricEss;
import io.openems.edge.ess.power.api.Power;
import io.openems.edge.meter.api.ElectricityMeter;
import io.openems.edge.pvinverter.api.ManagedSymmetricPvInverter;
import io.openems.edge.bridge.modbus.sunspec.pvinverter.SunSpecPvInverter;
import io.openems.edge.solaredge.enums.ControlMode;
import io.openems.edge.solaredge.enums.PvMode;
import io.openems.edge.timedata.api.Timedata;
import io.openems.edge.timedata.api.TimedataProvider;
import io.openems.edge.timedata.api.utils.CalculateEnergyFromPower;
import io.openems.edge.solaredge.enums.AcChargePolicy;
import io.openems.edge.solaredge.enums.ChargeDischargeMode;
import io.openems.edge.solaredge.enums.SetPointMode;
import io.openems.edge.solaredge.charger.SolaredgeDcCharger;
import io.openems.edge.solaredge.common.AbstractSunSpecEss;
import io.openems.edge.solaredge.common.AverageCalculator;
import io.openems.edge.bridge.modbus.api.ModbusUtils;
import io.openems.edge.bridge.modbus.api.element.StringWordElement;
import io.openems.edge.bridge.modbus.api.task.Task;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;


@Designate(ocd = Config.class, factory = true)
@Component(//
		name = "SolarEdge.Hybrid.ESS", //
		immediate = true, //
		configurationPolicy = ConfigurationPolicy.REQUIRE) //

@EventTopics({ //
		EdgeEventConstants.TOPIC_CYCLE_AFTER_PROCESS_IMAGE, //
		EdgeEventConstants.TOPIC_CYCLE_BEFORE_CONTROLLERS //
})

public class SolarEdgeHybridEssImpl extends AbstractSunSpecEss implements SolarEdgeHybridEss, ManagedSymmetricEss,
		SymmetricEss, HybridEss, ModbusComponent, OpenemsComponent, EventHandler, ModbusSlave, TimedataProvider {

	private static boolean DEBUG_MODE = false;
	private static final int READ_FROM_MODBUS_BLOCK = 1;
	private static final int MAX_BATTERY_INFO_READ_ERRORS = 5;
	// private final List<SolaredgeDcCharger> chargers = new ArrayList<>();
	private SolaredgeDcCharger charger;

	private final Logger log = LoggerFactory.getLogger(SolarEdgeHybridEss.class);

	// Hardware-Limits
	// ToDo: make configurable
	protected static final int HW_MAX_APPARENT_POWER = 10000;
	
	// Threshold used for smoothing controller power targets.
	// This is intentionally not used for charge/discharge mode selection.
	protected static final int HW_TOLERANCE = 500; 
	
	private static final int EFFECTIVELY_FULL_SOC = 98;
	private static final int MIN_SURPLUS_POWER = 100;	
	
	// AC-side
	// private final CalculateEnergyFromPower calculateAcChargeEnergyCalculated =
	// new CalculateEnergyFromPower(this,
	// SolarEdgeHybridEss.ChannelId.ACTIVE_CHARGE_ENERGY_CALCULATED);

	private final CalculateEnergyFromPower calculateAcChargeEnergy = new CalculateEnergyFromPower(this,
			SymmetricEss.ChannelId.ACTIVE_CHARGE_ENERGY);

	// Active discharge Energy comes from SunSpec-Register
	// private final CalculateEnergyFromPower calculateAcDischargeEnergy = new
	// CalculateEnergyFromPower(this,
	// SymmetricEss.ChannelId.ACTIVE_DISCHARGE_ENERGY);

	// DC-side
	private final CalculateEnergyFromPower calculateDcChargeEnergy = new CalculateEnergyFromPower(this,
			HybridEss.ChannelId.DC_CHARGE_ENERGY);

	private final CalculateEnergyFromPower calculateDcDischargeEnergy = new CalculateEnergyFromPower(this,
			HybridEss.ChannelId.DC_DISCHARGE_ENERGY);

	// Calculate moving average over last x values - we use 5 here
	private AverageCalculator acPowerAverageCalculator = new AverageCalculator(5);
	private AverageCalculator activePowerWantedAverageCalculator = new AverageCalculator(5);
	private AverageCalculator pvProductionAverageCalculator = new AverageCalculator(5);
	private AverageCalculator feedToGridAverageCalculator = new AverageCalculator(5);

	private Config config;
	
	// Original battery power target received from the OpenEMS controller.
	// Negative values mean charging, positive values mean discharging.
	private int originalActivePowerWanted;
	
	/*
	 * Current effective battery limits calculated in setLimits().
	 *
	 * Positive values:
	 *   currentMaxChargePower     = max battery charge power in W
	 *   currentMaxDischargePower  = max battery discharge power in W
	 */
	private int currentMaxChargePower = 0;
	private int currentMaxDischargePower = 0;
	
	@Reference
	private Power power;

	private static final Map<SunSpecModel, Priority> ACTIVE_MODELS = ImmutableMap.<SunSpecModel, Priority>builder()
			.put(DefaultSunSpecModel.S_1, Priority.LOW) //
			.put(DefaultSunSpecModel.S_103, Priority.LOW) //
			//.put(DefaultSunSpecModel.S_160, Priority.LOW) //
			.put(DefaultSunSpecModel.S_203, Priority.LOW) //
			.put(DefaultSunSpecModel.S_802, Priority.LOW) //
			.build();
	@Reference
	protected ComponentManager componentManager;

	@Reference(policy = ReferencePolicy.STATIC, policyOption = ReferencePolicyOption.GREEDY, cardinality = ReferenceCardinality.MANDATORY)
	private volatile Timedata timedata = null;

	@Reference(//
	        policy = ReferencePolicy.STATIC, //
	        policyOption = ReferencePolicyOption.GREEDY, //
	        cardinality = ReferenceCardinality.OPTIONAL)
	private ElectricityMeter meter;

	public SolarEdgeHybridEssImpl() throws OpenemsException {
		super(//
				ACTIVE_MODELS, //
				OpenemsComponent.ChannelId.values(), //
				ModbusComponent.ChannelId.values(), //
				SymmetricEss.ChannelId.values(), //
				HybridEss.ChannelId.values(), //
				ManagedSymmetricEss.ChannelId.values(), //
				SunSpecPvInverter.ChannelId.values(), //
				SolarEdgeHybridEss.ChannelId.values());

		if (DEBUG_MODE == false) {
			this.addStaticModbusTasks(this.getModbusProtocol());
			this.readBatteryInfoOnce(this.getModbusProtocol());
		}

	}

	/**
	 * Reads the battery 1 info block (manufacturer, model, firmware, serial number;
	 * registers 0xE100-0xE13F) once over the existing bridge connection. The task
	 * is removed again after a successful read or after
	 * {@link #MAX_BATTERY_INFO_READ_ERRORS} failed reads in a row.
	 *
	 * @param protocol the {@link ModbusProtocol}
	 */
	private void readBatteryInfoOnce(ModbusProtocol protocol) {
		final var consecutiveReadErrors = new AtomicInteger(0);
		final var lastReadErrorState = new AtomicReference<Task.ExecuteState>(null);

		ModbusUtils.readElementsOnce(ModbusUtils.FunctionCode.FC3, protocol, (executeState, value) -> {
			if (value != null) {
				return false;
			}
			if (executeState instanceof Task.ExecuteState.Error) {
				// count each failed task execution once, not once per element
				if (lastReadErrorState.getAndSet(executeState) != executeState) {
					consecutiveReadErrors.incrementAndGet();
				}
				return consecutiveReadErrors.get() < MAX_BATTERY_INFO_READ_ERRORS;
			}
			return true;
		}, //
				new StringWordElement(0xE100, 16), //
				new StringWordElement(0xE110, 16), //
				new StringWordElement(0xE120, 16), //
				new StringWordElement(0xE130, 16)) //
				.thenAccept(result -> {
					var values = result.values();
					if (values.get(3) == null) {
						this.logWarn(this.log, "Battery 1 info (0xE100-0xE13F) could not be read");
						return;
					}
					setValue(this, SolarEdgeHybridEss.ChannelId.BATT_MANUFACTURER, values.get(0));
					setValue(this, SolarEdgeHybridEss.ChannelId.BATT_MODEL, values.get(1));
					setValue(this, SolarEdgeHybridEss.ChannelId.BATT_FIRMWARE_VERSION, values.get(2));
					setValue(this, SolarEdgeHybridEss.ChannelId.BATT_SERIAL_NUMBER, values.get(3));
					this.logInfo(this.log, "Battery 1: " + values.get(0) + " " + values.get(1) + ", firmware "
							+ values.get(2) + ", serial number " + values.get(3));
				});
	}

	@Activate
	private void activate(ComponentContext context, Config config) throws OpenemsException {
	    this.config = config;
	    super.activate(context, config.id(), config.alias(), config.enabled(), config.modbusUnitId(),
	            READ_FROM_MODBUS_BLOCK);


			this.installListener();
			setValue(this, SymmetricEss.ChannelId.GRID_MODE, GridMode.ON_GRID);
	}

	@Override
	@Deactivate
	protected void deactivate() {
		super.deactivate();
	}

	@Override
	public void handleEvent(Event event) {
		// super.handleEvent(event);

		switch (event.getTopic()) {
		case EdgeEventConstants.TOPIC_CYCLE_EXECUTE_WRITE:
			this._setMyActivePower();
			break;
		case EdgeEventConstants.TOPIC_CYCLE_BEFORE_CONTROLLERS:
			this._setMyActivePower();
			this.setLimits();
			break;
		case EdgeEventConstants.TOPIC_CYCLE_AFTER_PROCESS_IMAGE:

			this._setMyActivePower();
			this.calculateEnergy();

			break;
		}
	}

	@Override
	public Power getPower() {
		return this.power;
	}

	@Override
	public int getPowerPrecision() {
		//
		return 1;
	}

	@Override
	public boolean isManaged() {
		return true;

		// Just for Testing
		// return !this.config.readOnlyMode();
	}

	@Override
	public Timedata getTimedata() {
		return this.timedata;
	}


	// Update method to add a single charger
	@Override
	public void addCharger(SolaredgeDcCharger charger) {
		this.charger = charger;
	}

	// Update method to remove the single charger
	@Override
	public void removeCharger(SolaredgeDcCharger charger) {
		if (this.charger == charger) {
			this.charger = null;
		}
	}

	@Override
	public String getModbusBridgeId() {
		return this.config.modbus_id();
	}

	@Override
	@Reference(//
	        policy = ReferencePolicy.STATIC, //
	        policyOption = ReferencePolicyOption.GREEDY, //
	        cardinality = ReferenceCardinality.MANDATORY)
	protected void setModbus(BridgeModbus modbus) {
	    super.setModbus(modbus);
	}	
	
	@Override
	public void applyPower(int activePowerTarget, int reactivePowerWanted) throws OpenemsNamedException {

		if (this.config.readOnlyMode()) {
			// In read-only mode no remote control commands or PV limits should be applied.
			switchToAutomaticMode();
			return;
		}

		Integer surplusPower = this.getSurplusPower(); // is NULL if battery´s not fully charged yet

		this.logDebug(this.log, "ApplyPower Target: " + activePowerTarget + "W\n");
		if (surplusPower != null) {
			this.logDebug(this.log, "ESS 	Surplus Power: " + surplusPower + "W\n");
		}

		this.applyChargePower(activePowerTarget);

		// Limit PV power based on feed-to-grid limit only.
		// Battery charge/discharge target is intentionally not considered here.
		this.limitPvPower();
	}


	public void applyChargePower(Integer chargePower) {
		if (this.config.readOnlyMode()) {
			switchToAutomaticMode();
			return;
		}

		this.originalActivePowerWanted = chargePower;
		this.activePowerWantedAverageCalculator.addValue(chargePower);
		chargePower = adjustChargePowerBasedOnAverage(chargePower);

		try {
			setChargeDischargeModes();
		} catch (OpenemsNamedException e) {
			this.logError(this.log, "Could not set SolarEdge charge/discharge modes: " + e.getMessage());
			return;
		}

		int maxChargePower = this.currentMaxChargePower;
		int maxDischargePower = this.currentMaxDischargePower;

		if (DEBUG_MODE == true) {
			maxDischargePower = 1234;
			maxChargePower = 2345;
		}

		/*
		 * In AC setpoint mode the controller target includes PV production.
		 * Convert the AC-side target into a battery-side target by subtracting PV production.
		 */
		if (this.config.setPointMode() == SetPointMode.AC_SETPOINT) {
			var pvProduction = this.getPvProductionPower();
			if (pvProduction != null) {
				chargePower -= pvProduction;
			} else {
				log.warn("Could not determine PV production");
			}
		}

		this.logDebug(this.log,
				"Apply->ChargePower/MaxChargePower/MaxDischargePower "
						+ chargePower + "W/"
						+ maxChargePower + "W/"
						+ maxDischargePower + "W");

		applyDcPowerSettings(chargePower, maxChargePower, maxDischargePower);
	}



	/**
	 * Limits PV production based on the configured feed-to-grid limit.
	 *
	 * This method intentionally does not include any battery charge/discharge target.
	 *
	 * <p>
	 * READ BEFORE CHANGING (measured on the real inverter, 19.09.2026, see
	 * doc/handover/solaredge-pvlimit-findings-2026-09-19.md):
	 * <ul>
	 * <li>The "PV limit" written here (charger reg 0xF001 "Active Power Limit") is
	 * an <b>AC output cap</b> of the whole inverter (PV + battery). SolarEdge has no
	 * DC/PV-side limit register (PCOP, SunSpec 101-103/160, battery block E1xx is
	 * read-only).
	 * <li>The inverter holds the cap exactly, but does <b>not</b> curtail PV: the
	 * whole PV-minus-cap is charged into the battery, regardless of the remote
	 * control set-point - with ChargeLimit 0 (Idle) as well as against an explicit
	 * discharge command (3-5 kW charging measured at 92-98 % SoC). PV is only
	 * curtailed once the battery is full. The battery set-point is meaningless
	 * while the cap binds, so "feed-in limit" and "do not charge" cannot both be
	 * enforced with the modes used here (3/4). Untested candidates: command mode 0
	 * "Off" and storage control mode 0 "Disabled".
	 * <li>The inverter stays ~500 W (~8 %) below the cap it is given; a "cap not
	 * binding" release rule needs a margin of ~20 % of the cap or it oscillates.
	 * <li>While the cap binds, measured PV equals the cap: this formula
	 * (pvProduction + feedToGrid + limit - tolerance) ratchets the set-point down
	 * cycle by cycle, and with small limits the fixed 500 W tolerance ends at 0 %.
	 * A consumption-based cap without PV feedback exists on branch
	 * klinki/solaredge-pvlimit (PvLimitHandler, ported from the Pytes bundle).
	 * <li>60 s after the last remote command the inverter falls back to its default
	 * mode 7 and charges the PV surplus on its own.
	 * </ul>
	 */
	protected void limitPvPower() {

		if (this.charger == null) {
			return;
		}

		if (this.meter == null) {
			this.logDebug(this.log, "No meter available for PV limitation.");
			return;
		}

		final int tolerance = 500;

		Integer currentPvProductionPower = this.getPvProductionPower();
		if (currentPvProductionPower == null) {
			this.logDebug(this.log, "PV Power NULL");
			return;
		}

		int maxPvProductionPowerLimit = this.config.maxPvProductionPowerLimit();
		int feedToGridPowerLimit = this.config.feedToGridPowerLimit();

		if (maxPvProductionPowerLimit < 0) {
			this.logDebug(this.log,
					"Invalid max PV production power limit configured: " + maxPvProductionPowerLimit + "W");
			return;
		}

		if (feedToGridPowerLimit < 0) {
			this.logDebug(this.log,
					"Invalid feed-to-grid power limit configured: " + feedToGridPowerLimit + "W");
			distributePowerToCharger(maxPvProductionPowerLimit);
			return;
		}

		PvMode pvMode = this.charger.getPvMode();
		Integer gridPower = this.meter.getActivePower().get(); // negative while feed-to-grid

		if (gridPower == null) {
			int fallbackPvPowerSetPoint;

			if (pvMode == PvMode.LIMIT_ACTIVE) {
				/*
				 * If PV limitation is already active but grid power is unavailable,
				 * do not blindly release the limitation to maximum.
				 */
				fallbackPvPowerSetPoint = Math.min(currentPvProductionPower, maxPvProductionPowerLimit);
			} else {
				fallbackPvPowerSetPoint = maxPvProductionPowerLimit;
			}

			fallbackPvPowerSetPoint = Math.max(0, fallbackPvPowerSetPoint);

			this.logDebug(this.log,
					"Grid power NULL. Using fallback PV setpoint: " + fallbackPvPowerSetPoint + "W");

			distributePowerToCharger(fallbackPvPowerSetPoint);
			return;
		}

		int pvPowerSetPoint;

		boolean limitationActive = -gridPower > feedToGridPowerLimit || pvMode == PvMode.LIMIT_ACTIVE;

		if (limitationActive) {
			feedToGridAverageCalculator.addValue(gridPower);

			int feedToGrid = feedToGridAverageCalculator.getAverage(); // negative while feeding to grid
			int pvProduction = pvProductionAverageCalculator.getAverage();

			pvPowerSetPoint = pvProduction + feedToGrid + feedToGridPowerLimit - tolerance;

			this.logDebug(this.log,
					String.format("PV Setpoint Adjustment: FeedToGridAvg: %dW ProductionAvg: %dW Adjusted: %dW",
							feedToGrid, pvProduction, pvPowerSetPoint));

			pvPowerSetPoint = Math.min(pvPowerSetPoint, maxPvProductionPowerLimit);

		} else {
			pvPowerSetPoint = maxPvProductionPowerLimit;
		}

		pvPowerSetPoint = Math.max(0, pvPowerSetPoint);

		this.logDebug(this.log, "CalculatedPvSetpoint " + pvPowerSetPoint + "W");

		distributePowerToCharger(pvPowerSetPoint);
	}

	// Method to distribute power directly to the single charger
	private void distributePowerToCharger(int pvPowerSetPoint) {
		if (charger != null) {
			charger._calculateAndSetPvPowerLimit(pvPowerSetPoint);
			this.logDebug(this.log, "<<<PV per Charger limit " + pvPowerSetPoint + "W>>>>>");
		} else {
			this.logDebug(this.log, "No charger available for setting power limit.");
		}
	}	


	private void setChargeDischargeModes() throws OpenemsNamedException {
		this.setControlMode(ControlMode.SE_CTRL_MODE_REMOTE); // enable device' remote control mode
		this.setAcChargePolicy(AcChargePolicy.SE_CHARGE_DISCHARGE_MODE_ALWAYS); // Allows charging/discharging on
																				// AC-side

		// If modes fail - go back to automatic mode after 60 seconds
		if (!isControlModeRemote() || !isStorageChargePolicyAlways()) {
			this.setChargeDischargeDefaultMode(ChargeDischargeMode.SE_CHARGE_POLICY_MAX_SELF_CONSUMPTION);
			this.setRemoteControlTimeout(60);

		}
	}

	/**
	 * Apply Power setting to DC-side
	 */
	private void applyDcPowerSettings(Integer chargePower, int maxChargePower, int maxDischargePower) {
		try {

			this.setChargePowerWanted(chargePower);
			this.channel(SolarEdgeHybridEss.ChannelId.CHARGE_POWER).setNextValue(chargePower);

			// setPowerModes(chargePower, maxChargePower, maxDischargePower);
			adjustChargePowerModes(chargePower, maxChargePower, maxDischargePower);
		} catch (OpenemsNamedException e) {
			this.logError(this.log, "DC ChargePower NOT set: " + e.getMessage());
		}
	}



	private void adjustChargePowerModes(Integer chargePower, Integer maxChargePower, Integer maxDischargePower)
			throws OpenemsNamedException {

		if (chargePower < 0) {
			if (chargePower < (maxChargePower * -1)) {
				chargePower = maxChargePower * -1;
			}

			if (chargePower == 0) {
				this.logDebug(this.log, "Apply Idle Mode after charge power limiting");
				applyIdleMode();
				return;
			}

			this.logDebug(this.log,
					"Apply Charge Mode->ChargePower/MaxChargePower " + chargePower + "W/" + maxChargePower * -1 + "W");
			applyChargeMode(chargePower);

		} else if (chargePower > 0) {
			if (chargePower > maxDischargePower) {
				chargePower = maxDischargePower;
			}

			if (chargePower == 0) {
				this.logDebug(this.log, "Apply Idle Mode after discharge power limiting");
				applyIdleMode();
				return;
			}

			this.logDebug(this.log,
					"Apply Discharge Mode->DishargePower/MaxDishargePower " + chargePower + "W/" + maxDischargePower + "W");
			applyDischargeMode(chargePower);

		} else {
			this.logDebug(this.log, "Apply Idle Mode->ChargePower/DischargePower 0W/0W");
			applyIdleMode();
		}
	}	
	
	
	/**
	 * Applies target charge power: 1. Set the right Mode to SolarEdge 2. Apply
	 * target power. This is directly written to the device
	 */
	private void applyChargeMode(Integer chargePower) throws OpenemsNamedException {
		this.setRemoteControlCommandMode(ChargeDischargeMode.SE_CHARGE_POLICY_PV_AC);
		this.setMaxChargePower(Math.abs(chargePower));
		this.setMaxDischargePower(0);
	}

	/**
	 * Applies target Discharge power: 1. Set the right Mode to SolarEdge 2. Apply
	 * target power. This is directly written to the device
	 */
	private void applyDischargeMode(Integer chargePower) throws OpenemsNamedException {
 		this.setRemoteControlCommandMode(ChargeDischargeMode.SE_CHARGE_POLICY_MAX_EXPORT);
		this.setMaxDischargePower(chargePower);
		this.setMaxChargePower(0);
	}

	/**
	 * Internal mode from SolarEdge
	 */
	private boolean isControlModeRemote() {

		EnumReadChannel controlModeChannel = this.channel(SolarEdgeHybridEss.ChannelId.CONTROL_MODE);
		ControlMode controlMode = controlModeChannel.value().asEnum();

		return controlMode == ControlMode.SE_CTRL_MODE_REMOTE;

	}

	/**
	 * We use a floating average out of the last 5 values to smooth operation.
	 * 
	 */
	private Integer adjustChargePowerBasedOnAverage(Integer chargePower) {
		if (Math.abs(this.activePowerWantedAverageCalculator.getAverage() - chargePower) > HW_TOLERANCE) {
			this.logDebug(this.log, "| Error On Average: Wanted " + chargePower + "/Avg: "
					+ this.activePowerWantedAverageCalculator.getAverage());
			return this.activePowerWantedAverageCalculator.getAverage();
		}
		return chargePower;
	}

	/**
	 * Internal mode from SolarEdge needed for AC coupling operation. Allows
	 * unlimited charging from the AC. When used with Maximize self-consumption,
	 * only excess power is used for charging (charging from the grid is not allowed
	 */
	private boolean isStorageChargePolicyAlways() {
		EnumReadChannel acChargePolicyChannel = this.channel(SolarEdgeHybridEss.ChannelId.AC_CHARGE_POLICY);
		AcChargePolicy acChargePolicy = acChargePolicyChannel.value().asEnum();

		return acChargePolicy == AcChargePolicy.SE_CHARGE_DISCHARGE_MODE_ALWAYS;
	}
	
	
	/**
	 * Set-point 0: command mode 3 with 0 W charge and discharge limit.
	 *
	 * <p>
	 * Measured 19.09.2026: while the AC output cap of {@link #limitPvPower()} binds,
	 * the inverter ignores the 0 W limit and charges the PV surplus into the battery
	 * at its own maximum (5 kW at 98 % SoC). Command mode 0 "Off" as an
	 * alternative is implemented but untested on branch klinki/solaredge-pvlimit
	 * (config property idleMode). See
	 * doc/handover/solaredge-pvlimit-findings-2026-09-19.md.
	 */
	private void applyIdleMode() throws OpenemsNamedException {
		this.setRemoteControlCommandMode(ChargeDischargeMode.SE_CHARGE_POLICY_PV_AC);
		this.setMaxChargePower(0);
		this.setMaxDischargePower(0);
	}	



	private void switchToAutomaticMode() {
		try {
			this.setControlMode(ControlMode.SE_CTRL_MODE_MAX_SELF_CONSUMPTION);
		} catch (OpenemsNamedException e) {
			this.logError(this.log, "Cannot fall back to automatic mode " + e.getMessage());
		}
	}


	/**
	 * value is the total capacity of the battery in Watt Hours
	 */
	private void installListener() {
	    this.getCapacityChannel().onUpdate(value -> {
	        this.logDebug(this.log, "Listener triggered with capacity value: " + value);

	        // Get the current SoC value and check for null or invalid values
	        Integer soc = this.getSoc().orElse(null);
	        if (soc == null || soc <= 0 || value == null || value.get() <= 0) {
	            this.logDebug(this.log, "SoC is null, zero, or negative, or capacity value is null/invalid; exiting listener.");
	            this.setUseableCapacity(0);
	            this.setUseableSoc(0);
	            return;
	        }
	        // Calculate total capacity in watt-hours
	        
	        int totalCapacity = value.get();
	        this._setCapacity(totalCapacity);
	    });
	}



	public void _setMyActivePower() {

		// ActivePower is the actual AC output including battery discharging
		int acPower = this.getAcPower().orElse(0);
		int acPowerScale = this.getAcPowerScale().orElse(0);
		double acPowerValue = acPower * Math.pow(10, acPowerScale);

		int dcPower = this.getDcPower().orElse(0);
		int dcPowerScale = this.getDcPowerScale().orElse(0);
		double dcPowerValue = dcPower * Math.pow(10, dcPowerScale);

		// The problem is that ac-power never gets negative (e.g. when charging battery
		// from grid)
		// so AC-Power can´t be used for further calculation.
		// We set DC-Power if: AC-Power is 0 AND DC-Power is negative
		// Yes, this look weird
		if (acPowerValue == 0 && dcPowerValue < 0) {
			acPowerValue = dcPowerValue;
		}

		if (DEBUG_MODE == true) {
			acPowerValue = 333;
			this._setActivePower((int) acPowerValue);
			this._setReactivePower(123);
			this._setMaxApparentPower(HW_MAX_APPARENT_POWER);
			this._setDcDischargePower(666);

		}

		acPowerAverageCalculator.addValue((int) acPowerValue);
		// Experimental!
		// to avoid scaling effects only values are valid that do not differ more than
		// 1000W
		if (Math.abs(acPowerAverageCalculator.getAverage() - acPowerValue) < 1000) {
			this._setActivePower((int) acPowerValue);
		}

	}



	/**
	 * Adds static modbus tasks.
	 * 
	 * @param protocol the {@link ModbusProtocol}
	 * @throws OpenemsException on error
	 */
	private void addStaticModbusTasks(ModbusProtocol protocol) throws OpenemsException {

		protocol.addTask(//
				new FC3ReadRegistersTask(0x9C93, Priority.HIGH, //
						//
						m(SolarEdgeHybridEss.ChannelId.AC_POWER, //
								new SignedWordElement(0x9C93)),
						m(SolarEdgeHybridEss.ChannelId.AC_POWER_SCALE, //
								new SignedWordElement(0x9C94))));

		protocol.addTask(//
				new FC3ReadRegistersTask(0x9CA4, Priority.HIGH, //

						m(SolarEdgeHybridEss.ChannelId.DC_POWER, //
								new SignedWordElement(0x9CA4)),
						m(SolarEdgeHybridEss.ChannelId.DC_POWER_SCALE, //
								new SignedWordElement(0x9CA5))));

		protocol.addTask(//
				// new FC3ReadRegistersTask(0xE142, Priority.LOW, //
				new FC3ReadRegistersTask(0xE144, Priority.HIGH, //

						// m(HybridEss.ChannelId.DC_DISCHARGE_ENERGY, //
						// new FloatDoublewordElement(0xE142).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.MAX_CHARGE_CONTINUES_POWER, //
								new FloatDoublewordElement(0xE144).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.MAX_DISCHARGE_CONTINUES_POWER, //
								new FloatDoublewordElement(0xE146).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.MAX_CHARGE_PEAK_POWER, //
								new FloatDoublewordElement(0xE148).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.MAX_DISCHARGE_PEAK_POWER, //
								new FloatDoublewordElement(0xE14A).wordOrder(WordOrder.LSWMSW)),

						new DummyRegisterElement(0xE14C, 0xE16B), // Reserved
						m(SolarEdgeHybridEss.ChannelId.BATT_AVG_TEMPERATURE, //
								new FloatDoublewordElement(0xE16C).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.BATT_MAX_TEMPERATURE, //
								new FloatDoublewordElement(0xE16E).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.BATT_ACTUAL_VOLTAGE, //
								new FloatDoublewordElement(0xE170).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.BATT_ACTUAL_CURRENT, //
								new FloatDoublewordElement(0xE172).wordOrder(WordOrder.LSWMSW)),
						m(HybridEss.ChannelId.DC_DISCHARGE_POWER, // Instantaneous power to or from battery
								new FloatDoublewordElement(0xE174).wordOrder(WordOrder.LSWMSW),
								ElementToChannelConverters.INVERT),

						// Active Charge / Discharge energy are only valid until the next day/loading
						// cycle (not clear or verified)
						m(SolarEdgeHybridEss.ChannelId.BATT_LIFETIME_EXPORT_ENERGY, //
								new UnsignedQuadruplewordElement(0xE176).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.BATT_LIFETIME_IMPORT_ENERGY, //
								new UnsignedQuadruplewordElement(0xE17A).wordOrder(WordOrder.LSWMSW))

				));

		protocol.addTask(//
				new FC3ReadRegistersTask(0xE17E, Priority.LOW, //
						m(SolarEdgeHybridEss.ChannelId.BATT_MAX_CAPACITY, //
								new FloatDoublewordElement(0xE17E).wordOrder(WordOrder.LSWMSW)),
						m(SymmetricEss.ChannelId.CAPACITY, // Available capacity or "real" capacity
								new FloatDoublewordElement(0xE180).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.SOH, //
								new FloatDoublewordElement(0xE182).wordOrder(WordOrder.LSWMSW)),
						m(SymmetricEss.ChannelId.SOC, //
								new FloatDoublewordElement(0xE184).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.BATT_STATUS, //
								new UnsignedDoublewordElement(0xE186).wordOrder(WordOrder.LSWMSW)),
						// Vendor specific diagnosis: status internal and the two event logs (8
						// registers each, read as 2 x 64 bit)
						m(SolarEdgeHybridEss.ChannelId.BATT_STATUS_INTERNAL, //
								new UnsignedDoublewordElement(0xE188).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.BATT_EVENT_LOG_1, //
								new UnsignedQuadruplewordElement(0xE18A).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.BATT_EVENT_LOG_2, //
								new UnsignedQuadruplewordElement(0xE18E).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.BATT_EVENT_LOG_INTERNAL_1, //
								new UnsignedQuadruplewordElement(0xE192).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.BATT_EVENT_LOG_INTERNAL_2, //
								new UnsignedQuadruplewordElement(0xE196).wordOrder(WordOrder.LSWMSW))));

		protocol.addTask(//
				new FC3ReadRegistersTask(0xE004, Priority.HIGH, //
						m(SolarEdgeHybridEss.ChannelId.CONTROL_MODE, new UnsignedWordElement(0xE004)),
						m(SolarEdgeHybridEss.ChannelId.AC_CHARGE_POLICY, new UnsignedWordElement(0xE005)),
						m(SolarEdgeHybridEss.ChannelId.MAX_CHARGE_LIMIT,
								new FloatDoublewordElement(0xE006).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.STORAGE_BACKUP_LIMIT,
								new FloatDoublewordElement(0xE008).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.CHARGE_DISCHARGE_DEFAULT_MODE, new UnsignedWordElement(0xE00A)),
						m(SolarEdgeHybridEss.ChannelId.REMOTE_CONTROL_TIMEOUT,
								new UnsignedDoublewordElement(0xE00B).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.REMOTE_CONTROL_COMMAND_MODE, new UnsignedWordElement(0xE00D)),
						m(SolarEdgeHybridEss.ChannelId.MAX_CHARGE_POWER,
								new FloatDoublewordElement(0xE00E).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.MAX_DISCHARGE_POWER,
								new FloatDoublewordElement(0xE010).wordOrder(WordOrder.LSWMSW))));

		protocol.addTask(//
				new FC16WriteRegistersTask(0xE004,
						m(SolarEdgeHybridEss.ChannelId.SET_CONTROL_MODE, new SignedWordElement(0xE004)),
						m(SolarEdgeHybridEss.ChannelId.SET_AC_CHARGE_POLICY, new SignedWordElement(0xE005)), // Max.
																												// charge
																												// power.
																												// Negative
																												// values
						m(SolarEdgeHybridEss.ChannelId.SET_MAX_CHARGE_LIMIT,
								new FloatDoublewordElement(0xE006).wordOrder(WordOrder.LSWMSW)), // kWh or percent
						m(SolarEdgeHybridEss.ChannelId.SET_STORAGE_BACKUP_LIMIT,
								new FloatDoublewordElement(0xE008).wordOrder(WordOrder.LSWMSW)), // Percent of capacity
						m(SolarEdgeHybridEss.ChannelId.SET_CHARGE_DISCHARGE_DEFAULT_MODE,
								new UnsignedWordElement(0xE00A)), // Usually set to 1 (Charge PV excess only)
						m(SolarEdgeHybridEss.ChannelId.SET_REMOTE_CONTROL_TIMEOUT,
								new UnsignedDoublewordElement(0xE00B).wordOrder(WordOrder.LSWMSW)),
						m(SolarEdgeHybridEss.ChannelId.SET_REMOTE_CONTROL_COMMAND_MODE,
								new UnsignedWordElement(0xE00D)),
						m(SolarEdgeHybridEss.ChannelId.SET_MAX_CHARGE_POWER,
								new FloatDoublewordElement(0xE00E).wordOrder(WordOrder.LSWMSW)), // Max. charge power.
																									// Negative values
						m(SolarEdgeHybridEss.ChannelId.SET_MAX_DISCHARGE_POWER,
								new FloatDoublewordElement(0xE010).wordOrder(WordOrder.LSWMSW)) // Max. discharge power.
																								// Positive values
				));
	}

	@Override
	public String debugLog() {
		if (config.debugMode()) {
			return "\nSoC:" + this.getSoc().asString() //
					+ "\n|L:" + this.getActivePower().asString() //
					+ "\n|ChargeEnergy:"
					+ this.channel(SymmetricEss.ChannelId.ACTIVE_CHARGE_ENERGY).value().asStringWithoutUnit()
					+ "\n|DisChargeEnergy:"
					+ this.channel(SymmetricEss.ChannelId.ACTIVE_DISCHARGE_ENERGY).value().asStringWithoutUnit()

					+ "\n|DcDisChargePower:"
					+ this.channel(HybridEss.ChannelId.DC_DISCHARGE_POWER).value().asStringWithoutUnit()
					+ "\n|DcDisChargeEnergy:"
					+ this.channel(HybridEss.ChannelId.DC_DISCHARGE_ENERGY).value().asStringWithoutUnit()
					+ "\n|DcChargeEnergy:"
					+ this.channel(HybridEss.ChannelId.DC_CHARGE_ENERGY).value().asStringWithoutUnit()

					+ ";" + "\n|ControlMode "
					+ this.channel(SolarEdgeHybridEss.ChannelId.CONTROL_MODE).value().asStringWithoutUnit() //
					+ "\n|ChargePolicy "
					+ this.channel(SolarEdgeHybridEss.ChannelId.AC_CHARGE_POLICY).value().asStringWithoutUnit() //
					+ "\n|DefaultMode "
					+ this.channel(SolarEdgeHybridEss.ChannelId.CHARGE_DISCHARGE_DEFAULT_MODE).value()
							.asStringWithoutUnit() //
					+ "\n|RemoteControlMode "
					+ this.channel(SolarEdgeHybridEss.ChannelId.REMOTE_CONTROL_COMMAND_MODE).value()
							.asStringWithoutUnit() //
					+ "\n|ChargePowerWantedAvg " + this.activePowerWantedAverageCalculator.getAverage()
					+ "\n|ChargePowerWantedOriginal " + this.originalActivePowerWanted + "\n|ChargePowerWanted "
					+ this.getChargePowerWanted().asString()

					+ "\n|Allowed Charge / Discharge Power " + this.getAllowedChargePower().asString() + " / "
					+ this.getAllowedDischargePower().asString()

					+ "\n|Max ChargePower "
					+ this.channel(SolarEdgeHybridEss.ChannelId.MAX_CHARGE_POWER).value().asStringWithoutUnit() //
					+ "\n|Max DischargePower "
					+ this.channel(SolarEdgeHybridEss.ChannelId.MAX_DISCHARGE_POWER).value().asStringWithoutUnit() //
					+ "\n|CommandTimeout "
					+ this.channel(SolarEdgeHybridEss.ChannelId.REMOTE_CONTROL_TIMEOUT).value().asStringWithoutUnit() //

					+ "\n|" + this.getGridModeChannel().value().asOptionString() //
					+ "|Feed-In:";
		} else
			return "SoC:" + this.getSoc().asString() //
					+ "|L:" + this.getActivePower().asString();
	}

	/**
	 * Uses Info Log for further debug features.
	 */
	@Override
	protected void logDebug(Logger log, String message) {
		if (this.config.debugMode()) {
			this.logInfo(this.log, message);
		}
	}

	@Override
	public ModbusSlaveTable getModbusSlaveTable(AccessMode accessMode) {
		return new ModbusSlaveTable(//
				OpenemsComponent.getModbusSlaveNatureTable(accessMode), //
				SymmetricEss.getModbusSlaveNatureTable(accessMode), //
				HybridEss.getModbusSlaveNatureTable(accessMode), //
				this.getModbusSlaveNatureTable(accessMode)

		);
	}

	public void handleSurplusPower() {
		// ToDo: Handle Power limitations from controllers
	}

	@Override
	public Integer getSurplusPower() {
		/*
		 * Surplus power is not grid feed-in power and not plain PV production.
		 *
		 * It is the PV power that is not or cannot be absorbed by the battery.
		 *
		 * For this SolarEdge implementation:
		 * - if the battery is effectively full, use the actually measured battery charge power
		 * - otherwise subtract the currently available battery charge capability
		 */

		if (this.charger == null) {
			return null;
		}

		/*
		 * If PV limitation is active, the measured PV production is already curtailed.
		 * The real available uncurtailed PV surplus cannot be derived from the current
		 * production value anymore.
		 */
		if (this.charger.getPvMode() == PvMode.LIMIT_ACTIVE) {
			return null;
		}

		Integer pvProductionPower = this.getPvProductionPower();
		if (pvProductionPower == null || pvProductionPower < MIN_SURPLUS_POWER) {
			return null;
		}

		Integer dcBatteryPower = this.getDcDischargePower().get();
		if (dcBatteryPower == null) {
			return null;
		}

		/*
		 * Sign convention:
		 * DC_DISCHARGE_POWER > 0 means battery discharging.
		 * DC_DISCHARGE_POWER < 0 means battery charging.
		 */
		int actualBatteryChargePower = Math.max(0, -dcBatteryPower);

		int batteryAbsorptionPower;

		if (this.getSoc().orElse(0) >= EFFECTIVELY_FULL_SOC) {
			/*
			 * SolarEdge-specific behavior:
			 * At around 98 % SoC the battery can be effectively full even if the reported
			 * SoC is not 100 %. In this state the actual measured charge power is the more
			 * useful value.
			 */
			batteryAbsorptionPower = actualBatteryChargePower;
		} else {
			/*
			 * If the battery is not effectively full, subtract the power that the battery
			 * could still absorb. Otherwise we would report false surplus whenever the
			 * controller is currently not charging.
			 *
			 * This value is calculated centrally in setLimits().
			 */
			batteryAbsorptionPower = Math.max(actualBatteryChargePower, this.currentMaxChargePower);
		}

		int surplusPower = pvProductionPower - batteryAbsorptionPower;

		if (surplusPower < MIN_SURPLUS_POWER) {
			return null;
		}

		return surplusPower;
	}
	
	/**
	 * Gets PV production power from charger.
	 * 
	 * @return PV production power in Watts
	 */
	public Integer getPvProductionPower() {
		if (charger == null) {
			return null;
		}
		if (charger.getActualPower().get() == null) {
			return null;
		}
		int pvProductionPower = charger.getActualPower().get();
		pvProductionAverageCalculator.addValue(pvProductionPower);
		return pvProductionPower;

	}

	@Override
	protected void onSunSpecInitializationCompleted() {
		// TODO Add mappings for registers from S1 and S103
		if (DEBUG_MODE == false) {

			this.mapFirstPointToChannel(//
					ManagedSymmetricPvInverter.ChannelId.MAX_APPARENT_POWER, //
					ElementToChannelConverters.DIRECT_1_TO_1, //
					DefaultSunSpecModel.S120.W_RTG);

			// AC-Output from the Inverter. Could be the combination from PV + battery
			/*
			 * this.mapFirstPointToChannel(// SymmetricEss.ChannelId.ACTIVE_POWER, //
			 * ElementToChannelConverters.DIRECT_1_TO_1, // DefaultSunSpecModel.S103.W);
			 */

			// --- Fork (Klinki): Betriebszustand des Wechselrichters aufzeichnen ---
			this.mapFirstPointToChannel(//
					SolarEdgeHybridEss.ChannelId.INVERTER_STATE, //
					ElementToChannelConverters.DIRECT_1_TO_1, //
					DefaultSunSpecModel.S103.ST);

			this.mapFirstPointToChannel(//
					SolarEdgeHybridEss.ChannelId.APPARENT_POWER, //
					ElementToChannelConverters.DIRECT_1_TO_1, //
					DefaultSunSpecModel.S103.VA);

			this.mapFirstPointToChannel(//
					SymmetricEss.ChannelId.REACTIVE_POWER, //
					ElementToChannelConverters.DIRECT_1_TO_1, //
					DefaultSunSpecModel.S103.V_AR);

			this.mapFirstPointToChannel(//
					SymmetricEss.ChannelId.ACTIVE_DISCHARGE_ENERGY, //
					ElementToChannelConverters.DIRECT_1_TO_1, //
					DefaultSunSpecModel.S103.WH); // 103.WH holds value for lifetime production (battery + pv).
													// Remember:
													// battery can also be loaded from AC/grid

			this.mapFirstPointToChannel(//
					SolarEdgeHybridEss.ChannelId.VOLTAGE_L1, //
					ElementToChannelConverters.DIRECT_1_TO_1, //
					DefaultSunSpecModel.S103.PH_VPH_A);

			this.mapFirstPointToChannel(//
					SolarEdgeHybridEss.ChannelId.VOLTAGE_L2, //
					ElementToChannelConverters.DIRECT_1_TO_1, //
					DefaultSunSpecModel.S103.PH_VPH_B);

			this.mapFirstPointToChannel(//
					SolarEdgeHybridEss.ChannelId.VOLTAGE_L3, //
					ElementToChannelConverters.DIRECT_1_TO_1, //
					DefaultSunSpecModel.S103.PH_VPH_C);

			this.mapFirstPointToChannel(//
					SolarEdgeHybridEss.ChannelId.CURRENT_L1, //
					ElementToChannelConverters.DIRECT_1_TO_1, //
					DefaultSunSpecModel.S103.APH_A);

			this.mapFirstPointToChannel(//
					SolarEdgeHybridEss.ChannelId.CURRENT_L2, //
					ElementToChannelConverters.DIRECT_1_TO_1, //
					DefaultSunSpecModel.S103.APH_B);

			this.mapFirstPointToChannel(//
					SolarEdgeHybridEss.ChannelId.CURRENT_L3, //
					ElementToChannelConverters.DIRECT_1_TO_1, //
					DefaultSunSpecModel.S103.APH_C);

			this.setLimits();

		}

	}

	/**
	 * Calculate the Energy values from DcDischargePower. This should be the
	 * charging power from or to battery.
	 * 
	 * negative values for Charge; positive for Discharge
	 */
	private void calculateEnergy() {
		// Calculate Energy

		// Actual Power DC from or to battery
		var activeDcPower = this.getDcDischargePower().get(); // Instantaneous power to or from battery

		if (activeDcPower == null) {
			// Not available
			this.calculateDcChargeEnergy.update(null);
			this.calculateDcDischargeEnergy.update(null);
		} else if (activeDcPower > 0) {
			// DisCharging Battery
			this.calculateDcChargeEnergy.update(0);
			this.calculateDcDischargeEnergy.update(activeDcPower);
		} else if (activeDcPower < 0) {
			// Charging Battery
			this.calculateDcChargeEnergy.update(activeDcPower * -1);
			this.calculateDcDischargeEnergy.update(0);
		} else { // UNDEFINED??
			this.calculateDcChargeEnergy.update(null);
			this.calculateDcDischargeEnergy.update(null);
		}

		/*
		 * Calculate AC Energy AC Energy out/in the ESS including: - AC-Production (from
		 * PV) - Battery Discharging (producing AC) - Sell to grid - Consumption
		 * 
		 * DC-Output, i.e. Charging the battery is NOT included
		 */
		var activeAcPower = this.getActivePower().get(); // AC-Power never gets negative. So it´s AC power out of the
															// ESS. Actually we don´t need the following calculation
		if (activeAcPower == null) {
			// Not available
			this.calculateAcChargeEnergy.update(null);
			// this.calculateAcDischargeEnergy.update(null); // Mapped to SunSpec register
			// 103Wh.Energy leaving the hybrid-system: battery & PV
		} else if (activeAcPower > 0) {
			// Discharge
			this.calculateAcChargeEnergy.update(0);
			// this.calculateAcDischargeEnergy.update(activeAcPower);
		} else if (activeAcPower < 0) {
			// Charge
			this.calculateAcChargeEnergy.update(activeAcPower * -1);
			// this.calculateAcDischargeEnergy.update(activeAcPower);
		} else {
			// Charge
			this.calculateAcChargeEnergy.update(0);
			// this.calculateAcDischargeEnergy.update(0);
		}

	}
	
	
	private void setLimits() {
		/*
		 * Config limits are the final operator-defined limits.
		 * They are positive values in Watt.
		 */
		int configChargeLimit = Math.max(0, this.config.chargePowerLimit());
		int configDischargeLimit = Math.max(0, this.config.dischargePowerLimit());

		/*
		 * SolarEdge/SunSpec limits.
		 * If the value is not available yet, use the configured limit.
		 * If SolarEdge reports 0 or negative, treat it as 0.
		 */
		int inverterChargeLimit = Math.max(0, this.getMaxChargeContinuesPower().orElse(configChargeLimit));
		int inverterDischargeLimit = Math.max(0, this.getMaxDischargeContinuesPower().orElse(configDischargeLimit));

		int batteryChargeLimit = Math.min(inverterChargeLimit, configChargeLimit);
		int batteryDischargeLimit = Math.min(inverterDischargeLimit, configDischargeLimit);

		boolean pvLimitActive = this.charger != null && this.charger.getPvMode() == PvMode.LIMIT_ACTIVE;

		Integer essActivePower = this.getActivePower().get();
		Integer dcDischargePower = this.getDcDischargePower().get();

		int pvPower = Math.max(
				TypeUtils.orElse(
						TypeUtils.subtract(essActivePower, dcDischargePower),
						0),
				0);

		int availableBatteryDischargePower = batteryDischargeLimit;

		if (pvLimitActive) {
			/*
			 * Observation:
			 * SolarEdge does not discharge the battery while PV limitation is active.
			 *
			 * Publish this via AllowedDischargePower so other controllers see the real
			 * current battery discharge capability.
			 */
			availableBatteryDischargePower = 0;
		} else {
			/*
			 * ActivePower is the complete AC power of the hybrid inverter.
			 * DcDischargePower is positive while discharging and negative while charging.
			 *
			 * PV ~= ActivePower - DcDischargePower
			 *
			 * Battery discharge is only possible as long as:
			 *
			 *   PV + battery discharge <= HW_MAX_APPARENT_POWER
			 */
			int maxDischargeByAcLimit = Math.max(0, HW_MAX_APPARENT_POWER - pvPower);

			availableBatteryDischargePower = Math.min(
					batteryDischargeLimit,
					maxDischargeByAcLimit);
		}

		this.currentMaxChargePower = batteryChargeLimit;
		this.currentMaxDischargePower = availableBatteryDischargePower;

		int allowedChargePower = this.currentMaxChargePower * -1;
		int allowedDischargePower;

		switch (this.config.setPointMode()) {
		case AC_SETPOINT -> {
			/*
			 * AC_SETPOINT:
			 * AllowedDischargePower represents possible total AC output of PV + battery.
			 */
			allowedDischargePower = Math.min(
					HW_MAX_APPARENT_POWER,
					pvPower + this.currentMaxDischargePower);
		}

		case DC_SETPOINT -> {
			/*
			 * DC_SETPOINT:
			 * AllowedDischargePower represents real possible battery discharge power.
			 */
			allowedDischargePower = this.currentMaxDischargePower;
		}

		default -> {
			allowedDischargePower = this.currentMaxDischargePower;
		}
		}

		this.logDebug(this.log,
				"SetLimits->Mode/AllowedChargePower/AllowedDischargePower "
						+ this.config.setPointMode() + "/"
						+ allowedChargePower + "W/"
						+ allowedDischargePower + "W"
						+ " | ConfigChargeLimit " + configChargeLimit + "W"
						+ " | ConfigDischargeLimit " + configDischargeLimit + "W"
						+ " | InverterChargeLimit " + inverterChargeLimit + "W"
						+ " | InverterDischargeLimit " + inverterDischargeLimit + "W"
						+ " | PvLimitActive " + pvLimitActive
						+ " | EssActivePower " + essActivePower + "W"
						+ " | DcDischargePower " + dcDischargePower + "W"
						+ " | PvPower " + pvPower + "W"
						+ " | CurrentMaxChargePower " + this.currentMaxChargePower + "W"
						+ " | CurrentMaxDischargePower " + this.currentMaxDischargePower + "W");

		setValue(this, ManagedSymmetricEss.ChannelId.ALLOWED_CHARGE_POWER, allowedChargePower);
		this._setAllowedDischargePower(allowedDischargePower);

		this._setMaxApparentPower(HW_MAX_APPARENT_POWER);
	}

}
