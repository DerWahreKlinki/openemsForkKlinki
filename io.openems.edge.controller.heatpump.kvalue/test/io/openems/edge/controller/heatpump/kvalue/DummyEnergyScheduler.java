package io.openems.edge.controller.heatpump.kvalue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

import com.google.common.collect.ImmutableList;

import io.openems.common.jsonrpc.type.ScheduleUpdate;
import io.openems.common.jsonrpc.type.ScheduleUpdate.OptimizationStatus;
import io.openems.common.jsonrpc.type.ScheduleUpdate.Period;
import io.openems.common.jsonrpc.type.ScheduleUpdate.PeriodType;
import io.openems.common.jsonrpc.type.ScheduleUpdate.SumData;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.common.test.AbstractDummyOpenemsComponent;

/**
 * Stands in for the energy optimizer: hands its schedule to whoever subscribes.
 */
public class DummyEnergyScheduler extends AbstractDummyOpenemsComponent<DummyEnergyScheduler>
		implements io.openems.edge.energy.api.EnergyScheduler, OpenemsComponent {

	private final List<Consumer<ScheduleUpdate>> consumers = new ArrayList<>();
	private ScheduleUpdate schedule = new ScheduleUpdate(OptimizationStatus.INACTIVE, null, null, ImmutableList.of());

	public DummyEnergyScheduler() {
		super(io.openems.edge.energy.api.EnergyScheduler.SINGLETON_COMPONENT_ID, //
				OpenemsComponent.ChannelId.values(), //
				io.openems.edge.energy.api.EnergyScheduler.ChannelId.values() //
		);
	}

	/**
	 * Publishes a schedule with the given planned SoC.
	 *
	 * @param history    a quarter-hour of the past, to be ignored; may be null
	 * @param plannedSoc the planned SoC [%] by start of the quarter-hour
	 * @return myself
	 */
	public DummyEnergyScheduler withPlannedSoc(Instant history, Map<Instant, Integer> plannedSoc) {
		final var periods = ImmutableList.<Period>builder();
		if (history != null) {
			periods.add(new Period(history, PeriodType.HISTORY, sumData(99), ImmutableList.of()));
		}
		new TreeMap<>(plannedSoc).forEach((time, soc) -> periods
				.add(new Period(time, PeriodType.PREDICTION, sumData(soc), ImmutableList.of())));
		this.schedule = new ScheduleUpdate(OptimizationStatus.OPTIMIZED, Instant.EPOCH, "test", periods.build());
		List.copyOf(this.consumers).forEach(consumer -> consumer.accept(this.schedule));
		return this;
	}

	private static SumData sumData(Integer soc) {
		return new SumData(null, null, null, null, null, null, soc, null);
	}

	/**
	 * Gets the number of subscribers.
	 *
	 * @return the number
	 */
	public int subscribers() {
		return this.consumers.size();
	}

	@Override
	public void subscribeSchedule(Consumer<ScheduleUpdate> consumer) {
		this.consumers.add(consumer);
		consumer.accept(this.schedule);
	}

	@Override
	public void unsubscribeSchedule(Consumer<ScheduleUpdate> consumer) {
		this.consumers.remove(consumer);
	}

	@Override
	protected DummyEnergyScheduler self() {
		return this;
	}
}
