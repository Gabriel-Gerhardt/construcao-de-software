import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../../api/http';
import type { EventoResumo, FunilView, Totais } from '../../api/tipos';
import { formatarDataHora, formatarMoeda, formatarPercentual } from '../../lib/formato';

interface Resumo { evento: { eventoId: string }; totais: Totais; funil: FunilView }

/** Área do organizador: eventos (Inventário) + números de venda (Telemetria, US34). */
export function MeusEventos() {
  const [eventos, setEventos] = useState<EventoResumo[] | null>(null);
  const [numeros, setNumeros] = useState<Record<string, Resumo>>({});

  useEffect(() => {
    api<EventoResumo[]>('/organizador/eventos').then(setEventos).catch(() => setEventos([]));
    const carregar = () => api<Resumo[]>('/organizador/painel')
      .then((r) => setNumeros(Object.fromEntries(r.map((x) => [x.evento.eventoId, x]))))
      .catch(() => undefined);
    void carregar();
    const t = setInterval(carregar, 5000);
    return () => clearInterval(t);
  }, []);

  return (
    <section>
      <div className="cabecalho"><h1>Meus eventos</h1><Link className="botao" to="/organizador/eventos/novo">Novo evento</Link></div>
      {!eventos ? <p className="carregando">Carregando…</p> : eventos.length === 0 ? <p>Crie seu primeiro evento.</p> : (
        <table>
          <thead><tr><th>Evento</th><th>Data</th><th>Estado</th><th>Vendidos</th><th>Receita</th><th>Ocupação</th><th /></tr></thead>
          <tbody>
            {eventos.map((e) => {
              const n = numeros[e.id];
              return (
                <tr key={e.id}>
                  <td><Link to={`/organizador/eventos/${e.id}`}>{e.nome}</Link></td>
                  <td>{formatarDataHora(e.inicio)}</td>
                  <td><span className={`selo ${e.estado}`}>{e.estado}</span></td>
                  <td>{n?.totais.ingressos ?? 0}</td>
                  <td>{formatarMoeda(n?.totais.receitaCentavos ?? 0)}</td>
                  <td>{formatarPercentual(n?.funil.ocupacao ?? 0)}</td>
                  <td>{e.estado !== 'RASCUNHO' && <Link to={`/organizador/eventos/${e.id}/painel`}>Painel</Link>}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
      )}
    </section>
  );
}
