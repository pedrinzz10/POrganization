import { Component, inject, input, OnInit, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';
import { limparTokenDaUrl } from '../limpar-token';

type Estado = 'confirmando' | 'confirmado' | 'invalido';

@Component({
  selector: 'app-confirm-email',
  imports: [ReactiveFormsModule, RouterLink, MatCardModule, MatFormFieldModule, MatInputModule, MatButtonModule],
  styleUrl: '../auth.scss',
  template: `
    <main class="auth">
      <mat-card appearance="outlined" class="auth__card">
        <mat-card-header>
          <mat-card-title>Confirmar e-mail</mat-card-title>
        </mat-card-header>

        <mat-card-content>
          @switch (estado()) {
            @case ('confirmando') {
              <p class="auth__info" role="status">Confirmando seu e-mail...</p>
            }
            @case ('confirmado') {
              <p class="auth__info" role="status">E-mail confirmado! Agora é só entrar.</p>
              <a mat-flat-button routerLink="/login">Entrar</a>
            }
            @case ('invalido') {
              <p class="auth__error" role="alert">{{ erro() }}</p>
              <form [formGroup]="form" (ngSubmit)="resend()" class="auth__form">
                <p class="auth__info">Informe seu e-mail para receber um link novo.</p>
                <mat-form-field>
                  <mat-label>E-mail</mat-label>
                  <input matInput type="email" formControlName="email" autocomplete="email" required />
                  @if (form.controls.email.invalid) {
                    <mat-error>Digite um e-mail válido.</mat-error>
                  }
                </mat-form-field>

                @if (reenvio(); as message) {
                  <p class="auth__info" role="status">{{ message }}</p>
                }

                <button mat-flat-button type="submit" [disabled]="form.invalid || reenviando()">
                  {{ reenviando() ? 'Reenviando...' : 'Reenviar confirmação' }}
                </button>
              </form>
            }
          }
        </mat-card-content>

        <mat-card-actions>
          <a mat-button routerLink="/login">Voltar para o login</a>
        </mat-card-actions>
      </mat-card>
    </main>
  `,
})
export class ConfirmEmailComponent implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  /** ?token= da URL (withComponentInputBinding). */
  readonly token = input<string | undefined>();

  readonly form = inject(FormBuilder).nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
  });

  readonly estado = signal<Estado>('confirmando');
  readonly erro = signal('Link inválido ou expirado.');
  readonly reenviando = signal(false);
  readonly reenvio = signal<string | null>(null);

  ngOnInit(): void {
    const token = this.token();
    limparTokenDaUrl(this.router);
    if (!token) {
      this.estado.set('invalido');
      return;
    }
    void this.confirmar(token);
  }

  private async confirmar(token: string): Promise<void> {
    try {
      await this.auth.confirmEmail(token);
      this.estado.set('confirmado');
    } catch (e) {
      this.erro.set(e instanceof Error ? e.message : 'Link inválido ou expirado.');
      this.estado.set('invalido');
    }
  }

  async resend(): Promise<void> {
    if (this.form.invalid || this.reenviando()) {
      return;
    }
    this.reenviando.set(true);
    this.reenvio.set(null);
    try {
      await this.auth.resendConfirmation(this.form.getRawValue().email);
      this.reenvio.set('Pronto! Se o e-mail puder ser usado, um novo link chega em instantes.');
    } catch (e) {
      this.reenvio.set(e instanceof Error ? e.message : 'Não foi possível reenviar. Tente de novo.');
    } finally {
      this.reenviando.set(false);
    }
  }
}
