package io.openems.edge.controller.heatpump.kvalue;

import static io.openems.common.jsonrpc.serialization.JsonSerializerUtil.jsonObjectSerializer;
import static io.openems.common.utils.JsonUtils.buildJsonObject;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.function.Supplier;

import com.google.gson.JsonArray;

import io.openems.common.jsonrpc.serialization.JsonElementPath;
import io.openems.common.jsonrpc.serialization.JsonSerializer;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.energy.api.handler.EnergyScheduleHandler;

/**
 * Tells the energy optimizer what the heat pump is expected to take: the
 * energy of the {@link HeatPumpForecast} per quarter-hour, as consumption the
 * optimizer cannot move.
 *
 * <p>
 * Built like the one of the Controller.Evcs.Price. The controller reports only
 * if its configuration says so.
 */
public class EnergyScheduler {

	/** Seconds per quarter-hour. */
	private static final int QUARTER_SECONDS = 15 * 60;

	/**
	 * The optimization context: what the optimizer knows about the heat pump.
	 *
	 * @param start the start of the forecast as epoch seconds; the first
	 *              quarter-hour of wh
	 * @param wh    the expected energy per quarter-hour in [Wh]
	 */
	public record Config(long start, List<Integer> wh) {

		/**
		 * Gets the expected energy for a period.
		 *
		 * @param from the start of the period
		 * @param to   the end of the period, exclusive
		 * @return the energy in [Wh]; 0 outside of the forecast
		 */
		public int energyBetween(ZonedDateTime from, ZonedDateTime to) {
			if (this.wh == null || this.wh.isEmpty()) {
				return 0;
			}
			var result = 0;
			for (var t = from.toEpochSecond(); t < to.toEpochSecond(); t += QUARTER_SECONDS) {
				final var index = Math.floorDiv(t - this.start, QUARTER_SECONDS);
				if (index >= 0 && index < this.wh.size()) {
					final var wh = this.wh.get((int) index);
					result += wh == null ? 0 : wh;
				}
			}
			return result;
		}

		/**
		 * Returns a {@link JsonSerializer} for {@link Config}.
		 *
		 * @return the serializer
		 */
		public static JsonSerializer<Config> serializer() {
			return jsonObjectSerializer(Config.class, json -> {
				return new Config(//
						json.getLong("start"), //
						json.getList("wh", JsonElementPath::getAsInt));
			}, obj -> {
				final var wh = new JsonArray();
				for (var value : obj.wh()) {
					wh.add(value);
				}
				return buildJsonObject() //
						.addProperty("start", obj.start()) //
						.add("wh", wh) //
						.build();
			});
		}
	}

	/**
	 * Builds the {@link EnergyScheduleHandler}.
	 *
	 * @param parent         the parent {@link OpenemsComponent}
	 * @param configSupplier supplier for {@link Config}; null while there is no
	 *                       forecast
	 * @return the handler
	 */
	public static EnergyScheduleHandler.WithOnlyOneMode buildEnergyScheduleHandler(OpenemsComponent parent,
			Supplier<Config> configSupplier) {
		return EnergyScheduleHandler.WithOnlyOneMode.<Config, Void>create(parent) //
				.setSerializer(Config.serializer(), configSupplier) //
				.setOptimizationContext(goc -> configSupplier.get()) //
				.setSimulator((id, period, gsc, coc, csc, ef, fitness) -> {
					if (coc == null) {
						return;
					}
					final var energy = coc.energyBetween(period.time(), period.time().plus(period.duration().duration));
					if (energy > 0) {
						ef.addManagedConsumption(id, energy);
					}
				}) //
				.build();
	}
}
