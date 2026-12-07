import { Component, inject, input, OnInit, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSnackBar } from '@angular/material/snack-bar';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';
import { limparTokenDaUrl } from '../limpar-token';
import { MENSAGEM_REGRA_SENHA, regraSenha, senhasIguais } from '../senha';

@Component({
  selector: 'app-reset-password',
  imports: [ReactiveFormsModule, RouterLink, MatCardModule, MatFormFieldModule, MatInputModule, MatButtonModule],
  styleUrl: '../auth.scss',
  template: `
    <main class="auth">
      <mat-card appearance="outlined" class="auth__card">
        <mat-card-header>
          <mat-card-title>Criar senha nova</mat-card-title>
        </mat-card-header>

        <mat-card-content>
          @if (!tokenLido) {
            <p class="auth__error" role="alert">Link inválido ou expirado.</p>
          } @else {
            <form [formGroup]="form" (ngSubmit)="submit()" class="auth__form">
              <mat-form-field>
                <mat-label>Senha nova</mat-label>
                <input matInput type="password" formControlName="password" autocomplete="new-password" required />
                @if (form.controls.password.invalid) {
                  <mat-error>{{ regraSenha }}</mat-error>
                }
              </mat-form-field>

              <mat-form-field>
                <mat-label>Confirme a senha nova</mat-label>
                <input matInput type="password" formControlName="confirmation" autocomplete="new-password" required />
              </mat-form-field>

              @if (form.hasError('senhasDiferentes')) {
                <p class="auth__error" role="alert">As senhas não conferem.</p>
              }
              @if (error(); as message) {
                <p class="auth__error" role="alert">{{ message }}</p>
              }

              <button mat-flat-button type="submit" [disabled]="form.invalid || loading()">
                {{ loading() ? 'Salvando...' : 'Salvar senha' }}
              </button>
            </form>
          }
        </mat-card-content>

        <mat-card-actions>
          @if (!tokenLido || error()) {
            <a mat-button routerLink="/esqueci-senha">Pedir outro e-mail</a>
          }
          <a mat-button routerLink="/login">Voltar para o login</a>
        </mat-card-actions>
      </mat-card>
    </main>
  `,
})
export class ResetPasswordComponent implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly snackBar = inject(MatSnackBar);

  /** ?token= da URL (withComponentInputBinding). */
  readonly token = input<string | undefined>();

  // Guardado aqui porque o ?token= sai da URL logo ao abrir a tela
  protected tokenLido: string | undefined;

  readonly form = inject(FormBuilder).nonNullable.group(
    {
      password: ['', regraSenha],
      confirmation: ['', Validators.required],
    },
    { validators: senhasIguais },
  );

  readonly regraSenha = MENSAGEM_REGRA_SENHA;
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);

  ngOnInit(): void {
    this.tokenLido = this.token() || undefined;
    limparTokenDaUrl(this.router);
  }

  async submit(): Promise<void> {
    if (!this.tokenLido || this.form.invalid || this.loading()) {
      return;
    }
    this.loading.set(true);
    this.error.set(null);
    try {
      await this.auth.resetPassword(this.tokenLido, this.form.getRawValue().password);
      this.snackBar.open('Senha alterada. Entre com a senha nova.', 'OK', { duration: 6000 });
      await this.router.navigate(['/login'], { replaceUrl: true });
    } catch (e) {
      this.error.set(e instanceof Error ? e.message : 'Não foi possível alterar a senha. Tente de novo.');
    } finally {
      this.loading.set(false);
    }
  }
}
