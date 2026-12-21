package io.openems.edge.controller.heatpump.kvalue;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * What the heat pump is expected to take, per quarter-hour.
 *
 * <p>
 * For every quarter-hour the K-value is calculated from the forecast of the
 * outside temperature and the price of grid electricity, plus the bonus of the
 * batteries, see {@link StorageBonus}. From a K-value of 100 on the heat pump
 * heats: it takes the heat demand of the house divided by the COP. Below 100
 * the gas boiler heats and the heat pump takes nothing.
 *
 * <p>
 * The bonus of a quarter-hour comes from the usable SoC that is expected for
 * its start. Where none is known the last known one stays in force.
 */
public final class HeatPumpForecast {

	public static final Duration QUARTER = Duration.ofMinutes(15);

	public static final HeatPumpForecast EMPTY = new HeatPumpForecast(List.of());

	private static final long QUARTER_SECONDS = QUARTER.toSeconds();
	private static final double SECONDS_PER_HOUR = 3600;

	/**
	 * One quarter-hour of the forecast.
	 *
	 * @param time        the start of the quarter-hour
	 * @param temperature the outside temperature [°C]
	 * @param price       the price of grid electricity [Currency/MWh]
	 * @param cop         the COP of the heat pump
	 * @param gridKValue  the K-value at the grid price
	 * @param bonus       the bonus of the batteries [K-value points]
	 * @param kValue      the K-value: at the grid price, plus the bonus
	 * @param heatDemand  the heat demand of the house [W]
	 * @param power       the electric power of the heat pump [W]; 0 while the
	 *                    K-value is below 100
	 */
	public record Quarter(Instant time, double temperature, double price, double cop, int gridKValue, int bonus,
			int kValue, int heatDemand, int power) {

		/**
		 * Is the heat pump the cheaper heat source in this quarter-hour?.
		 *
		 * @return true from a K-value of 100 on
		 */
		public boolean isFavoured() {
			return this.kValue >= KValueCalculator.THRESHOLD;
		}

		/**
		 * Gets the end of the quarter-hour.
		 *
		 * @return the end, exclusive
		 */
		public Instant end() {
			return this.time.plus(QUARTER);
		}
	}

	/**
	 * A time during which the heat pump is the cheaper heat source.
	 *
	 * @param from  the start; in the past if it has begun already
	 * @param until the end, exclusive; the end of the forecast if it lasts longer
	 */
	public record Window(Instant from, Instant until) {
	}

	private final List<Quarter> quarters;

	private HeatPumpForecast(List<Quarter> quarters) {
		this.quarters = List.copyOf(quarters);
	}

	/**
	 * Calculates the forecast. It ends at the first quarter-hour without
	 * temperature or price.
	 *
	 * @param kParams     the settings of the K-value
	 * @param heatParams  the settings of the heat demand
	 * @param factor      the factor that follows the measured heat
	 * @param zone        the time zone of the daily profile
	 * @param now         the current time; the forecast starts with its
	 *                    quarter-hour
	 * @param maxQuarters the maximum number of quarter-hours
	 * @param temperature the outside temperature [°C] by start of the quarter-hour;
	 *                    null if unknown
	 * @param price       the price of grid electricity [Currency/MWh] by start of
	 *                    the quarter-hour; null if unknown
	 * @param usableSoc   the usable SoC of the batteries [%] by start of the
	 *                    quarter-hour; null if unknown, then the last known one
	 *                    stays in force
	 * @param socReserve  the usable SoC that stays for the house [%]; only the
	 *                    SoC above it counts
	 * @param socFactor   K-value points per percent of usable SoC above the
	 *                    reserve
	 * @return the forecast
	 */
	public static HeatPumpForecast calculate(KValueCalculator.Params kParams, HeatDemandCalculator.Params heatParams,
			double factor, ZoneId zone, Instant now, int maxQuarters, Function<Instant, Double> temperature,
			Function<Instant, Double> price, Function<Instant, Double> usableSoc, double socReserve,
			double socFactor) {
		final List<Quarter> quarters = new ArrayList<>();
		var time = quarterOf(now);
		Double soc = null;
		for (var i = 0; i < maxQuarters; i++, time = time.plus(QUARTER)) {
			final var t = temperature.apply(time);
			final var p = price.apply(time);
			if (t == null || p == null) {
				break;
			}
			final var s = usableSoc.apply(time);
			if (s != null) {
				soc = s;
			}
			final var cop = KValueCalculator.cop(kParams, t);
			final var gridKValue = KValueCalculator.kValue(kParams, cop, p);
			final var bonus = StorageBonus.points(soc, socReserve, socFactor);
			final var kValue = StorageBonus.apply(gridKValue, bonus);
			final var hour = ZonedDateTime.ofInstant(time, zone).getHour();
			final var heatDemand = HeatDemandCalculator.demand(heatParams, t, hour, factor);
			final var power = kValue >= KValueCalculator.THRESHOLD && cop > 0 //
					? heatDemand / cop //
					: 0;
			quarters.add(new Quarter(time, t, p, cop, gridKValue, bonus, kValue, (int) Math.round(heatDemand),
					(int) Math.round(power)));
		}
		return new HeatPumpForecast(quarters);
	}

	/**
	 * Gets the start of the quarter-hour of a time.
	 *
	 * @param time the time
	 * @return the start of its quarter-hour
	 */
	public static Instant quarterOf(Instant time) {
		return Instant.ofEpochSecond(Math.floorDiv(time.getEpochSecond(), QUARTER_SECONDS) * QUARTER_SECONDS);
	}

	/**
	 * Gets the quarter-hours.
	 *
	 * @return the quarter-hours, without gaps
	 */
	public List<Quarter> quarters() {
		return this.quarters;
	}

	/**
	 * Is there no forecast?.
	 *
	 * @return true if temperature or price are missing already for now
	 */
	public boolean isEmpty() {
		return this.quarters.isEmpty();
	}

	/**
	 * Gets the start of the forecast.
	 *
	 * @return the start of the first quarter-hour; null without forecast
	 */
	public Instant getStart() {
		return this.isEmpty() ? null : this.quarters.get(0).time();
	}

	/**
	 * Gets the end of the forecast.
	 *
	 * @return the end of the last quarter-hour, exclusive; null without forecast
	 */
	public Instant getEnd() {
		return this.isEmpty() ? null : this.quarters.get(this.quarters.size() - 1).end();
	}

	/**
	 * Gets the quarter-hour of a time.
	 *
	 * @param time the time
	 * @return the quarter-hour; null if the forecast does not cover it
	 */
	public Quarter getAt(Instant time) {
		if (this.isEmpty()) {
			return null;
		}
		final var index = Math.floorDiv(time.getEpochSecond() - this.getStart().getEpochSecond(), QUARTER_SECONDS);
		return index < 0 || index >= this.quarters.size() ? null : this.quarters.get((int) index);
	}

	/**
	 * Does the forecast cover a whole period?.
	 *
	 * @param from the start of the period
	 * @param to   the end of the period, exclusive
	 * @return true if it does
	 */
	public boolean covers(Instant from, Instant to) {
		return !this.isEmpty() && !from.isBefore(this.getStart()) && !to.isAfter(this.getEnd());
	}

	/**
	 * Gets the electric energy the heat pump is expected to take in a period.
	 * Quarter-hours that lie partly in the period count by that part.
	 *
	 * @param from the start of the period
	 * @param to   the end of the period, exclusive
	 * @return the energy [Wh]
	 */
	public double energyBetween(Instant from, Instant to) {
		var result = 0.;
		for (var quarter : this.quarters) {
			final var start = Math.max(quarter.time().getEpochSecond(), from.getEpochSecond());
			final var end = Math.min(quarter.end().getEpochSecond(), to.getEpochSecond());
			if (end > start) {
				result += quarter.power() * (end - start) / SECONDS_PER_HOUR;
			}
		}
		return result;
	}

	/**
	 * Gets the electric energy per quarter-hour.
	 *
	 * @return the energy [Wh] of each quarter-hour
	 */
	public List<Integer> energyPerQuarter() {
		return this.quarters.stream() //
				.map(quarter -> (int) Math.round(quarter.power() * QUARTER_SECONDS / SECONDS_PER_HOUR)) //
				.toList();
	}

	/**
	 * Gets the next time during which the heat pump is the cheaper heat source.
	 *
	 * @param now the current time
	 * @return the {@link Window}; null if there is none within the forecast
	 */
	public Window favouredWindow(Instant now) {
		Instant from = null;
		Instant until = null;
		for (var quarter : this.quarters) {
			if (!quarter.end().isAfter(now)) {
				continue;
			}
			if (quarter.isFavoured()) {
				if (from == null) {
					from = quarter.time();
				}
				until = quarter.end();
			} else if (from != null) {
				break;
			}
		}
		return from == null ? null : new Window(from, until);
	}
}
