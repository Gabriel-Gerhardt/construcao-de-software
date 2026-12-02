import { describe, expect, it } from 'vitest';
import { alternarSelecao, aplicarMudanca, porFileira, selecaoValida, type Assento } from '../assentos';
import { mensagemDeErro } from '../erros';
import { formatarDataHora, formatarMoeda, formatarPercentual, reaisParaCentavos } from '../formato';
import { ChavesPorIntencao, novaChave } from '../idempotencia';
import { menuPara, temPapel, type Usuario } from '../papeis';
import { FilaTelemetria } from '../telemetria';
import { mmss, segundosRestantes, urgencia } from '../tempo';

const mapa: Assento[] = [
  { id: 'a1', rotulo: 'A1', fileira: 1, numero: 1, estado: 'DISPONIVEL' },
  { id: 'a2', rotulo: 'A2', fileira: 1, numero: 2, estado: 'DISPONIVEL' },
  { id: 'b1', rotulo: 'B1', fileira: 2, numero: 1, estado: 'VENDIDO' },
];

describe('assentos (US17, US20)', () => {
  it('aplica a mudança recebida por WebSocket sem mutar o original', () => {
    const novo = aplicarMudanca(mapa, { eventoId: 'e', assentos: ['a1'], estado: 'RESERVADO' });
    expect(novo.find((a) => a.id === 'a1')?.estado).toBe('RESERVADO');
    expect(mapa[0].estado).toBe('DISPONIVEL');
  });
  it('devolve o mesmo array quando nada muda', () => {
    expect(aplicarMudanca(mapa, { eventoId: 'e', assentos: ['x'], estado: 'VENDIDO' })).toBe(mapa);
    expect(aplicarMudanca(mapa, { eventoId: 'e', assentos: [], estado: 'VENDIDO' })).toBe(mapa);
    expect(aplicarMudanca(mapa, { eventoId: 'e', assentos: ['b1'], estado: 'VENDIDO' })).toBe(mapa);
  });
  it('tira da seleção assentos que outra pessoa reservou', () => {
    const novo = aplicarMudanca(mapa, { eventoId: 'e', assentos: ['a2'], estado: 'RESERVADO' });
    expect(selecaoValida(['a1', 'a2'], novo)).toEqual(['a1']);
  });
  it('respeita o máximo de 6 por pedido e alterna', () => {
    expect(alternarSelecao(['1', '2', '3', '4', '5', '6'], '7')).toHaveLength(6);
    expect(alternarSelecao(['1'], '1')).toEqual([]);
    expect(alternarSelecao([], '1')).toEqual(['1']);
  });
  it('agrupa por fileira em ordem', () => {
    const f = porFileira([...mapa].reverse());
    expect([...f.keys()]).toEqual([1, 2]);
    expect(f.get(1)?.map((a) => a.id)).toEqual(['a1', 'a2']);
  });
});

describe('tempo da reserva (US19)', () => {
  const agora = Date.parse('2026-12-02T12:00:00Z');
  it('conta o tempo que falta pelo prazo do servidor', () => {
    expect(segundosRestantes('2026-12-02T12:10:00Z', agora)).toBe(600);
    expect(segundosRestantes('2026-12-02T11:59:00Z', agora)).toBe(0);
    expect(segundosRestantes(undefined, agora)).toBe(0);
    expect(segundosRestantes('lixo', agora)).toBe(0);
  });
  it('formata mm:ss e indica urgência', () => {
    expect(mmss(125)).toBe('02:05');
    expect(mmss(-3)).toBe('00:00');
    expect(urgencia(600)).toBe('normal');
    expect(urgencia(120)).toBe('atencao');
    expect(urgencia(30)).toBe('critico');
  });
});

describe('formatação pt-BR', () => {
  it('moeda, data e percentual', () => {
    expect(formatarMoeda(123456)).toBe('R$ 1.234,56');
    expect(formatarMoeda(null)).toBe('—');
    expect(formatarDataHora('2026-12-02T23:30:00Z')).toBe('02/12/2026, 20:30');
    expect(formatarDataHora('x')).toBe('—');
    expect(formatarDataHora(undefined)).toBe('—');
    expect(formatarPercentual(12.5)).toBe('12,5%');
  });
  it('converte reais digitados em centavos', () => {
    expect(reaisParaCentavos('150,00')).toBe(15000);
    expect(reaisParaCentavos('R$ 99.9')).toBe(9990);
    expect(reaisParaCentavos('12')).toBe(1200);
    expect(reaisParaCentavos('abc')).toBeNull();
    expect(reaisParaCentavos('1,234')).toBeNull();
  });
});

describe('Idempotency-Key (US22)', () => {
  it('mesma intenção reutiliza a chave até concluir', () => {
    const c = new ChavesPorIntencao();
    const k1 = c.obter('pagar:1');
    expect(c.obter('pagar:1')).toBe(k1);
    expect(c.obter('pagar:2')).not.toBe(k1);
    c.concluir('pagar:1');
    expect(c.obter('pagar:1')).not.toBe(k1);
  });
  it('gera UUID', () => {
    expect(novaChave()).toMatch(/^[0-9a-f-]{36}$/);
  });
});

describe('RBAC na interface', () => {
  const u = (papeis: Usuario['papeis']): Usuario => ({ id: '1', papeis });
  it('verifica papéis', () => {
    expect(temPapel(u(['CLIENTE']), 'CLIENTE')).toBe(true);
    expect(temPapel(u(['CLIENTE']), 'ADMIN')).toBe(false);
    expect(temPapel(null, 'CLIENTE')).toBe(false);
  });
  it('monta o menu conforme o perfil', () => {
    expect(menuPara(null).map((m) => m.rota)).toEqual(['/']);
    expect(menuPara(u(['CLIENTE'])).map((m) => m.rota)).toContain('/organizador/solicitar');
    const org = menuPara(u(['CLIENTE', 'ORGANIZADOR'])).map((m) => m.rota);
    expect(org).toContain('/organizador');
    expect(org).not.toContain('/organizador/solicitar');
    expect(menuPara(u(['OPERADOR'])).map((m) => m.rota)).toContain('/portaria');
    expect(menuPara(u(['ADMIN'])).map((m) => m.rota)).toContain('/admin');
  });
});

describe('mensagens de erro (RNF42)', () => {
  it('usa o código estável quando conhecido', () => {
    expect(mensagemDeErro('ASSENTO_INDISPONIVEL', 409)).toMatch(/reservado por outra pessoa/);
    expect(mensagemDeErro(undefined, 429)).toMatch(/Muitas requisições/);
    expect(mensagemDeErro(undefined, 401)).toMatch(/sessão/);
    expect(mensagemDeErro(undefined, 403)).toMatch(/permissão/);
    expect(mensagemDeErro(undefined, 503)).toMatch(/nosso lado/);
    expect(mensagemDeErro('X', 400, 'detalhe')).toBe('detalhe');
    expect(mensagemDeErro('X', 400)).toMatch(/Não foi possível/);
  });
});

describe('fila de telemetria (US36)', () => {
  it('envia em lotes de no máximo 50', () => {
    const lotes: number[] = [];
    const f = new FilaTelemetria((l) => lotes.push(l.length), 50);
    for (let i = 0; i < 120; i++) f.registrar({ tipo: 'EventoVisualizado', eventoId: 'e' });
    expect(lotes).toEqual([50, 50]);
    expect(f.pendentes).toBe(20);
    f.descarregar();
    expect(lotes).toEqual([50, 50, 20]);
    expect(f.pendentes).toBe(0);
  });
});
