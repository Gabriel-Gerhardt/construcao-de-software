import { useEffect, useState } from 'react';
import { api, ErroApi } from '../api/http';
import { Alerta } from '../componentes/Alerta';

interface Solicitacao { estado: string; razaoSocial: string; motivo?: string }

/** US05: solicitar credenciamento de organizador. */
export function SolicitarOrganizador() {
  const [atual, setAtual] = useState<Solicitacao | null | undefined>(undefined);
  const [razao, setRazao] = useState('');
  const [doc, setDoc] = useState('');
  const [erro, setErro] = useState<string | null>(null);

  useEffect(() => {
    api<Solicitacao | undefined>('/organizadores/solicitacoes/minha').then((s) => setAtual(s ?? null)).catch(() => setAtual(null));
  }, []);

  const enviar = async () => {
    try {
      setAtual(await api<Solicitacao>('/organizadores/solicitacoes', { method: 'POST', corpo: { razaoSocial: razao, documento: doc } }));
      setErro(null);
    } catch (e) {
      setErro(e instanceof ErroApi ? e.message : 'Falha ao enviar');
    }
  };

  if (atual === undefined) return <p className="carregando">Carregando…</p>;
  return (
    <section>
      <h1>Quero ser organizador</h1>
      {atual && atual.estado !== 'RECUSADO' ? (
        <p>Sua solicitação ({atual.razaoSocial}) está <strong>{atual.estado}</strong>.
          {atual.estado === 'APROVADO' && ' Saia e entre de novo para liberar o menu do organizador.'}</p>
      ) : (
        <form className="formulario" onSubmit={(e) => { e.preventDefault(); void enviar(); }}>
          {atual?.estado === 'RECUSADO' && <Alerta tipo="info" mensagem={`Solicitação anterior recusada: ${atual.motivo ?? ''}`} />}
          <label>Razão social<input required maxLength={200} value={razao} onChange={(e) => setRazao(e.target.value)} /></label>
          <label>CNPJ ou CPF<input required value={doc} onChange={(e) => setDoc(e.target.value)} /></label>
          <Alerta mensagem={erro} />
          <button type="submit">Enviar para análise</button>
        </form>
      )}
    </section>
  );
}
