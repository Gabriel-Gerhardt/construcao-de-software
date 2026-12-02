import { useEffect, useState } from 'react';
import { mmss, segundosRestantes, urgencia } from '../lib/tempo';

/** Contagem regressiva da reserva; o prazo é o do servidor (expiraEm). */
export function Cronometro({ expiraEm, aoEsgotar }: { expiraEm?: string; aoEsgotar?: () => void }) {
  const [agora, setAgora] = useState(Date.now());
  useEffect(() => {
    const t = setInterval(() => setAgora(Date.now()), 1000);
    return () => clearInterval(t);
  }, []);
  const s = segundosRestantes(expiraEm, agora);
  useEffect(() => {
    if (expiraEm && s === 0) aoEsgotar?.();
  }, [s, expiraEm, aoEsgotar]);
  return (
    <div className={`cronometro ${urgencia(s)}`} role="timer" aria-live="polite">
      Reserva garantida por <strong>{mmss(s)}</strong>
    </div>
  );
}
