package io.openems.edge.controller.heatpump.kvalue;

import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.SortedMap;

import com.google.gson.JsonElement;

import io.openems.common.types.ChannelAddress;

/**
 * Evaluates the recorded history: how the measured heat of the house compares
 * to the line of the {@link HeatDemandCalculator}, and how much energy a power
 * channel sums up to.
 */
public final class HeatDemandHistory {

	/** Below this many hours with data there is no factor. */
	public static final int MIN_HOURS = 24;

	private static final double MILLIS_PER_HOUR = 3_600_000;

	private HeatDemandHistory() {
	}

	/**
	 * Calculates the factor between the measured heat and the line: the heat the
	 * house really took, over the heat the line expects for the same hours at the
	 * temperatures of those hours.
	 *
	 * @param params      the settings of the heat demand
	 * @param zone        the time zone of the daily profile
	 * @param data        the history in hours
	 * @param heat        the channel of the measured heat output [W]
	 * @param temperature the channel of the outside temperature [°C]
	 * @return the factor, within its limits; null if less than {@link #MIN_HOURS}
	 *         hours have both values or the line expects no heat
	 */
	public static Double factor(HeatDemandCalculator.Params params, ZoneId zone,
			SortedMap<ZonedDateTime, SortedMap<ChannelAddress, JsonElement>> data, ChannelAddress heat,
			ChannelAddress temperature) {
		var measured = 0.;
		var expected = 0.;
		var hours = 0;
		for (var entry : data.entrySet()) {
			final var rowHeat = asDouble(entry.getValue().get(heat));
			final var rowTemperature = asDouble(entry.getValue().get(temperature));
			if (rowHeat == null || rowTemperature == null) {
				continue;
			}
			final var hour = entry.getKey().withZoneSameInstant(zone).getHour();
			measured += Math.max(0, rowHeat);
			expected += HeatDemandCalculator.demand(params, rowTemperature, hour, 1);
			hours++;
		}
		if (hours < MIN_HOURS || expected <= 0) {
			return null;
		}
		return HeatDemandCalculator.limitFactor(measured / expected);
	}

	/**
	 * Sums up the energy of a power channel. Negative power does not count.
	 *
	 * @param data       the history; each row holds the mean power from its time on
	 * @param power      the channel of the power [W]
	 * @param resolution the length of a row
	 * @param until      the end of the period; the last row counts up to here only
	 * @return the energy [Wh]
	 */
	public static double energy(SortedMap<ZonedDateTime, SortedMap<ChannelAddress, JsonElement>> data,
			ChannelAddress power, Duration resolution, ZonedDateTime until) {
		var result = 0.;
		for (var entry : data.entrySet()) {
			final var rowPower = asDouble(entry.getValue().get(power));
			if (rowPower == null || rowPower <= 0) {
				continue;
			}
			final var rest = Duration.between(entry.getKey(), until);
			final var length = rest.compareTo(resolution) < 0 ? rest : resolution;
			if (!length.isNegative()) {
				result += rowPower * length.toMillis() / MILLIS_PER_HOUR;
			}
		}
		return result;
	}

	private static Double asDouble(JsonElement element) {
		if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
			return null;
		}
		final var value = element.getAsDouble();
		return Double.isNaN(value) ? null : value;
	}
}
