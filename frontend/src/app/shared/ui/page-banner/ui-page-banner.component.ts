import { Component, input } from '@angular/core';
import { IconComponent } from '../../components/icon/icon.component';

/**
 * Light-green title band at the top of every page in the design:
 * "▮▮▮ National Authority Dashboard — Overview of CAMPA Monitoring & Evaluation".
 */
@Component({
  selector: 'app-ui-page-banner',
  imports: [IconComponent],
  templateUrl: './ui-page-banner.component.html',
  styleUrl: './ui-page-banner.component.scss',
})
export class UiPageBannerComponent {
  readonly heading = input.required<string>();
  readonly subtitle = input<string>('');
  readonly icon = input<string>('bars');
}
