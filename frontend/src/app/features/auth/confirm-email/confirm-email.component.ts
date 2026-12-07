import { Component, input } from '@angular/core';

@Component({
  selector: 'app-confirm-email',
  template: '',
})
export class ConfirmEmailComponent {
  readonly token = input<string | undefined>();
}
