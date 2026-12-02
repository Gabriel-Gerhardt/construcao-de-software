import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../api/http';
import type { Pedido } from '../api/tipos';
import { formatarMoeda } from '../lib/formato';

export function MeusPedidos() {
  const [pedidos, setPedidos] = useState<Pedido[] | null>(null);
  useEffect(() => {
    api<Pedido[]>('/pedidos').then(setPedidos).catch(() => setPedidos([]));
  }, []);
  if (!pedidos) return <p className="carregando">Carregando…</p>;
  return (
    <section>
      <h1>Meus pedidos</h1>
      {pedidos.length === 0 ? <p>Você ainda não fez pedidos.</p> : (
        <table>
          <thead><tr><th>Pedido</th><th>Estado</th><th>Itens</th><th>Total</th></tr></thead>
          <tbody>
            {pedidos.map((p) => (
              <tr key={p.id}>
                <td><Link to={`/pedidos/${p.id}`}>{p.id.slice(-8)}</Link></td>
                <td><span className={`selo ${p.estado}`}>{p.estado}</span></td>
                <td>{p.itens.length}</td>
                <td>{formatarMoeda(p.totalCentavos)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  );
}
