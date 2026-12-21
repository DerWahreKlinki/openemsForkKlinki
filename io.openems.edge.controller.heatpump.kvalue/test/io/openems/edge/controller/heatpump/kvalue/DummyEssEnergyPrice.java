package io.openems.edge.controller.heatpump.kvalue;

import io.openems.common.channel.Unit;
import io.openems.common.types.OpenemsType;
import io.openems.edge.common.channel.Doc;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.common.test.AbstractDummyOpenemsComponent;
import io.openems.edge.common.test.DummyComponentContext;

/**
 * Stands in for an "Ess Energy Price" component: the two channels the
 * controller reads, and the ESS-ID in its configuration.
 */
public class DummyEssEnergyPrice extends AbstractDummyOpenemsComponent<DummyEssEnergyPrice>
		implements OpenemsComponent {

	public enum ChannelId implements io.openems.edge.common.channel.ChannelId {
		PRICE(Doc.of(OpenemsType.DOUBLE) //
				.unit(Unit.MONEY_PER_MEGAWATT_HOUR)), //
		STORED_ENERGY(Doc.of(OpenemsType.INTEGER) //
				.unit(Unit.WATT_HOURS)), //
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

	public DummyEssEnergyPrice(String id, String essId) {
		super(id, "", new DummyComponentContext().addProperty("ess.id", essId), //
				OpenemsComponent.ChannelId.values(), //
				ChannelId.values() //
		);
	}

	@Override
	protected DummyEssEnergyPrice self() {
		return this;
	}
}
