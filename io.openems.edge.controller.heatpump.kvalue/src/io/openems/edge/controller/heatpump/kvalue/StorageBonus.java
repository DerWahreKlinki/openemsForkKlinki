package io.openems.edge.controller.heatpump.kvalue;

/**
 * What the batteries add to the K-value.
 *
 * <p>
 * The K-value at the grid price says whether the heat pump pays off with
 * electricity from the grid. A charged battery may feed the heat pump as well,
 * so the K-value gets a bonus that rises with the usable SoC: a rule of thumb,
 * because nobody knows how much of the battery the house will still need.
 *
 * <p>
 * Usable is the SoC within the window that the charge/discharge limiters leave
 * to normal operation: 0 % at its lower end, 100 % at its upper end.
 *
 * <p>
 * A reserve stays for the house: only the SoC above it counts, at and below it
 * the K-value at the grid price decides alone.
 */
public final class StorageBonus {

	/**
	 * The part of the batteries that normal operation may use.
	 *
	 * @param lower the lower end [% of the capacity]
	 * @param upper the upper end [% of the capacity]
	 */
	public record Window(double lower, double upper) {

		/** Without a limiter the whole battery is usable. */
		public static final Window FULL = new Window(0, 100);

		/**
		 * Builds the window from the energies of a limiter.
		 *
		 * @param capacity  the capacity of the batteries [Wh]; null if unknown
		 * @param minEnergy the lower end of the window [Wh]; null if unknown
		 * @param maxEnergy the upper end of the window [Wh]; null if unknown
		 * @return the {@link Window}; {@link #FULL} if a value is missing or the
		 *         window is empty
		 */
		public static Window of(Integer capacity, Integer minEnergy, Integer maxEnergy) {
			if (capacity == null || minEnergy == null || maxEnergy == null || capacity <= 0
					|| maxEnergy <= minEnergy) {
				return FULL;
			}
			return new Window(100. * minEnergy / capacity, 100. * maxEnergy / capacity);
		}

		/**
		 * Calculates the usable SoC.
		 *
		 * @param soc the SoC of the batteries [%]; null if unknown
		 * @return the SoC within the window [%], 0..100; null if the SoC is unknown
		 */
		public Double usable(Number soc) {
			if (soc == null) {
				return null;
			}
			final var width = this.upper - this.lower;
			if (width <= 0) {
				return Math.max(0, Math.min(100, soc.doubleValue()));
			}
			return Math.max(0, Math.min(100, 100 * (soc.doubleValue() - this.lower) / width));
		}
	}

	private StorageBonus() {
	}

	/**
	 * Calculates the bonus.
	 *
	 * @param usableSoc the usable SoC of the batteries [%]; null if unknown
	 * @param factor    K-value points per percent of usable SoC
	 * @return the bonus [K-value points], never negative; 0 if the SoC is unknown
	 */
	public static int points(Double usableSoc, double factor) {
		return points(usableSoc, 0, factor);
	}

	/**
	 * Calculates the bonus with a reserve that stays for the house.
	 *
	 * @param usableSoc the usable SoC of the batteries [%]; null if unknown
	 * @param reserve   the usable SoC that stays for the house [%]; only the SoC
	 *                  above it counts
	 * @param factor    K-value points per percent of usable SoC above the reserve
	 * @return the bonus [K-value points], never negative; 0 if the SoC is unknown
	 */
	public static int points(Double usableSoc, double reserve, double factor) {
		if (usableSoc == null || factor <= 0) {
			return 0;
		}
		final var soc = Math.max(0, Math.min(100, usableSoc));
		return (int) Math.round(Math.max(0, soc - Math.max(0, reserve)) * factor);
	}

	/**
	 * Adds the bonus to a K-value.
	 *
	 * @param kValue the K-value at the grid price
	 * @param bonus  the bonus [K-value points]
	 * @return the K-value, limited to {@link KValueCalculator#MIN_K_VALUE}..{@link KValueCalculator#MAX_K_VALUE}
	 */
	public static int apply(int kValue, int bonus) {
		return Math.max(KValueCalculator.MIN_K_VALUE, Math.min(KValueCalculator.MAX_K_VALUE, kValue + bonus));
	}
}
