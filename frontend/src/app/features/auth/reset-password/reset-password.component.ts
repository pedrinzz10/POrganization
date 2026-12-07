import { Component, input } from '@angular/core';

@Component({
  selector: 'app-reset-password',
  template: '',
})
export class ResetPasswordComponent {
  readonly token = input<string | undefined>();
}
