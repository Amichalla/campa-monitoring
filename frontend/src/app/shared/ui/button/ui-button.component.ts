import { Component, booleanAttribute, input } from '@angular/core';
import { IconComponent } from '../../components/icon/icon.component';

export type UiButtonVariant = 'primary' | 'outline' | 'ghost' | 'danger' | 'light';

/**
 * Design-system button. Use as an attribute so native semantics (type, form, routerLink) keep working:
 *
 * <button app-ui-button variant="primary" icon="login" [loading]="busy()">Login</button>
 */
@Component({
  selector: 'button[app-ui-button], a[app-ui-button]',
  imports: [IconComponent],
  templateUrl: './ui-button.component.html',
  styleUrl: './ui-button.component.scss',
  host: {
    class: 'ui-btn',
    '[class.primary]': "variant() === 'primary'",
    '[class.outline]': "variant() === 'outline'",
    '[class.ghost]': "variant() === 'ghost'",
    '[class.danger]': "variant() === 'danger'",
    '[class.light]': "variant() === 'light'",
    '[class.sm]': "size() === 'sm'",
    '[class.lg]': "size() === 'lg'",
    '[class.block]': 'block()',
    '[class.loading]': 'loading()',
    '[attr.aria-busy]': 'loading()',
    '[attr.disabled]': 'loading() || null',
  },
})
export class UiButtonComponent {
  readonly variant = input<UiButtonVariant>('outline');
  readonly size = input<'sm' | 'md' | 'lg'>('md');
  readonly icon = input<string | null>(null);
  readonly iconRight = input<string | null>(null);
  readonly loading = input(false, { transform: booleanAttribute });
  readonly block = input(false, { transform: booleanAttribute });
}
