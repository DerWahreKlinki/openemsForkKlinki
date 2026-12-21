package io.openems.edge.controller.heatpump.kvalue;

import io.openems.common.test.AbstractComponentConfig;

@SuppressWarnings("all")
public class MyConfig extends AbstractComponentConfig implements Config {

	protected static class Builder {
		private String id;
		private boolean debugMode = false;
		private double gasPrice = 13.0;
		private double copTemperature1 = -7.0;
		private double cop1 = 1.2;
		private double copTemperature2 = 10.0;
		private double cop2 = 3.58;
		private double temperatureOffset = 0.0;
		private double storageFactor = 0.5;
		private double storageReserve = 0.0;
		private String limiterId = "";
		private String[] energyPriceIds = {};
		private double feedInTariff = 7.0;
		private int heatPumpPower = 2000;
		private String meterId = "";
		private String monitorId = "";
		private double heatTemperature1 = 0.0;
		private double heatDemand1 = 110.0;
		private double heatTemperature2 = 12.0;
		private double heatDemand2 = 54.0;
		private int nightStartHour = 22;
		private int nightEndHour = 5;
		private int nightShare = 10;
		private int correctionDays = 7;
		private boolean reportToOptimizer = false;

		private Builder() {
		}

		public Builder setId(String id) {
			this.id = id;
			return this;
		}

		public Builder setDebugMode(boolean debugMode) {
			this.debugMode = debugMode;
			return this;
		}

		public Builder setGasPrice(double gasPrice) {
			this.gasPrice = gasPrice;
			return this;
		}

		public Builder setCopPoint1(double temperature, double cop) {
			this.copTemperature1 = temperature;
			this.cop1 = cop;
			return this;
		}

		public Builder setCopPoint2(double temperature, double cop) {
			this.copTemperature2 = temperature;
			this.cop2 = cop;
			return this;
		}

		public Builder setTemperatureOffset(double temperatureOffset) {
			this.temperatureOffset = temperatureOffset;
			return this;
		}

		public Builder setStorageFactor(double storageFactor) {
			this.storageFactor = storageFactor;
			return this;
		}

		public Builder setStorageReserve(double storageReserve) {
			this.storageReserve = storageReserve;
			return this;
		}

		public Builder setLimiterId(String limiterId) {
			this.limiterId = limiterId;
			return this;
		}

		public Builder setEnergyPriceIds(String... energyPriceIds) {
			this.energyPriceIds = energyPriceIds;
			return this;
		}

		public Builder setFeedInTariff(double feedInTariff) {
			this.feedInTariff = feedInTariff;
			return this;
		}

		public Builder setHeatPumpPower(int heatPumpPower) {
			this.heatPumpPower = heatPumpPower;
			return this;
		}

		public Builder setMeterId(String meterId) {
			this.meterId = meterId;
			return this;
		}

		public Builder setMonitorId(String monitorId) {
			this.monitorId = monitorId;
			return this;
		}

		public Builder setHeatDemandPoint1(double temperature, double demand) {
			this.heatTemperature1 = temperature;
			this.heatDemand1 = demand;
			return this;
		}

		public Builder setHeatDemandPoint2(double temperature, double demand) {
			this.heatTemperature2 = temperature;
			this.heatDemand2 = demand;
			return this;
		}

		public Builder setNight(int startHour, int endHour, int share) {
			this.nightStartHour = startHour;
			this.nightEndHour = endHour;
			this.nightShare = share;
			return this;
		}

		public Builder setCorrectionDays(int correctionDays) {
			this.correctionDays = correctionDays;
			return this;
		}

		public Builder setReportToOptimizer(boolean reportToOptimizer) {
			this.reportToOptimizer = reportToOptimizer;
			return this;
		}

		public MyConfig build() {
			return new MyConfig(this);
		}
	}

	/**
	 * Create a Config builder.
	 *
	 * @return a {@link Builder}
	 */
	public static Builder create() {
		return new Builder();
	}

	private final Builder builder;

	private MyConfig(Builder builder) {
		super(Config.class, builder.id);
		this.builder = builder;
	}

	@Override
	public boolean debugMode() {
		return this.builder.debugMode;
	}

	@Override
	public double gasPrice() {
		return this.builder.gasPrice;
	}

	@Override
	public double copTemperature1() {
		return this.builder.copTemperature1;
	}

	@Override
	public double cop1() {
		return this.builder.cop1;
	}

	@Override
	public double copTemperature2() {
		return this.builder.copTemperature2;
	}

	@Override
	public double cop2() {
		return this.builder.cop2;
	}

	@Override
	public double temperatureOffset() {
		return this.builder.temperatureOffset;
	}

	@Override
	public double storageFactor() {
		return this.builder.storageFactor;
	}

	@Override
	public double storageReserve() {
		return this.builder.storageReserve;
	}

	@Override
	public String limiter_id() {
		return this.builder.limiterId;
	}

	@Override
	public String[] energyPrice_ids() {
		return this.builder.energyPriceIds;
	}

	@Override
	public double feedInTariff() {
		return this.builder.feedInTariff;
	}

	@Override
	public int heatPumpPower() {
		return this.builder.heatPumpPower;
	}

	@Override
	public String meter_id() {
		return this.builder.meterId;
	}

	@Override
	public String monitor_id() {
		return this.builder.monitorId;
	}

	@Override
	public double heatTemperature1() {
		return this.builder.heatTemperature1;
	}

	@Override
	public double heatDemand1() {
		return this.builder.heatDemand1;
	}

	@Override
	public double heatTemperature2() {
		return this.builder.heatTemperature2;
	}

	@Override
	public double heatDemand2() {
		return this.builder.heatDemand2;
	}

	@Override
	public int nightStartHour() {
		return this.builder.nightStartHour;
	}

	@Override
	public int nightEndHour() {
		return this.builder.nightEndHour;
	}

	@Override
	public int nightShare() {
		return this.builder.nightShare;
	}

	@Override
	public int correctionDays() {
		return this.builder.correctionDays;
	}

	@Override
	public boolean reportToOptimizer() {
		return this.builder.reportToOptimizer;
	}
}
