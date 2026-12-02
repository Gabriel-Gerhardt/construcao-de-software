/** RBAC na interface (o back-end sempre revalida: isto só decide o que mostrar). */

export type Papel = 'CLIENTE' | 'ORGANIZADOR' | 'OPERADOR' | 'ADMIN';

export interface Usuario {
  id: string;
  nome?: string;
  email?: string;
  papeis: Papel[];
}

export function temPapel(u: Usuario | null | undefined, ...papeis: Papel[]): boolean {
  return !!u && papeis.some((p) => u.papeis.includes(p));
}

/** Itens do menu conforme o perfil (mapa de navegação do Pacote 1, documento 5). */
export function menuPara(u: Usuario | null): { rota: string; rotulo: string }[] {
  const itens = [{ rota: '/', rotulo: 'Eventos' }];
  if (!u) return itens;
  if (temPapel(u, 'CLIENTE')) {
    itens.push({ rota: '/pedidos', rotulo: 'Meus pedidos' }, { rota: '/ingressos', rotulo: 'Meus ingressos' });
  }
  if (temPapel(u, 'ORGANIZADOR')) itens.push({ rota: '/organizador', rotulo: 'Organizador' });
  else if (temPapel(u, 'CLIENTE')) itens.push({ rota: '/organizador/solicitar', rotulo: 'Quero organizar' });
  if (temPapel(u, 'OPERADOR')) itens.push({ rota: '/portaria', rotulo: 'Portaria' });
  if (temPapel(u, 'ADMIN')) itens.push({ rota: '/admin', rotulo: 'Admin' });
  return itens;
}
