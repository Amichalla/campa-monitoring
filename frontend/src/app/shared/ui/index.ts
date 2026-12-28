/** Public API of the shared design-system library. Import from 'shared/ui'. */
export * from './base/value-accessor.base';
export * from './base/ui-option';
export * from './input/ui-input.component';
export * from './select/ui-select.component';
export * from './multiselect/ui-multiselect.component';
export * from './textarea/ui-textarea.component';
export * from './checkbox/ui-checkbox.component';
export * from './radio-group/ui-radio-group.component';
export * from './toggle/ui-toggle.component';
export * from './file-upload/ui-file-upload.component';
export * from './button/ui-button.component';
export * from './panel/ui-panel.component';
export * from './stat-card/ui-stat-card.component';
export * from './page-banner/ui-page-banner.component';
export * from './hero-carousel/ui-hero-carousel.component';
export * from './status-pill/ui-status-pill.component';
export * from './empty-state/ui-empty-state.component';
export * from './modal/ui-modal.component';

import { UiInputComponent } from './input/ui-input.component';
import { UiSelectComponent } from './select/ui-select.component';
import { UiMultiselectComponent } from './multiselect/ui-multiselect.component';
import { UiTextareaComponent } from './textarea/ui-textarea.component';
import { UiCheckboxComponent } from './checkbox/ui-checkbox.component';
import { UiRadioGroupComponent } from './radio-group/ui-radio-group.component';
import { UiToggleComponent } from './toggle/ui-toggle.component';
import { UiFileUploadComponent } from './file-upload/ui-file-upload.component';
import { UiButtonComponent } from './button/ui-button.component';
import { UiPanelComponent } from './panel/ui-panel.component';
import { UiStatCardComponent } from './stat-card/ui-stat-card.component';
import { UiPageBannerComponent } from './page-banner/ui-page-banner.component';
import { UiHeroCarouselComponent } from './hero-carousel/ui-hero-carousel.component';
import { UiStatusPillComponent } from './status-pill/ui-status-pill.component';
import { UiEmptyStateComponent } from './empty-state/ui-empty-state.component';
import { UiModalComponent } from './modal/ui-modal.component';

/** Convenience bundle: `imports: [...UI_FORM_CONTROLS]`. */
export const UI_FORM_CONTROLS = [
  UiInputComponent, UiSelectComponent, UiMultiselectComponent, UiTextareaComponent, UiCheckboxComponent,
  UiRadioGroupComponent, UiToggleComponent, UiFileUploadComponent, UiButtonComponent,
] as const;

export const UI_LAYOUT = [
  UiPanelComponent, UiStatCardComponent, UiPageBannerComponent, UiHeroCarouselComponent, UiStatusPillComponent, UiEmptyStateComponent, UiModalComponent,
] as const;
