package io.openems.edge.controller.heatpump.kvalue;

import io.openems.common.channel.Unit;
import io.openems.common.types.OpenemsType;
import io.openems.edge.common.channel.Doc;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.common.test.AbstractDummyOpenemsComponent;

/**
 * Stands in for the meter of the heat pump: the controller reads its power by
 * channel name.
 */
public class DummyHeatPumpMeter extends AbstractDummyOpenemsComponent<DummyHeatPumpMeter>
		implements OpenemsComponent {

	public enum ChannelId implements io.openems.edge.common.channel.ChannelId {
		ACTIVE_POWER(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.WATT)), //
		;

		private final Doc doc;

		private ChannelId(Doc doc) {
			this.doc = doc;
		}

		@Override
		public Doc doc() {
			return this.doc;
		}
	}

	public DummyHeatPumpMeter(String id) {
		super(id, //
				OpenemsComponent.ChannelId.values(), //
				ChannelId.values() //
		);
	}

	@Override
	protected DummyHeatPumpMeter self() {
		return this;
	}
}
