export function Alerta({ mensagem, tipo = 'erro' }: { mensagem: string | null; tipo?: 'erro' | 'ok' | 'info' }) {
  if (!mensagem) return null;
  return <div role={tipo === 'erro' ? 'alert' : 'status'} className={`alerta ${tipo}`}>{mensagem}</div>;
}
