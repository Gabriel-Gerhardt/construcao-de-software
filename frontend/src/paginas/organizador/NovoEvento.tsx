import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { api, ErroApi } from '../../api/http';
import { Alerta } from '../../componentes/Alerta';

/** US09: criar evento (rascunho). Setores, lotes e publicação ficam na tela de gestão. */
export function NovoEvento() {
  const navegar = useNavigate();
  const [f, setF] = useState({ nome: '', descricao: '', localNome: '', cidade: '', categoria: 'Show', imagemUrl: '', inicio: '' });
  const [erro, setErro] = useState<string | null>(null);
  const campo = (k: keyof typeof f) => ({ value: f[k], onChange: (e: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => setF({ ...f, [k]: e.target.value }) });

  const salvar = async () => {
    try {
      const r = await api<{ id: string }>('/organizador/eventos', {
        method: 'POST',
        corpo: { ...f, imagemUrl: f.imagemUrl || null, inicio: new Date(f.inicio).toISOString() },
      });
      navegar(`/organizador/eventos/${r.id}`);
    } catch (e) {
      setErro(e instanceof ErroApi ? e.message : 'Falha ao criar');
    }
  };

  return (
    <section>
      <h1>Novo evento</h1>
      <form className="formulario" onSubmit={(e) => { e.preventDefault(); void salvar(); }}>
        <label>Nome<input required maxLength={160} {...campo('nome')} /></label>
        <label>Descrição<textarea rows={3} {...campo('descricao')} /></label>
        <label>Local<input maxLength={160} {...campo('localNome')} /></label>
        <label>Cidade<input required maxLength={80} {...campo('cidade')} /></label>
        <label>Categoria<input maxLength={40} {...campo('categoria')} /></label>
        <label>URL da imagem<input type="url" {...campo('imagemUrl')} /></label>
        <label>Início<input type="datetime-local" required {...campo('inicio')} /></label>
        <Alerta mensagem={erro} />
        <button type="submit">Criar rascunho</button>
      </form>
    </section>
  );
}
