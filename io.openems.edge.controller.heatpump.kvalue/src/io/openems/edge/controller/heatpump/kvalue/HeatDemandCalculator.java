package io.openems.edge.controller.heatpump.kvalue;

/**
 * The heat demand of the house: a straight line over the outside temperature
 * gives the heat of a whole day, a simple profile spreads it over the day.
 *
 * <p>
 * The profile knows two levels: the night hours, in which the heating control
 * lowers the temperature, and the rest of the day. A factor follows what the
 * house really took during the last days, see {@link HeatDemandHistory}.
 */
public final class HeatDemandCalculator {

	/** Limits of the factor that follows the measured heat. */
	public static final double MIN_FACTOR = 0.5;
	public static final double MAX_FACTOR = 2.0;

	private static final int HOURS_PER_DAY = 24;

	/**
	 * The settings of the calculation.
	 *
	 * @param temperature1   outside temperature of the first point of the line
	 *                       [°C]
	 * @param demand1        heat of a day at the first point [kWh]
	 * @param temperature2   outside temperature of the second point of the line
	 *                       [°C]
	 * @param demand2        heat of a day at the second point [kWh]
	 * @param nightStartHour first hour of the night (0..23)
	 * @param nightEndHour   first hour after the night (0..23); equal to the start:
	 *                       no night
	 * @param nightShare     share of the heat of a day that the night hours take
	 *                       [%]
	 */
	public record Params(double temperature1, double demand1, double temperature2, double demand2, int nightStartHour,
			int nightEndHour, double nightShare) {
	}

	private HeatDemandCalculator() {
	}

	/**
	 * Calculates the heat of a whole day: the straight line through the two
	 * configured points.
	 *
	 * @param params      the {@link Params}
	 * @param temperature the outside temperature [°C]
	 * @return the heat [kWh]; never negative
	 */
	public static double dailyDemand(Params params, double temperature) {
		final var span = params.temperature2() - params.temperature1();
		if (span == 0) {
			return Math.max(0, params.demand1());
		}
		final var slope = (params.demand2() - params.demand1()) / span;
		return Math.max(0, params.demand1() + slope * (temperature - params.temperature1()));
	}

	/**
	 * Gets the weight of an hour within the day. The mean over all hours of a day
	 * is 1.
	 *
	 * @param params the {@link Params}
	 * @param hour   the hour of the day (0..23)
	 * @return the weight
	 */
	public static double profile(Params params, int hour) {
		var nightHours = 0;
		for (var h = 0; h < HOURS_PER_DAY; h++) {
			if (isNight(params, h)) {
				nightHours++;
			}
		}
		if (nightHours == 0 || nightHours == HOURS_PER_DAY) {
			return 1;
		}
		final var share = Math.max(0, Math.min(100, params.nightShare())) / 100;
		return isNight(params, hour) //
				? share * HOURS_PER_DAY / nightHours //
				: (1 - share) * HOURS_PER_DAY / (HOURS_PER_DAY - nightHours);
	}

	/**
	 * Calculates the heat demand in an hour of the day.
	 *
	 * @param params      the {@link Params}
	 * @param temperature the outside temperature [°C]
	 * @param hour        the hour of the day (0..23)
	 * @param factor      the factor that follows the measured heat; 1 for the line
	 *                    as it is
	 * @return the heat demand [W]
	 */
	public static double demand(Params params, double temperature, int hour, double factor) {
		return dailyDemand(params, temperature) * 1000 / HOURS_PER_DAY * profile(params, hour) * factor;
	}

	/**
	 * Keeps the factor within its limits.
	 *
	 * @param factor the factor
	 * @return the limited factor
	 */
	public static double limitFactor(double factor) {
		return Math.max(MIN_FACTOR, Math.min(MAX_FACTOR, factor));
	}

	private static boolean isNight(Params params, int hour) {
		final var start = Math.floorMod(params.nightStartHour(), HOURS_PER_DAY);
		final var end = Math.floorMod(params.nightEndHour(), HOURS_PER_DAY);
		final var h = Math.floorMod(hour, HOURS_PER_DAY);
		if (start == end) {
			return false;
		}
		return start < end //
				? h >= start && h < end //
				: h >= start || h < end;
	}
}
