/** Contagem regressiva da reserva (US19: 10 minutos definidos pelo servidor). */

/** Segundos que faltam até `expiraEm`, nunca negativo. O relógio vem como parâmetro (testável). */
export function segundosRestantes(expiraEm: string | null | undefined, agoraMs: number): number {
  if (!expiraEm) return 0;
  const fim = Date.parse(expiraEm);
  if (Number.isNaN(fim)) return 0;
  return Math.max(0, Math.floor((fim - agoraMs) / 1000));
}

/** 125 → "02:05". */
export function mmss(segundos: number): string {
  const s = Math.max(0, Math.floor(segundos));
  return `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`;
}

/** Nível de alerta do cronômetro. */
export function urgencia(segundos: number): 'normal' | 'atencao' | 'critico' {
  if (segundos <= 60) return 'critico';
  if (segundos <= 180) return 'atencao';
  return 'normal';
}
