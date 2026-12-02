import { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { api, ErroApi } from '../api/http';
import type { Pedido as TPedido } from '../api/tipos';
import { Alerta } from '../componentes/Alerta';
import { Cronometro } from '../componentes/Cronometro';
import { formatarMoeda } from '../lib/formato';
import { ChavesPorIntencao } from '../lib/idempotencia';
import { useAssinatura } from '../tempo-real/stomp';

const chaves = new ChavesPorIntencao();

const ROTULO: Record<TPedido['estado'], string> = {
  CRIADO: 'Criado',
  RESERVADO: 'Reservado',
  AGUARDANDO: 'Aguardando pagamento',
  PAGO: 'Pago',
  EXPIRADO: 'Expirado',
};

const MOTIVO: Record<string, string> = {
  TIMEOUT: 'o prazo de 10 minutos terminou',
  CANCELADO_USUARIO: 'você cancelou',
  FALHA_RESERVA: 'os assentos não puderam ser reservados',
  PAGAMENTO_TARDIO: 'o pagamento chegou depois do prazo e será estornado',
};

/** Checkout: FSM do pedido (US21), pagamento com Idempotency-Key (US22), recusa (US24), aviso em tempo real (US28). */
export function Pedido() {
  const { id = '' } = useParams();
  const [pedido, setPedido] = useState<TPedido | null>(null);
  const [cartao, setCartao] = useState('');
  const [erro, setErro] = useState<string | null>(null);
  const [aviso, setAviso] = useState<string | null>(null);
  const [ocupado, setOcupado] = useState(false);

  const carregar = useCallback(() => {
    api<TPedido>(`/pedidos/${id}`).then(setPedido).catch((e) => setErro(e instanceof ErroApi ? e.message : 'Pedido não encontrado'));
  }, [id]);
  useEffect(carregar, [carregar]);

  useAssinatura<{ tipo: string; pedidoId: string }>('/user/queue/pedidos', (m) => {
    if (m.pedidoId !== id) return;
    if (m.tipo === 'IngressoEmitido') setAviso('Ingresso emitido! Veja em "Meus ingressos".');
    carregar();
  }, carregar);

  const pagar = async () => {
    const intencao = `pagar:${id}`;
    setOcupado(true);
    setErro(null);
    try {
      setPedido(await api<TPedido>(`/pedidos/${id}/pagamento`, {
        method: 'POST', corpo: { cartaoFinal: cartao }, idempotencyKey: chaves.obter(intencao),
      }));
      chaves.concluir(intencao);
    } catch (e) {
      // 5xx/rede: mantém a chave para que a nova tentativa seja a MESMA operação (US22).
      if (e instanceof ErroApi && e.status < 500) chaves.concluir(intencao);
      setErro(e instanceof ErroApi ? e.message : 'Falha de rede. Tente de novo: não haverá cobrança dupla.');
      carregar();
    } finally {
      setOcupado(false);
    }
  };

  const cancelar = async () => {
    const intencao = `cancelar:${id}`;
    setOcupado(true);
    try {
      setPedido(await api<TPedido>(`/pedidos/${id}/cancelamento`, { method: 'POST', idempotencyKey: chaves.obter(intencao) }));
      chaves.concluir(intencao);
    } catch (e) {
      setErro(e instanceof ErroApi ? e.message : 'Falha ao cancelar');
    } finally {
      setOcupado(false);
    }
  };

  if (!pedido) return <><Alerta mensagem={erro} />{!erro && <p className="carregando">Carregando…</p>}</>;
  const aberto = pedido.estado === 'RESERVADO' || pedido.estado === 'AGUARDANDO';

  return (
    <section className="checkout">
      <h1>Pedido</h1>
      <ol className="fsm" aria-label="Estado do pedido">
        {(['CRIADO', 'RESERVADO', 'AGUARDANDO', 'PAGO'] as const).map((e) => (
          <li key={e} className={pedido.estado === e ? 'atual' : ''}>{ROTULO[e]}</li>
        ))}
        {pedido.estado === 'EXPIRADO' && <li className="atual expirado">Expirado</li>}
      </ol>
      {aberto && <Cronometro expiraEm={pedido.expiraEm} aoEsgotar={carregar} />}
      <ul className="itens">
        {pedido.itens.map((i) => <li key={i.id}>{i.descricao} <span>{formatarMoeda(i.precoCentavos)}</span></li>)}
      </ul>
      <p className="total">Total: {formatarMoeda(pedido.totalCentavos)}</p>
      <Alerta mensagem={erro} />
      <Alerta mensagem={aviso} tipo="ok" />
      {pedido.estado === 'RESERVADO' && (
        <form onSubmit={(e) => { e.preventDefault(); void pagar(); }} className="pagamento">
          <label>
            Últimos 4 dígitos do cartão (simulado)
            <input inputMode="numeric" pattern="\d{4}" maxLength={4} required value={cartao}
              onChange={(e) => setCartao(e.target.value.replace(/\D/g, ''))} />
          </label>
          <p className="dica">Use 0002 para simular recusa. Nenhum dado real de cartão é enviado.</p>
          <button type="submit" disabled={ocupado || cartao.length !== 4}>{ocupado ? 'Processando…' : 'Pagar'}</button>
          <button type="button" className="secundario" disabled={ocupado} onClick={() => void cancelar()}>Cancelar reserva</button>
        </form>
      )}
      {pedido.estado === 'AGUARDANDO' && <p>Pagamento em processamento… esta tela atualiza sozinha.</p>}
      {pedido.estado === 'PAGO' && <p>Pagamento confirmado. <Link to="/ingressos">Ver meus ingressos</Link></p>}
      {pedido.estado === 'EXPIRADO' && (
        <p>Pedido expirado: {MOTIVO[pedido.motivoExpiracao ?? ''] ?? 'prazo encerrado'}. <Link to={`/eventos/${pedido.eventoId}`}>Escolher novamente</Link></p>
      )}
    </section>
  );
}
