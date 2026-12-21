import { formatNumber } from "@angular/common";
import { ChangeDetectionStrategy, Component } from "@angular/core";
import { AbstractFlatWidget } from "src/app/shared/components/flat/abstract-flat-widget";
import { ChannelAddress, CurrentData } from "src/app/shared/shared";
import { Language } from "src/app/shared/type/language";

/**
 * Live widget of a Controller.HeatPump.KValue (fork): which heat source the K-value favours right now, heat pump or gas
 * boiler.
 *
 * <p>
 * Shows what OpenEMS calculates and - if the controller names a "Heat Pump Monitor" and a meter - next to it what the
 * heating system really does. Below that the forecast: what the heat pump is expected to take, next to what it took.
 *
 * <p>
 * The K-value is the one at the grid price plus the bonus of the batteries. The K-value at the price of the electricity
 * by its source is shown for comparison.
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
    private static readonly PROPERTY_LIMITER_ID = "limiter.id";
    private static readonly PROPERTY_STORAGE_RESERVE = "storageReserve";
    /** Below this electric power [W] a measured COP is meaningless. */
    private static readonly MIN_POWER_FOR_COP = 300;
    private static readonly CHANNELS = [
        "KValue", "HeatPumpFavoured", "Cop", "OutsideTemperature", "ElectricityPrice", "BreakEvenPrice",
        "SurplusShare", "StorageShare", "GridShare",
        "GridKValue", "UsableSoc", "StorageBonus", "SourceKValue",
        // forecast
        "HeatDemand", "HeatDemandFactor", "PredictedPower", "ConsumedEnergyToday", "PredictedEnergySoFar",
        "PredictedEnergyToday", "PredictedEnergyTomorrow", "FavouredFrom", "FavouredUntil",
    ];
    private static readonly GRID_PRICE = new ChannelAddress("_sum", "GridBuyPrice");
    private static readonly MONITOR_CHANNELS = [
        "LogoKValue", "LogoCop", "OutsideTemperature", "FlowTemperatureSetpoint", "FlowTemperature", "ReturnTemperature",
        "StorageTemperatureTop", "StorageTemperatureBottom", "HeatPumpActive", "GasActive", "HeatOutput", "ElectricPower",
        "DataOutdated", "GasHeatOutput", "TotalHeatOutput",
    ];

    // calculated by OpenEMS
    protected cheaperSource: string = "-";
    /** The K-value that decides: at the grid price, plus the bonus of the batteries. */
    protected kValue: string = "-";
    protected gridKValue: string = "-";
    /** What the batteries add, e.g. "+27"; null without batteries. */
    protected storageBonus: string | null = null;
    /** The name of that line; it holds the SoC that counts, e.g. "Battery 62 %". */
    protected storageBonusName: string = "";
    /** The SoC that stays for the house, e.g. "40 %"; null without a reserve. */
    protected storageReserve: string | null = null;
    protected cop: string = "-";
    protected temperature: string = "-";
    /** For comparison: price of the electricity the heat pump gets (or would get), valued by where it comes from. */
    protected price: string = "-";
    /** For comparison: the K-value at that price. */
    protected sourceKValue: string = "-";
    /** Where that electricity comes from, e.g. "Battery 88 %, Grid 12 %". */
    protected sources: string = "-";
    protected gridPrice: string = "-";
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
    /** Heat of the gas boiler, from its burner modulation; null with a monitor that does not know it. */
    protected gasHeatOutput: number | null = null;
    /** Heat of heat pump and gas boiler together. */
    protected totalHeatOutput: number | null = null;

    // Forecast, with the SoC the energy optimizer plans. False with an Edge that does not calculate it.
    protected hasForecast: boolean = false;
    /** The next time with a K-value of 100 or above, e.g. "now until 12:00". */
    protected favouredWindow: string = "-";
    protected predictedPower: number | null = null;
    protected heatDemand: number | null = null;
    /** How the heat the house took during the last days compares to the heat demand line. */
    protected heatDemandFactor: string = "-";
    protected consumedToday: string = "-";
    protected predictedSoFar: string = "-";
    protected predictedToday: string = "-";
    protected predictedTomorrow: string = "-";

    protected override getChannelAddresses(): ChannelAddress[] {
        const componentId = this.componentId;
        if (componentId == null) {
            return [];
        }
        const addresses = HeatPumpKValueComponent.CHANNELS.map(channel => new ChannelAddress(componentId, channel));
        addresses.push(HeatPumpKValueComponent.GRID_PRICE);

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
        const gridKValue = read(componentId + "/GridKValue");
        this.gridKValue = format(gridKValue, "1.0-0");
        const bonus = read(componentId + "/StorageBonus");
        this.storageBonus = bonus == null ? null : "+" + format(bonus, "1.0-0");
        // with a limiter the SoC within its window counts, without one the SoC of the system
        const net = this.getConfiguredComponentId(HeatPumpKValueComponent.PROPERTY_LIMITER_ID) != null;
        this.storageBonusName = this.translate.instant(net ? "HEATPUMP_KVALUE.STORAGE_BONUS_NET" : "HEATPUMP_KVALUE.STORAGE_BONUS",
            { soc: format(read(componentId + "/UsableSoc"), "1.0-0") });
        const reserve = Number(this.component?.properties?.[HeatPumpKValueComponent.PROPERTY_STORAGE_RESERVE]);
        this.storageReserve = bonus != null && Number.isFinite(reserve) && reserve > 0 ? format(reserve, "1.0-0", " %") : null;
        this.sourceKValue = format(read(componentId + "/SourceKValue"), "1.0-0");
        this.cop = format(read(componentId + "/Cop"), "1.2-2");
        this.temperature = format(read(componentId + "/OutsideTemperature"), "1.1-1", " °C");
        this.price = format(toCent(read(componentId + "/ElectricityPrice")), "1.1-1", " ct/kWh");
        this.sources = this.getSources([
            ["HEATPUMP_KVALUE.SOURCE_SURPLUS", read(componentId + "/SurplusShare")],
            ["HEATPUMP_KVALUE.SOURCE_STORAGE", read(componentId + "/StorageShare")],
            ["HEATPUMP_KVALUE.SOURCE_GRID", read(componentId + "/GridShare")],
        ]);
        this.gridPrice = format(toCent(read(HeatPumpKValueComponent.GRID_PRICE.toString())), "1.1-1", " ct/kWh");
        this.breakEvenPrice = format(toCent(read(componentId + "/BreakEvenPrice")), "1.1-1", " ct/kWh");

        this.activePower = this.meterId == null ? null : read(this.meterId + "/ActivePower");

        // forecast
        const toKilo = (value: number | null): number | null => value == null ? null : value / 1000;
        this.heatDemand = read(componentId + "/HeatDemand");
        this.predictedPower = read(componentId + "/PredictedPower");
        this.hasForecast = gridKValue != null || this.heatDemand != null || this.predictedPower != null;
        this.favouredWindow = this.getFavouredWindow(read(componentId + "/FavouredFrom"), read(componentId + "/FavouredUntil"));
        this.heatDemandFactor = this.getHeatDemandFactor(read(componentId + "/HeatDemandFactor"));
        this.consumedToday = format(toKilo(read(componentId + "/ConsumedEnergyToday")), "1.1-1", " kWh");
        this.predictedSoFar = format(toKilo(read(componentId + "/PredictedEnergySoFar")), "1.1-1", " kWh");
        this.predictedToday = format(toKilo(read(componentId + "/PredictedEnergyToday")), "1.1-1", " kWh");
        const tomorrow = read(componentId + "/PredictedEnergyTomorrow");
        this.predictedTomorrow = tomorrow == null
            ? this.translate.instant("HEATPUMP_KVALUE.NO_PRICES_YET")
            : format(toKilo(tomorrow), "1.1-1", " kWh");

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
        this.gasHeatOutput = read(monitorId + "/GasHeatOutput");
        this.totalHeatOutput = read(monitorId + "/TotalHeatOutput");
        const power = this.meterId != null ? this.activePower : read(monitorId + "/ElectricPower");
        this.measuredCop = this.heatOutput != null && power != null && power >= HeatPumpKValueComponent.MIN_POWER_FOR_COP
            ? format(this.heatOutput / power, "1.1-1")
            : "-";
    }

    /**
     * Lists the sources of the electricity that have a share.
     *
     * @param shares the translation key and the share [%] of each source
     * @returns e.g. "Battery 88 %, Grid 12 %"; "-" if no share is known
     */
    private getSources(shares: [string, number | null][]): string {
        const parts = shares
            .filter(([, share]) => share != null && share > 0)
            .map(([key, share]) => this.translate.instant(key) + " " + share + " %");
        return parts.length > 0 ? parts.join(", ") : "-";
    }

    /**
     * Describes the next time during which the K-value is expected to be 100 or above.
     *
     * @param from the start as epoch seconds; in the past if that time has begun
     * @param until the end as epoch seconds
     * @returns e.g. "now until 12:00" or "tomorrow 02:00 until tomorrow 06:00"
     */
    private getFavouredWindow(from: number | null, until: number | null): string {
        if (from == null || until == null) {
            return this.translate.instant("HEATPUMP_KVALUE.FAVOURED_NEVER");
        }
        const untilText = this.formatTime(until, true);
        return from * 1000 <= Date.now()
            ? this.translate.instant("HEATPUMP_KVALUE.FAVOURED_NOW_UNTIL", { until: untilText })
            : this.translate.instant("HEATPUMP_KVALUE.FAVOURED_FROM_UNTIL", { from: this.formatTime(from, false), until: untilText });
    }

    /**
     * Formats a time of today or tomorrow.
     *
     * @param epochSeconds the time as epoch seconds
     * @param isEnd true for the end of a period: midnight then belongs to the day before and reads "24:00"
     * @returns e.g. "12:00" or "tomorrow 06:00"
     */
    private formatTime(epochSeconds: number, isEnd: boolean): string {
        const date = new Date(epochSeconds * 1000);
        const midnight = date.getHours() === 0 && date.getMinutes() === 0;
        const day = new Date(isEnd && midnight ? date.getTime() - 1000 : date.getTime());
        day.setHours(0, 0, 0, 0);
        const today = new Date();
        today.setHours(0, 0, 0, 0);
        const time = isEnd && midnight
            ? "24:00"
            : String(date.getHours()).padStart(2, "0") + ":" + String(date.getMinutes()).padStart(2, "0");
        return day.getTime() > today.getTime()
            ? this.translate.instant("HEATPUMP_KVALUE.TOMORROW") + " " + time
            : time;
    }

    /**
     * Describes the factor between the heat the house took during the last days and the heat demand line.
     *
     * @param factor the factor; null if it is not known (yet)
     * @returns e.g. "20 % above the line"
     */
    private getHeatDemandFactor(factor: number | null): string {
        if (factor == null) {
            return this.translate.instant("HEATPUMP_KVALUE.NO_FACTOR");
        }
        const percent = Math.round((factor - 1) * 100);
        if (percent === 0) {
            return this.translate.instant("HEATPUMP_KVALUE.ON_LINE");
        }
        return this.translate.instant(percent > 0 ? "HEATPUMP_KVALUE.ABOVE_LINE" : "HEATPUMP_KVALUE.BELOW_LINE", { percent: Math.abs(percent) });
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
