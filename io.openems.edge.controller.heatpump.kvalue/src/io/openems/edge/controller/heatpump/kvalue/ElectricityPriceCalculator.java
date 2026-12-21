package io.openems.edge.controller.heatpump.kvalue;

import java.util.List;

/**
 * Values the electricity of the heat pump by where it comes from: PV surplus at
 * the feed-in tariff, electricity from a battery at the price of that battery,
 * the rest at the grid price.
 *
 * <p>
 * The heat pump is taken as the last consumer of the house: it gets the PV
 * power that the rest of the house leaves over, and beyond that whatever feeds
 * the house right now. While it is off, the same question is asked for its
 * typical power, so that the value shows what switching it on would cost.
 */
public final class ElectricityPriceCalculator {

	/** From this power [W] on the heat pump counts as running. */
	public static final int MIN_RUNNING_POWER = 300;

	/**
	 * Below this power [W] the grid or a battery does not count as a source; the
	 * grid meter never rests at exactly zero.
	 */
	public static final int MIN_SOURCE_POWER = 100;

	/**
	 * A battery with the price of its electricity.
	 *
	 * @param dischargePower the battery power [W], positive = discharging; null if
	 *                       unknown
	 * @param price          the price of the electricity taken from the battery
	 *                       [Currency/MWh]; null if unknown
	 * @param storedEnergy   the energy in the battery [Wh]; null if unknown
	 */
	public record Storage(Integer dischargePower, Double price, Integer storedEnergy) {
	}

	/**
	 * The state of the house.
	 *
	 * @param gridPrice      the grid buy price [Currency/MWh]
	 * @param feedInTariff   the value of PV surplus [Currency/MWh]
	 * @param heatPumpPower  the typical electric power of the heat pump [W]
	 * @param measuredPower  the measured electric power of the heat pump [W]; null
	 *                       if unknown
	 * @param production     the production [W]; null if unknown
	 * @param consumption    the consumption of the house, heat pump included [W];
	 *                       null if unknown
	 * @param gridPower      the grid power [W], positive = buying; null if unknown
	 * @param storages       the batteries that have a price
	 */
	public record Input(double gridPrice, double feedInTariff, int heatPumpPower, Integer measuredPower,
			Integer production, Integer consumption, Integer gridPower, List<Storage> storages) {
	}

	/**
	 * The price of the electricity of the heat pump and where it comes from. The
	 * three shares add up to 100.
	 *
	 * @param price        the price [Currency/MWh]
	 * @param surplusShare the share of PV surplus [%]
	 * @param storageShare the share of the batteries [%]
	 * @param gridShare    the share of the grid [%]
	 */
	public record Result(double price, int surplusShare, int storageShare, int gridShare) {
	}

	private ElectricityPriceCalculator() {
	}

	/**
	 * Calculates the price of the electricity of the heat pump.
	 *
	 * @param input the {@link Input}
	 * @return the {@link Result}
	 */
	public static Result calculate(Input input) {
		final var measured = input.measuredPower() == null ? 0 : Math.max(0, input.measuredPower());
		final var running = measured >= MIN_RUNNING_POWER;
		final double power = running ? measured : Math.max(1, input.heatPumpPower());

		// 1. PV surplus: what production leaves over after the rest of the house
		final double surplus = input.production() == null || input.consumption() == null //
				? 0 //
				: Math.max(0, input.production() - input.consumption() + measured);
		final var fromSurplus = Math.min(power, surplus);
		final var rest = power - fromSurplus;

		// 2. the rest comes from the grid or the batteries, as the house is fed now
		final double grid = source(input.gridPower());
		var discharge = 0.;
		var content = 0.;
		for (var storage : input.storages()) {
			discharge += source(storage.dischargePower());
			content += content(storage);
		}
		final double fromGrid;
		if (grid + discharge > 0) {
			fromGrid = rest * grid / (grid + discharge);
		} else {
			// PV feeds the house alone: beyond the surplus the batteries step in, if
			// they hold energy
			fromGrid = content > 0 ? 0 : rest;
		}
		final var fromStorage = rest - fromGrid;

		// 3. which battery: the measured split while the heat pump runs; while it is
		// off the batteries share by their content, because the one that feeds the
		// small load of the house now need not be the one that feeds the heat pump
		final var byPower = discharge > 0 && (running || content <= 0);
		final var weights = byPower ? discharge : content;
		var storagePrice = input.gridPrice();
		if (weights > 0) {
			storagePrice = 0;
			for (var storage : input.storages()) {
				final var weight = byPower ? source(storage.dischargePower()) : content(storage);
				final var price = storage.price() == null ? input.gridPrice() : storage.price();
				storagePrice += price * weight / weights;
			}
		}

		final var price = (fromSurplus * input.feedInTariff() + fromGrid * input.gridPrice()
				+ fromStorage * storagePrice) / power;
		final var surplusShare = (int) Math.round(100 * fromSurplus / power);
		final var storageShare = Math.min(100 - surplusShare, (int) Math.round(100 * fromStorage / power));
		return new Result(price, surplusShare, storageShare, 100 - surplusShare - storageShare);
	}

	private static int source(Integer power) {
		return power == null || power < MIN_SOURCE_POWER ? 0 : power;
	}

	private static int content(Storage storage) {
		return storage.storedEnergy() == null ? 0 : Math.max(0, storage.storedEnergy());
	}
}
