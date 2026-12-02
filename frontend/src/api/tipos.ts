/** Formatos das respostas da API (espelham os records Java dos serviços). */

export interface EventoResumo {
  id: string;
  nome: string;
  localNome?: string;
  cidade: string;
  categoria?: string;
  imagemUrl?: string;
  inicio: string;
  estado: string;
  menorPrecoCentavos?: number;
  esgotado: boolean;
}

export interface Lote {
  id: string;
  setorId: string;
  nome: string;
  precoCentavos: number;
  quantidade: number;
  reservados: number;
  vendidos: number;
  vendeDe: string;
  vendeAte: string;
  encerrado: boolean;
  ativo: boolean;
}

export interface Setor {
  id: string;
  nome: string;
  tipo: 'NUMERADO' | 'PISTA';
  fileiras: number;
  assentosPorFileira: number;
  capacidade: number;
  disponiveis: number;
  lotes: Lote[];
}

export interface EventoDetalhe {
  id: string;
  organizadorId: string;
  nome: string;
  descricao?: string;
  localNome?: string;
  cidade: string;
  categoria?: string;
  imagemUrl?: string;
  inicio: string;
  estado: string;
  setores: Setor[];
  operadores: { id: string; nome: string }[];
}

export interface ItemPedido {
  id: string;
  assentoId: string;
  descricao: string;
  precoCentavos: number;
}

export interface Pedido {
  id: string;
  eventoId: string;
  estado: 'CRIADO' | 'RESERVADO' | 'AGUARDANDO' | 'PAGO' | 'EXPIRADO';
  motivoExpiracao?: string;
  totalCentavos: number;
  expiraEm?: string;
  reservaId?: string;
  itens: ItemPedido[];
  ultimoPagamento?: string;
}

export interface Ingresso {
  id: string;
  pedidoId: string;
  eventoId: string;
  eventoNome: string;
  eventoInicio?: string;
  setorAssento: string;
  titular?: string;
  codigo: string;
  estado: 'PENDENTE' | 'EMITIDO' | 'UTILIZADO';
  emitidoEm?: string;
  utilizadoEm?: string;
  pdfDisponivel: boolean;
}

export interface Totais {
  visualizacoes: number;
  checkouts: number;
  reservas: number;
  pagos: number;
  ingressos: number;
  expirados: number;
  liberadas: number;
  checkins: number;
  receitaCentavos: number;
}

export interface FunilView {
  visualizacoes: number;
  reservas: number;
  pagos: number;
  taxaReserva: number;
  taxaPagamento: number;
  conversao: number;
  ocupacao: number;
}
