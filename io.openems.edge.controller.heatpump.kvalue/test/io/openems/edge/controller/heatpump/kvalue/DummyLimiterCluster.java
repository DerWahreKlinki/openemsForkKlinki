package io.openems.edge.controller.heatpump.kvalue;

import io.openems.common.channel.Unit;
import io.openems.common.types.OpenemsType;
import io.openems.edge.common.channel.Doc;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.common.test.AbstractDummyOpenemsComponent;

/**
 * Stands in for a "Controller Ess Charge/Discharge Limiter Cluster": its SoC
 * window and the SoC within it, the channels the controller reads.
 */
public class DummyLimiterCluster extends AbstractDummyOpenemsComponent<DummyLimiterCluster>
		implements OpenemsComponent {

	public enum ChannelId implements io.openems.edge.common.channel.ChannelId {
		MIN_ENERGY(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.WATT_HOURS)), //
		MAX_ENERGY(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.WATT_HOURS)), //
		NET_SOC(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.PERCENT)), //
		DISCHARGE_POWER_ALLOWED(Doc.of(OpenemsType.INTEGER) //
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

	public DummyLimiterCluster(String id) {
		super(id, //
				OpenemsComponent.ChannelId.values(), //
				ChannelId.values() //
		);
	}

	@Override
	protected DummyLimiterCluster self() {
		return this;
	}
}
