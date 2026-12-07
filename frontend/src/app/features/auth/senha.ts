import { AbstractControl, ValidationErrors, ValidatorFn, Validators } from '@angular/forms';

// O bcrypt da API só considera os primeiros 72 bytes da senha
const MAX_BYTES = 72;
const encoder = new TextEncoder();

function ateMaxBytes(control: AbstractControl): ValidationErrors | null {
  const valor = (control.value as string | null) ?? '';
  return encoder.encode(valor).length > MAX_BYTES ? { maxBytes: { max: MAX_BYTES } } : null;
}

/** Mesma regra de senha da API (cadastro e redefinição): 8+ caracteres, letra e número, até 72 bytes. */
export const regraSenha: ValidatorFn[] = [
  Validators.required,
  Validators.minLength(8),
  Validators.pattern(/^(?=.*\p{L})(?=.*\d).*$/u),
  ateMaxBytes,
];

export const MENSAGEM_REGRA_SENHA = 'Use pelo menos 8 caracteres, com letras e números (no máximo 72 bytes).';

/** Validador do grupo: os campos password e confirmation precisam ser iguais. */
export function senhasIguais(group: AbstractControl): ValidationErrors | null {
  const { password, confirmation } = group.value as { password: string; confirmation: string };
  return confirmation && password !== confirmation ? { senhasDiferentes: true } : null;
}
