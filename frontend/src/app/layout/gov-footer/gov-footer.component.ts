import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { CHRONICLE_URL } from '../../core/config/app-links';

@Component({
  selector: 'app-gov-footer',
  imports: [RouterLink, IconComponent],
  templateUrl: './gov-footer.component.html',
  styleUrl: './gov-footer.component.scss',
})
export class GovFooterComponent {
  year = new Date().getFullYear();
  readonly chronicleUrl = CHRONICLE_URL;
}
