import { useCallback, useEffect, useState } from 'react';
import { api, baixarBlob, ErroApi } from '../api/http';
import type { Ingresso } from '../api/tipos';
import { Alerta } from '../componentes/Alerta';
import { formatarDataHora } from '../lib/formato';
import { useAssinatura } from '../tempo-real/stomp';

/** US26 meus ingressos (PDF e QR), US28 aviso de emissão em tempo real. */
export function MeusIngressos() {
  const [ingressos, setIngressos] = useState<Ingresso[] | null>(null);
  const [qr, setQr] = useState<Record<string, string>>({});
  const [erro, setErro] = useState<string | null>(null);

  const carregar = useCallback(() => {
    api<Ingresso[]>('/ingressos').then(setIngressos).catch((e) => setErro(e instanceof ErroApi ? e.message : 'Falha ao carregar'));
  }, []);
  useEffect(carregar, [carregar]);
  useAssinatura<{ tipo: string }>('/user/queue/pedidos', (m) => {
    if (m.tipo === 'IngressoEmitido') carregar();
  }, carregar);

  const mostrarQr = async (id: string) => {
    try {
      const url = await baixarBlob(`/ingressos/${id}/qr`);
      setQr((q) => ({ ...q, [id]: url }));
    } catch (e) {
      setErro(e instanceof ErroApi ? e.message : 'QR indisponível');
    }
  };

  const baixarPdf = async (i: Ingresso) => {
    try {
      const url = await baixarBlob(`/ingressos/${i.id}/pdf`);
      const a = document.createElement('a');
      a.href = url;
      a.download = `ingresso-${i.codigo}.pdf`;
      a.click();
      URL.revokeObjectURL(url);
    } catch (e) {
      setErro(e instanceof ErroApi ? e.message : 'PDF indisponível');
    }
  };

  if (!ingressos) return <><Alerta mensagem={erro} /><p className="carregando">Carregando…</p></>;
  return (
    <section>
      <h1>Meus ingressos</h1>
      <Alerta mensagem={erro} />
      {ingressos.length === 0 ? <p>Nenhum ingresso ainda. Depois do pagamento, eles aparecem aqui em segundos.</p> : (
        <ul className="ingressos">
          {ingressos.map((i) => (
            <li key={i.id} className="cartao">
              <h2>{i.eventoNome}</h2>
              <p>{formatarDataHora(i.eventoInicio)} · {i.setorAssento}</p>
              <p>Código <strong>{i.codigo}</strong> · <span className={`selo ${i.estado}`}>{i.estado}</span></p>
              {i.estado === 'PENDENTE' ? <p>Emitindo…</p> : (
                <div className="acoes">
                  <button onClick={() => void baixarPdf(i)} disabled={!i.pdfDisponivel}>Baixar PDF</button>
                  <button className="secundario" onClick={() => void mostrarQr(i.id)}>Mostrar QR</button>
                </div>
              )}
              {qr[i.id] && <img className="qr" src={qr[i.id]} alt={`QR do ingresso ${i.codigo}`} />}
              {i.utilizadoEm && <p>Utilizado em {formatarDataHora(i.utilizadoEm)}</p>}
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
