import { Component, input } from '@angular/core';
import { IconComponent } from '../../components/icon/icon.component';

/**
 * Section panel from the design ("Package Status and Reports", "Resources"):
 * tinted header strip with icon + title, optional actions, padded body.
 *
 * <app-ui-panel icon="file-text" heading="Package Status and Reports">
 *   <button panelActions ...>Export</button>
 *   ...body...
 * </app-ui-panel>
 */
@Component({
  selector: 'app-ui-panel',
  imports: [IconComponent],
  templateUrl: './ui-panel.component.html',
  styleUrl: './ui-panel.component.scss',
})
export class UiPanelComponent {
  readonly heading = input<string>('');
  readonly subtitle = input<string>('');
  readonly icon = input<string | null>(null);
  /** Remove body padding (tables that should touch the edges). */
  readonly flush = input(false);
}
