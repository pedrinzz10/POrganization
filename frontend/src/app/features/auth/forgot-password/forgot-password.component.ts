import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';

// Sempre a mesma resposta: a tela não revela se o e-mail tem conta
const MENSAGEM = 'Se houver uma conta com este e-mail, enviamos um link.';

@Component({
  selector: 'app-forgot-password',
  imports: [ReactiveFormsModule, RouterLink, MatCardModule, MatFormFieldModule, MatInputModule, MatButtonModule],
  styleUrl: '../auth.scss',
  template: `
    <main class="auth">
      <mat-card appearance="outlined" class="auth__card">
        <mat-card-header>
          <mat-card-title>Esqueci minha senha</mat-card-title>
        </mat-card-header>

        <mat-card-content>
          @if (sent()) {
            <p class="auth__info" role="status">{{ mensagem }}</p>
          } @else {
            <form [formGroup]="form" (ngSubmit)="submit()" class="auth__form">
              <p class="auth__info">Informe o e-mail da conta e enviaremos um link para criar uma senha nova.</p>
              <mat-form-field>
                <mat-label>E-mail</mat-label>
                <input matInput type="email" formControlName="email" autocomplete="email" required />
                @if (form.controls.email.invalid) {
                  <mat-error>Digite um e-mail válido.</mat-error>
                }
              </mat-form-field>

              <button mat-flat-button type="submit" [disabled]="form.invalid || loading()">
                {{ loading() ? 'Enviando...' : 'Enviar link' }}
              </button>
            </form>
          }
        </mat-card-content>

        <mat-card-actions>
          <a mat-button routerLink="/login">Voltar para o login</a>
        </mat-card-actions>
      </mat-card>
    </main>
  `,
})
export class ForgotPasswordComponent {
  private readonly auth = inject(AuthService);

  readonly form = inject(FormBuilder).nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
  });

  readonly mensagem = MENSAGEM;
  readonly loading = signal(false);
  readonly sent = signal(false);

  async submit(): Promise<void> {
    if (this.form.invalid || this.loading()) {
      return;
    }
    this.loading.set(true);
    try {
      await this.auth.forgotPassword(this.form.getRawValue().email);
    } catch {
      // Erro da API ou de rede também mostra a mensagem genérica (não revela nada)
    } finally {
      this.loading.set(false);
      this.sent.set(true);
    }
  }
}
