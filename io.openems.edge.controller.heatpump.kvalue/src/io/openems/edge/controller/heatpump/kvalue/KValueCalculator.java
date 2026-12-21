package io.openems.edge.controller.heatpump.kvalue;

/**
 * The K-value compares heating with the heat pump against heating with the gas
 * boiler: K = 100 x gas price x COP / electricity price. At 100 both cost the
 * same; above 100 the heat pump is cheaper.
 *
 * <p>
 * The formulas follow the heating PLC they are meant to replace: the COP is a
 * straight line over the outside temperature, not limited at either end.
 */
public final class KValueCalculator {

	/** From this K-value on the heat pump is the cheaper heat source. */
	public static final int THRESHOLD = 100;

	/** Limits of the published K-value; it has to fit a 16 bit register. */
	public static final int MIN_K_VALUE = 0;
	public static final int MAX_K_VALUE = 999;

	/**
	 * The settings of the calculation.
	 *
	 * @param gasPrice        cost of one kWh of heat from the gas boiler [ct/kWh]
	 * @param copTemperature1 outside temperature of the first COP point [°C]
	 * @param cop1            COP at the first point
	 * @param copTemperature2 outside temperature of the second COP point [°C]
	 * @param cop2            COP at the second point
	 * @param socBonusFactor  K-points added per percent of battery state of charge
	 */
	public record Params(double gasPrice, double copTemperature1, double cop1, double copTemperature2, double cop2,
			double socBonusFactor) {
	}

	private KValueCalculator() {
	}

	/**
	 * Calculates the COP of the heat pump: the straight line through the two
	 * configured points.
	 *
	 * @param params      the {@link Params}
	 * @param temperature the outside temperature [°C]
	 * @return the COP
	 */
	public static double cop(Params params, double temperature) {
		var span = params.copTemperature2() - params.copTemperature1();
		if (span == 0) {
			return params.cop1();
		}
		var slope = (params.cop2() - params.cop1()) / span;
		return params.cop1() + slope * (temperature - params.copTemperature1());
	}

	/**
	 * Calculates the electricity price up to which the heat pump heats cheaper
	 * than the gas boiler.
	 *
	 * @param params the {@link Params}
	 * @param cop    the COP
	 * @return the price [Currency/MWh]; never negative
	 */
	public static double breakEvenPrice(Params params, double cop) {
		// 1 ct/kWh = 10 Currency/MWh
		return Math.max(0, params.gasPrice() * cop * 10);
	}

	/**
	 * Calculates the K-value.
	 *
	 * @param params the {@link Params}
	 * @param cop    the COP
	 * @param price  the electricity price [Currency/MWh]
	 * @param soc    the battery state of charge [%]; null if unknown
	 * @return the K-value, limited to {@link #MIN_K_VALUE}..{@link #MAX_K_VALUE}
	 */
	public static int kValue(Params params, double cop, double price, Integer soc) {
		var bonus = soc == null ? 0 : params.socBonusFactor() * soc;
		final double k;
		if (price <= 0) {
			// electricity for free: any heat pump that produces heat wins
			k = cop > 0 ? MAX_K_VALUE : MIN_K_VALUE;
		} else {
			k = THRESHOLD * breakEvenPrice(params, cop) / price + bonus;
		}
		return (int) Math.round(Math.max(MIN_K_VALUE, Math.min(MAX_K_VALUE, k)));
	}
}
