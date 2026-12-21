import { NgModule } from "@angular/core";
import { TranslateService } from "@ngx-translate/core";
import { SharedModule } from "src/app/shared/shared.module";
import { Language } from "src/app/shared/type/language";
import { HeatPumpKValueComponent } from "./flat/flat";
import de from "./shared/i18n/de.json";
import en from "./shared/i18n/en.json";

/**
 * Fork (klinki): widget "Wärmepumpe oder Gas" for a Controller.HeatPump.KValue component.
 */
@NgModule({
    imports: [
        SharedModule,
    ],
    declarations: [
        HeatPumpKValueComponent,
    ],
    exports: [HeatPumpKValueComponent],
})
export class HeatPumpKValueModule {
    constructor(private translate: TranslateService) {
        Language.normalizeAdditionalTranslationFiles({
            de: de,
            en: en,
        } as any).then((translations) => {
            for (const { lang, translation, shouldMerge } of translations) {
                translate.setTranslation(lang, translation, shouldMerge);
            }
        });
    }
}
