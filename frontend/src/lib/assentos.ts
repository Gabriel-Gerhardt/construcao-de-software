/** Estado do mapa de assentos e aplicação das mudanças recebidas por WebSocket (US17, US20). */

export type EstadoAssento = 'DISPONIVEL' | 'RESERVADO' | 'VENDIDO' | 'BLOQUEADO';

export interface Assento {
  id: string;
  rotulo: string;
  fileira: number;
  numero: number;
  estado: EstadoAssento | string;
}

export interface MudancaAssentos {
  eventoId: string;
  assentos: string[];
  estado: 'DISPONIVEL' | 'RESERVADO' | 'VENDIDO';
}

/** Aplica a mudança sem mutar o array original. Assentos de outro setor são ignorados. */
export function aplicarMudanca(mapa: Assento[], m: MudancaAssentos): Assento[] {
  const ids = new Set(m.assentos);
  if (ids.size === 0) return mapa;
  let mudou = false;
  const novo = mapa.map((a) => {
    if (ids.has(a.id) && a.estado !== m.estado) {
      mudou = true;
      return { ...a, estado: m.estado };
    }
    return a;
  });
  return mudou ? novo : mapa;
}

/** Remove da seleção os assentos que deixaram de estar disponíveis. */
export function selecaoValida(selecionados: string[], mapa: Assento[]): string[] {
  const disponiveis = new Set(mapa.filter((a) => a.estado === 'DISPONIVEL').map((a) => a.id));
  return selecionados.filter((id) => disponiveis.has(id));
}

/** Alterna a seleção respeitando o máximo por pedido (6, PoliticaReserva). */
export function alternarSelecao(selecionados: string[], id: string, maximo = 6): string[] {
  if (selecionados.includes(id)) return selecionados.filter((s) => s !== id);
  if (selecionados.length >= maximo) return selecionados;
  return [...selecionados, id];
}

/** Agrupa por fileira para desenhar a grade. */
export function porFileira(mapa: Assento[]): Map<number, Assento[]> {
  const r = new Map<number, Assento[]>();
  for (const a of [...mapa].sort((x, y) => x.fileira - y.fileira || x.numero - y.numero)) {
    const lista = r.get(a.fileira) ?? [];
    lista.push(a);
    r.set(a.fileira, lista);
  }
  return r;
}
