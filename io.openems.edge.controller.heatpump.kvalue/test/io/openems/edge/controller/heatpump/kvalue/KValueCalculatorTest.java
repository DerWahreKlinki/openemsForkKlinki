package io.openems.edge.controller.heatpump.kvalue;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import io.openems.edge.controller.heatpump.kvalue.KValueCalculator.Params;

public class KValueCalculatorTest {

	private static final double DELTA = 1e-9;

	// The line of the heating PLC: COP x 100 = 120 + 14 x (temperature + 7)
	private static final Params PLC = new Params(13.0, -7.0, 1.2, 10.0, 3.58, 0.0);
	private static final Params PLC_WITH_SOC = new Params(13.0, -7.0, 1.2, 10.0, 3.58, 0.025);

	@Test
	void copIsTheLineThroughBothPoints() {
		assertEquals(1.2, KValueCalculator.cop(PLC, -7), DELTA);
		assertEquals(3.58, KValueCalculator.cop(PLC, 10), DELTA);
		assertEquals(2.18, KValueCalculator.cop(PLC, 0), DELTA);
		// continued beyond both points, like the PLC does
		assertEquals(3.86, KValueCalculator.cop(PLC, 12), DELTA);
		assertEquals(-0.62, KValueCalculator.cop(PLC, -20), DELTA);
	}

	@Test
	void copWithIdenticalTemperaturesIsTheFirstPoint() {
		var params = new Params(13.0, 5.0, 2.5, 5.0, 4.0, 0.0);
		assertEquals(2.5, KValueCalculator.cop(params, -10), DELTA);
		assertEquals(2.5, KValueCalculator.cop(params, 20), DELTA);
	}

	@Test
	void breakEvenPriceIsGasPriceTimesCop() {
		// 0 °C: COP 2.18 -> 28.34 ct/kWh
		assertEquals(283.4, KValueCalculator.breakEvenPrice(PLC, 2.18), DELTA);
		assertEquals(0, KValueCalculator.breakEvenPrice(PLC, -0.62), DELTA);
	}

	@Test
	void kValueMatchesThePlc() {
		// Observed on 2026-12-18: COP 3.86, 41.33 ct/kWh, SoC 57 % -> the PLC showed 123
		assertEquals(121, KValueCalculator.kValue(PLC, 3.86, 413.3, 57));
		assertEquals(123, KValueCalculator.kValue(PLC_WITH_SOC, 3.86, 413.3, 57));
		// unknown SoC: no bonus
		assertEquals(121, KValueCalculator.kValue(PLC_WITH_SOC, 3.86, 413.3, null));
	}

	@Test
	void kValueIsExactly100AtTheBreakEvenPrice() {
		assertEquals(100, KValueCalculator.kValue(PLC, 2.18, 283.4, null));
		assertEquals(99, KValueCalculator.kValue(PLC, 2.18, 287.0, null));
		assertEquals(101, KValueCalculator.kValue(PLC, 2.18, 280.0, null));
	}

	@Test
	void kValueIsLimited() {
		assertEquals(KValueCalculator.MAX_K_VALUE, KValueCalculator.kValue(PLC, 3.58, 0, null));
		assertEquals(KValueCalculator.MAX_K_VALUE, KValueCalculator.kValue(PLC, 3.58, -50, null));
		assertEquals(KValueCalculator.MAX_K_VALUE, KValueCalculator.kValue(PLC, 3.58, 1, null));
		assertEquals(KValueCalculator.MIN_K_VALUE, KValueCalculator.kValue(PLC, -0.62, 300, 100));
		assertEquals(KValueCalculator.MIN_K_VALUE, KValueCalculator.kValue(PLC, -0.62, 0, null));
	}
}
