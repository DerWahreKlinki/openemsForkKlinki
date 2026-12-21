import { formatNumber } from "@angular/common";
import { ChangeDetectionStrategy, Component } from "@angular/core";
import { AbstractFlatWidget } from "src/app/shared/components/flat/abstract-flat-widget";
import { ChannelAddress, CurrentData } from "src/app/shared/shared";
import { Language } from "src/app/shared/type/language";

/**
 * Live widget of a Controller.HeatPump.KValue (fork): which heat source is cheaper right now, heat pump or gas boiler.
 *
 * <p>
 * Shows what OpenEMS calculates and - if the controller names a "Heat Pump Monitor" and a meter - next to it what the
 * heating system really does.
 */
@Component({
    selector: "heatpump-kvalue",
    templateUrl: "./flat.html",
    changeDetection: ChangeDetectionStrategy.Eager,
    standalone: false,
})
export class HeatPumpKValueComponent extends AbstractFlatWidget {

    private static readonly PROPERTY_METER_ID = "meter.id";
    private static readonly PROPERTY_MONITOR_ID = "monitor.id";
    /** Below this electric power [W] a measured COP is meaningless. */
    private static readonly MIN_POWER_FOR_COP = 300;
    private static readonly CHANNELS = ["KValue", "HeatPumpFavoured", "Cop", "OutsideTemperature", "ElectricityPrice", "BreakEvenPrice"];
    private static readonly MONITOR_CHANNELS = [
        "LogoKValue", "LogoCop", "OutsideTemperature", "FlowTemperatureSetpoint", "FlowTemperature", "ReturnTemperature",
        "StorageTemperatureTop", "StorageTemperatureBottom", "HeatPumpActive", "GasActive", "HeatOutput", "ElectricPower",
        "DataOutdated",
    ];

    // calculated by OpenEMS
    protected cheaperSource: string = "-";
    protected kValue: string = "-";
    protected cop: string = "-";
    protected temperature: string = "-";
    protected price: string = "-";
    protected breakEvenPrice: string = "-";

    /** Meter of the heat pump; null if none is configured. */
    protected meterId: string | null = null;
    protected activePower: number | null = null;

    /** Monitor of the heating system; null if none is configured. */
    protected monitorId: string | null = null;
    protected outdated: boolean = false;
    protected runningSource: string = "-";
    protected logoKValue: string = "-";
    protected logoCop: string = "-";
    protected logoTemperature: string = "-";
    protected flowSetpoint: string = "-";
    protected flowAndReturn: string = "-";
    protected storage: string = "-";
    protected heatOutput: number | null = null;
    protected measuredCop: string = "-";

    protected override getChannelAddresses(): ChannelAddress[] {
        const componentId = this.componentId;
        if (componentId == null) {
            return [];
        }
        const addresses = HeatPumpKValueComponent.CHANNELS.map(channel => new ChannelAddress(componentId, channel));

        this.meterId = this.getConfiguredComponentId(HeatPumpKValueComponent.PROPERTY_METER_ID);
        if (this.meterId != null) {
            addresses.push(new ChannelAddress(this.meterId, "ActivePower"));
        }

        const monitorId = this.getConfiguredComponentId(HeatPumpKValueComponent.PROPERTY_MONITOR_ID);
        this.monitorId = monitorId;
        if (monitorId != null) {
            addresses.push(...HeatPumpKValueComponent.MONITOR_CHANNELS.map(channel => new ChannelAddress(monitorId, channel)));
        }
        return addresses;
    }

    protected override onCurrentData(currentData: CurrentData): void {
        const componentId = this.componentId;
        if (componentId == null) {
            return;
        }
        const read = (address: string): number | null => {
            const value = currentData.allComponents[address];
            return typeof value === "number" ? value : null;
        };
        const locale = (Language.getByKey(localStorage.LANGUAGE) ?? Language.DEFAULT).i18nLocaleKey;
        const format = (value: number | null, digits: string, unit: string = ""): string =>
            value == null ? "-" : formatNumber(value, locale, digits) + unit;
        // prices arrive in Currency/MWh, i.e. 0.1 ct/kWh
        const toCent = (value: number | null): number | null => value == null ? null : value / 10;

        const favoured = read(componentId + "/HeatPumpFavoured");
        this.cheaperSource = favoured == null
            ? "-"
            : this.translate.instant(favoured === 1 ? "HEATPUMP_KVALUE.HEAT_PUMP" : "HEATPUMP_KVALUE.GAS");
        this.kValue = format(read(componentId + "/KValue"), "1.0-0");
        this.cop = format(read(componentId + "/Cop"), "1.2-2");
        this.temperature = format(read(componentId + "/OutsideTemperature"), "1.1-1", " °C");
        this.price = format(toCent(read(componentId + "/ElectricityPrice")), "1.1-1", " ct/kWh");
        this.breakEvenPrice = format(toCent(read(componentId + "/BreakEvenPrice")), "1.1-1", " ct/kWh");

        this.activePower = this.meterId == null ? null : read(this.meterId + "/ActivePower");

        const monitorId = this.monitorId;
        if (monitorId == null) {
            return;
        }
        const pair = (first: number | null, second: number | null): string =>
            first == null && second == null ? "-" : format(first, "1.1-1") + " / " + format(second, "1.1-1", " °C");

        this.outdated = read(monitorId + "/DataOutdated") === 1;
        this.runningSource = this.getRunningSource(read(monitorId + "/HeatPumpActive"), read(monitorId + "/GasActive"));
        this.logoKValue = format(read(monitorId + "/LogoKValue"), "1.0-0");
        this.logoCop = format(read(monitorId + "/LogoCop"), "1.2-2");
        this.logoTemperature = format(read(monitorId + "/OutsideTemperature"), "1.1-1", " °C");
        this.flowSetpoint = format(read(monitorId + "/FlowTemperatureSetpoint"), "1.1-1", " °C");
        this.flowAndReturn = pair(read(monitorId + "/FlowTemperature"), read(monitorId + "/ReturnTemperature"));
        this.storage = pair(read(monitorId + "/StorageTemperatureTop"), read(monitorId + "/StorageTemperatureBottom"));

        // measured COP: heat output over the power of the meter, or of the heat pump's own figure if there is no meter
        this.heatOutput = read(monitorId + "/HeatOutput");
        const power = this.meterId != null ? this.activePower : read(monitorId + "/ElectricPower");
        this.measuredCop = this.heatOutput != null && power != null && power >= HeatPumpKValueComponent.MIN_POWER_FOR_COP
            ? format(this.heatOutput / power, "1.1-1")
            : "-";
    }

    private getRunningSource(heatPumpActive: number | null, gasActive: number | null): string {
        if (heatPumpActive == null || gasActive == null) {
            return "-";
        }
        if (heatPumpActive === 1 && gasActive === 1) {
            return this.translate.instant("HEATPUMP_KVALUE.HEAT_PUMP_AND_GAS");
        }
        if (heatPumpActive === 1) {
            return this.translate.instant("HEATPUMP_KVALUE.HEAT_PUMP");
        }
        return this.translate.instant(gasActive === 1 ? "HEATPUMP_KVALUE.GAS" : "HEATPUMP_KVALUE.NOTHING");
    }

    /**
     * Gets the ID of a Component that is named in the configuration of this controller.
     *
     * @param property the name of the property that holds the Component-ID
     * @returns the Component-ID; null if the property is empty or the Component does not exist
     */
    private getConfiguredComponentId(property: string): string | null {
        const id = this.component?.properties?.[property];
        if (typeof id !== "string" || id.length === 0) {
            return null;
        }
        return this.config?.components[id] != null ? id : null;
    }
}
