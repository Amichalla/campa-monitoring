import { Component, input } from '@angular/core';
import { IconComponent } from '../../components/icon/icon.component';

/** Friendly empty / no-data state with optional call to action (projected). */
@Component({
  selector: 'app-ui-empty-state',
  imports: [IconComponent],
  templateUrl: './ui-empty-state.component.html',
  styleUrl: './ui-empty-state.component.scss',
})
export class UiEmptyStateComponent {
  readonly icon = input<string>('folder');
  readonly heading = input<string>('Nothing here yet');
  readonly message = input<string>('');
}
