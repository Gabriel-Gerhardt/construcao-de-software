/** Formatação pt-BR usada nas telas. */

const moeda = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' });
const dataHora = new Intl.DateTimeFormat('pt-BR', {
  dateStyle: 'short',
  timeStyle: 'short',
  timeZone: 'America/Sao_Paulo',
});

/** Centavos → "R$ 1.234,56". */
export function formatarMoeda(centavos: number | null | undefined): string {
  if (centavos == null || Number.isNaN(centavos)) return '—';
  // Intl usa espaço inseparável (U+00A0) depois de "R$"; normaliza para espaço comum.
  return moeda.format(centavos / 100).replace(/\u00a0/g, ' ');
}

/** ISO-8601 → "02/12/2026, 21:00" (horário de Brasília). */
export function formatarDataHora(iso: string | null | undefined): string {
  if (!iso) return '—';
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? '—' : dataHora.format(d);
}

/** "12.5" → "12,5%". */
export function formatarPercentual(valor: number): string {
  return `${valor.toLocaleString('pt-BR', { maximumFractionDigits: 1 })}%`;
}

/** Reais digitados ("150,00" ou "150.5") → centavos; null se inválido. */
export function reaisParaCentavos(texto: string): number | null {
  const limpo = texto.trim().replace(/\s|R\$/g, '');
  if (!/^\d+([.,]\d{1,2})?$/.test(limpo)) return null;
  return Math.round(Number(limpo.replace(',', '.')) * 100);
}
