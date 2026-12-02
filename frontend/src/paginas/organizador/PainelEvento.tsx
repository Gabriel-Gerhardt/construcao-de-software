import { useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';
import { api, ErroApi } from '../../api/http';
import type { FunilView, Totais } from '../../api/tipos';
import { Alerta } from '../../componentes/Alerta';
import { formatarDataHora, formatarMoeda, formatarPercentual } from '../../lib/formato';

interface Painel {
  evento: { nome: string; capacidade: number };
  totais: Totais;
  funil: FunilView;
  lotes: { loteId: string; nome: string; quantidade: number; vendidos: number; receitaCentavos: number }[];
  ultimaHora: { minuto: string; visualizacoes: number; reservas: number; pagos: number }[];
  geradoEm: string;
}

/** US34: painel de vendas (atualiza a cada 5 s; requisito: atraso ≤ 10 s). */
export function PainelEvento() {
  const { id = '' } = useParams();
  const [p, setP] = useState<Painel | null>(null);
  const [erro, setErro] = useState<string | null>(null);

  useEffect(() => {
    const carregar = () => api<Painel>(`/organizador/eventos/${id}/painel`).then((x) => { setP(x); setErro(null); })
      .catch((e) => setErro(e instanceof ErroApi ? e.message : 'Falha ao carregar o painel'));
    void carregar();
    const t = setInterval(carregar, 5000);
    return () => clearInterval(t);
  }, [id]);

  if (!p) return <><Alerta mensagem={erro} />{!erro && <p className="carregando">Carregando…</p>}</>;
  const max = Math.max(1, ...p.ultimaHora.map((m) => m.visualizacoes));
  return (
    <section>
      <h1>Painel · {p.evento.nome}</h1>
      <p className="dica">Atualizado em {formatarDataHora(p.geradoEm)}</p>
      <div className="kpis">
        <div><span>Receita</span><strong>{formatarMoeda(p.totais.receitaCentavos)}</strong></div>
        <div><span>Ingressos vendidos</span><strong>{p.totais.ingressos}</strong></div>
        <div><span>Ocupação</span><strong>{formatarPercentual(p.funil.ocupacao)}</strong></div>
        <div><span>Check-ins</span><strong>{p.totais.checkins}</strong></div>
      </div>
      <h2>Funil</h2>
      <ol className="funil">
        <li>Visualizaram: <strong>{p.funil.visualizacoes}</strong></li>
        <li>Reservaram: <strong>{p.funil.reservas}</strong> ({formatarPercentual(p.funil.taxaReserva)})</li>
        <li>Pagaram: <strong>{p.funil.pagos}</strong> ({formatarPercentual(p.funil.taxaPagamento)} das reservas)</li>
        <li>Reservas expiradas: {p.totais.expirados}</li>
      </ol>
      <h2>Vendas por lote</h2>
      <table>
        <thead><tr><th>Lote</th><th>Vendidos</th><th>Quantidade</th><th>Receita</th></tr></thead>
        <tbody>{p.lotes.map((l) => <tr key={l.loteId}><td>{l.nome}</td><td>{l.vendidos}</td><td>{l.quantidade}</td><td>{formatarMoeda(l.receitaCentavos)}</td></tr>)}</tbody>
      </table>
      <h2>Última hora (visualizações por minuto)</h2>
      <div className="barras" role="img" aria-label="Visualizações por minuto na última hora">
        {p.ultimaHora.map((m) => (
          <div key={m.minuto} title={`${formatarDataHora(m.minuto)}: ${m.visualizacoes} visualizações, ${m.pagos} pagos`}
            style={{ height: `${(m.visualizacoes / max) * 100}%` }} />
        ))}
      </div>
    </section>
  );
}
