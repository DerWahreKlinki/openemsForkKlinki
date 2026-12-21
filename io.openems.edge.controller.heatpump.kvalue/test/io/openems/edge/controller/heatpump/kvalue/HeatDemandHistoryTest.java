package io.openems.edge.controller.heatpump.kvalue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.SortedMap;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonPrimitive;

import io.openems.common.types.ChannelAddress;

public class HeatDemandHistoryTest {

	private static final double DELTA = 1e-6;

	private static final HeatDemandCalculator.Params PARAMS = new HeatDemandCalculator.Params(0, 110, 12, 54, 22, 5,
			10);
	private static final ChannelAddress HEAT = new ChannelAddress("monitor0", "TotalHeatOutput");
	private static final ChannelAddress TEMPERATURE = new ChannelAddress("ctrl0", "OutsideTemperature");
	private static final ChannelAddress POWER = new ChannelAddress("meter0", "ActivePower");
	private static final ZonedDateTime START = ZonedDateTime.of(2026, 12, 20, 0, 0, 0, 0, ZoneOffset.UTC);

	private static void add(SortedMap<ZonedDateTime, SortedMap<ChannelAddress, JsonElement>> data, ZonedDateTime time,
			ChannelAddress channel, JsonElement value) {
		data.computeIfAbsent(time, t -> new TreeMap<>()).put(channel, value);
	}

	// Hours at 6 °C in which the house took a multiple of what the line expects
	private static SortedMap<ZonedDateTime, SortedMap<ChannelAddress, JsonElement>> hours(int count, double multiple) {
		final SortedMap<ZonedDateTime, SortedMap<ChannelAddress, JsonElement>> data = new TreeMap<>();
		for (var i = 0; i < count; i++) {
			final var time = START.plusHours(i);
			add(data, time, TEMPERATURE, new JsonPrimitive(6.));
			add(data, time, HEAT,
					new JsonPrimitive(multiple * HeatDemandCalculator.demand(PARAMS, 6, time.getHour(), 1)));
		}
		return data;
	}

	@Test
	void theFactorIsMeasuredHeatOverTheLine() {
		assertEquals(1.2, HeatDemandHistory.factor(PARAMS, ZoneOffset.UTC, hours(48, 1.2), HEAT, TEMPERATURE), DELTA);
		assertEquals(0.8, HeatDemandHistory.factor(PARAMS, ZoneOffset.UTC, hours(24, 0.8), HEAT, TEMPERATURE), DELTA);
	}

	@Test
	void theFactorHasLimits() {
		assertEquals(2.0, HeatDemandHistory.factor(PARAMS, ZoneOffset.UTC, hours(24, 5), HEAT, TEMPERATURE), DELTA);
		// the heating was off
		assertEquals(0.5, HeatDemandHistory.factor(PARAMS, ZoneOffset.UTC, hours(24, 0), HEAT, TEMPERATURE), DELTA);
	}

	@Test
	void lessThanADayOfDataGivesNoFactor() {
		assertNull(HeatDemandHistory.factor(PARAMS, ZoneOffset.UTC, hours(23, 1.2), HEAT, TEMPERATURE));
		assertNull(HeatDemandHistory.factor(PARAMS, ZoneOffset.UTC, new TreeMap<>(), HEAT, TEMPERATURE));
	}

	@Test
	void hoursWithoutBothValuesDoNotCount() {
		final var data = hours(25, 1.2);
		// two hours without heat: 23 are left
		data.get(START.plusHours(3)).put(HEAT, JsonNull.INSTANCE);
		data.get(START.plusHours(4)).remove(HEAT);
		assertNull(HeatDemandHistory.factor(PARAMS, ZoneOffset.UTC, data, HEAT, TEMPERATURE));
	}

	@Test
	void aSummerWithoutHeatDemandGivesNoFactor() {
		final SortedMap<ZonedDateTime, SortedMap<ChannelAddress, JsonElement>> data = new TreeMap<>();
		for (var i = 0; i < 48; i++) {
			add(data, START.plusHours(i), TEMPERATURE, new JsonPrimitive(26.));
			add(data, START.plusHours(i), HEAT, new JsonPrimitive(0));
		}
		assertNull(HeatDemandHistory.factor(PARAMS, ZoneOffset.UTC, data, HEAT, TEMPERATURE));
	}

	@Test
	void sumsUpTheEnergyOfAPowerChannel() {
		final SortedMap<ZonedDateTime, SortedMap<ChannelAddress, JsonElement>> data = new TreeMap<>();
		add(data, START, POWER, new JsonPrimitive(1000));
		add(data, START.plusMinutes(15), POWER, new JsonPrimitive(2000));
		// feed-in and gaps do not count
		add(data, START.plusMinutes(30), POWER, new JsonPrimitive(-500));
		add(data, START.plusMinutes(45), POWER, JsonNull.INSTANCE);
		add(data, START.plusMinutes(60), POWER, new JsonPrimitive(4000));

		// the last row counts for its ten minutes only
		assertEquals(250 + 500 + 4000 / 6., HeatDemandHistory.energy(data, POWER, Duration.ofMinutes(15),
				START.plusMinutes(70)), DELTA);
		assertEquals(0, HeatDemandHistory.energy(data, HEAT, Duration.ofMinutes(15), START.plusMinutes(70)), DELTA);
	}
}
