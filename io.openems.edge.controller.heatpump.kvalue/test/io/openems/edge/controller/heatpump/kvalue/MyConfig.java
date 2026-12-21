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
		private double socBonusFactor = 0.0;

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

		public Builder setSocBonusFactor(double socBonusFactor) {
			this.socBonusFactor = socBonusFactor;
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
	public double socBonusFactor() {
		return this.builder.socBonusFactor;
	}

	@Override
	public String meter_id() {
		return "";
	}

	@Override
	public String monitor_id() {
		return "";
	}
}
